package app.brain2.core.ai

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import app.brain2.core.privacy.CloudPayload
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray

enum class Source { ON_DEVICE, IN_CLOUD }

data class AiResult<T>(val value: T, val source: Source, val latencyMs: Long)

/** Failure classes the pipeline reacts to differently (design.md §5.3, §13). */
enum class AiFailure { BUSY, QUOTA, BACKGROUND_BLOCKED, MODEL_UNAVAILABLE, POLICY, CLOUD_UNAVAILABLE, OTHER }

class AiException(val failure: AiFailure, cause: Throwable) : Exception("${failure.name}: ${cause.message}", cause)

/**
 * Brain2's one door to its language models: Qwen3.5-4B on the phone's NPU, and Fireworks in the cloud.
 *
 * It knows no feature. Each feature keeps its prompts, answer schemas and typed calls next to its own code, as
 * extension functions built from the building blocks here: [onDeviceObject] and [onDeviceText] (Qwen on the phone, one
 * call at a time), and [cloudObject], [cloudText], [cloudPhoto] and [cloudTools] (Fireworks, only when the user saved
 * a key). Raw text only goes to the phone's model; a cloud text call takes a [CloudPayload], which only redaction can
 * make, so raw notes cannot reach the cloud by construction (design.md §6.2).
 *
 * Typed answers use a grammar built from the answer's class ([Schema]), so the model can only write JSON of that
 * shape. The phone's model is about 15 tokens a second, so a long answer takes a while; it runs in the background too.
 *
 * @param context The app's context, for the model file and the saved cloud key.
 */
class AiClient(context: Context) {
    /** LFM3-1.7B on the phone (llama.cpp in its own engine process: NPU, then CPU). */
    val local = LocalLlm(context.applicationContext)

    /** The optional cloud tier (Fireworks, the user's own key). */
    val fireworks = Fireworks(context.applicationContext)

    /** True while a Fireworks key is saved: cloud calls are possible. Read live, so saving a key takes effect at once. */
    val cloudConfigured: Boolean get() = fireworks.isConfigured

    /** The cloud model calls go to, e.g. "accounts/fireworks/models/qwen3p8-max" (for the ledger). */
    val cloudModel: String get() = fireworks.model

    /** The cloud model that produced the last cloud response (for the ledger). */
    @Volatile var lastCloudModel: String = ""
        private set

    /**
     * A typed answer from the phone's model, for raw text.
     *
     * @param serializer The answer's class, e.g. `RouteDecision.serializer()`; its @Generable and @Guide texts are
     *   shown to the model and its shape becomes the grammar.
     * @param prompt The task and its input, e.g. the router's prompt with the message.
     * @param maxTokens The longest answer, in tokens, e.g. 1024 for extraction.
     * @return The answer, decoded.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't downloaded or won't load; OTHER if it stalled or wrote
     *   something that isn't the requested JSON.
     */
    suspend fun <T> onDeviceObject(serializer: KSerializer<T>, prompt: String, maxTokens: Int = 768): AiResult<T> {
        val d = serializer.descriptor
        val g = local.generate(SYSTEM, prompt + "\n\n" + Schema.instructions(d), Schema.grammar(d), maxTokens)
        val value = try { Schema.decode(serializer, g.text) } catch (e: Exception) { throw AiException(AiFailure.OTHER, e) }
        return AiResult(value, Source.ON_DEVICE, g.ms)
    }

    /**
     * Plain text from the phone's model, for raw text.
     *
     * @param prompt The whole prompt, e.g. the general agent's.
     * @param maxTokens The longest answer, in tokens.
     * @return The reply, trimmed; empty if the model gave none.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't downloaded or won't load; OTHER if it stalled.
     */
    suspend fun onDeviceText(prompt: String, maxTokens: Int = 768): AiResult<String> {
        val g = local.generate(SYSTEM, prompt, null, maxTokens)
        return AiResult(g.text, Source.ON_DEVICE, g.ms)
    }

    /**
     * A typed answer from the cloud model, over a sealed payload.
     *
     * @param serializer The answer's class, as for [onDeviceObject].
     * @param payload The sealed request: names already replaced by tokens.
     * @param maxTokens The longest answer, in tokens.
     * @return The answer, decoded.
     * @throws AiException CLOUD_UNAVAILABLE without a key or network; see [Fireworks.chat] for the others.
     */
    suspend fun <T> cloudObject(serializer: KSerializer<T>, payload: CloudPayload, maxTokens: Int = 1024): AiResult<T> {
        val d = serializer.descriptor
        val r = cloud { fireworks.chat(SYSTEM, payload.text + "\n\n" + Schema.instructions(d), Schema.grammar(d), maxTokens = maxTokens) }
        val value = try { Schema.decode(serializer, r.text) } catch (e: Exception) { throw AiException(AiFailure.OTHER, e) }
        return AiResult(value, Source.IN_CLOUD, r.ms)
    }

    /**
     * Plain text from the cloud model, over a sealed payload.
     *
     * @param payload The sealed request: names already replaced by tokens.
     * @param maxTokens The longest answer, in tokens.
     * @return The reply, trimmed.
     * @throws AiException CLOUD_UNAVAILABLE without a key or network; see [Fireworks.chat] for the others.
     */
    suspend fun cloudText(payload: CloudPayload, maxTokens: Int = 1024): AiResult<String> {
        val r = cloud { fireworks.chat(SYSTEM, payload.text, maxTokens = maxTokens) }
        return AiResult(r.text, Source.IN_CLOUD, r.ms)
    }

    /**
     * A typed answer about a photo from the cloud model. Only for a photo the user chose to send (a meal), with a
     * fixed prompt that carries no personal text.
     *
     * @param serializer The answer's class, as for [onDeviceObject].
     * @param photo The photo; it is downscaled and sent without location data.
     * @param prompt The fixed instructions, e.g. the meal-estimate prompt.
     * @return The answer, decoded.
     * @throws AiException CLOUD_UNAVAILABLE without a key or network; OTHER if the model can't read images.
     */
    suspend fun <T> cloudPhoto(serializer: KSerializer<T>, photo: Bitmap, prompt: String): AiResult<T> {
        val d = serializer.descriptor
        val r = cloud { fireworks.chat(SYSTEM, prompt + "\n\n" + Schema.instructions(d), Schema.grammar(d), image = photo) }
        val value = try { Schema.decode(serializer, r.text) } catch (e: Exception) { throw AiException(AiFailure.OTHER, e) }
        return AiResult(value, Source.IN_CLOUD, r.ms)
    }

    /**
     * One tool call (or a text reply) from the cloud model, over a sealed payload.
     *
     * @param payload The sealed request.
     * @param system The instructions, e.g. the device agent's; no personal text.
     * @param tools The tools it may call, in the OpenAI function format.
     * @return The reply: a tool name and its arguments, or text.
     * @throws AiException CLOUD_UNAVAILABLE without a key or network; see [Fireworks.chat] for the others.
     */
    suspend fun cloudTools(payload: CloudPayload, system: String, tools: JsonArray): AiResult<Fireworks.Reply> {
        val r = cloud { fireworks.chat(system, payload.text, tools = tools) }
        return AiResult(r, Source.IN_CLOUD, r.ms)
    }

    /** The phone's model, for the ledger and the settings screen, e.g. "LFM3-1.7B (NPU)". */
    fun onDeviceModelName(): String = "LFM3-1.7B" + local.unit.takeIf { it.isNotEmpty() }?.let { " (${it.uppercase()})" }.orEmpty()

    /** "READY" when the phone's model is downloaded, else "NOT_DOWNLOADED". */
    fun modelStatus(): String = if (local.isInstalled()) "READY" else "NOT_DOWNLOADED"

    /** Loads the phone's model if needed; returns how long that took in ms (0 when already loaded). */
    suspend fun warmUp(): Long = local.warmUp()

    private suspend fun cloud(call: suspend () -> Fireworks.Reply): Fireworks.Reply {
        if (!cloudConfigured) throw AiException(AiFailure.CLOUD_UNAVAILABLE, IllegalStateException("no Fireworks API key saved"))
        val t0 = SystemClock.elapsedRealtime()
        return call().also { lastCloudModel = it.model; android.util.Log.i(TAG, "cloud reply from ${it.model} in ${SystemClock.elapsedRealtime() - t0} ms") }
    }

    companion object {
        private const val TAG = "Brain2Ai"
        /** The system message for every call; each prompt carries its own task. */
        const val SYSTEM = "You are Nodel's language model. Follow the instructions exactly and answer only with what they ask for."
    }
}
