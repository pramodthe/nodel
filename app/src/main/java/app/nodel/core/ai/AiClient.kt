package app.nodel.core.ai

import android.content.Context
import kotlinx.serialization.KSerializer

enum class Source { ON_DEVICE }

data class AiResult<T>(val value: T, val source: Source, val latencyMs: Long)

/**
 * Failure classes the pipeline reacts to differently. BACKGROUND_BLOCKED: Android won't start a model's engine while
 * Nodel is in the background (the phone locked, Nodel closed); the work waits, untried, for Nodel to be opened.
 */
enum class AiFailure { BUSY, QUOTA, BACKGROUND_BLOCKED, MODEL_UNAVAILABLE, POLICY, OTHER }

class AiException(val failure: AiFailure, cause: Throwable) : Exception("${failure.name}: ${cause.message}", cause)

/**
 * Nodel's one door to its language model: LFM3-1.7B on the phone's NPU. Nothing leaves the phone.
 *
 * It knows no feature. Each feature keeps its prompts, answer schemas and typed calls next to its own code, as
 * extension functions built from the building blocks here: [onDeviceObject] and [onDeviceText], one call at a time.
 *
 * Typed answers use a grammar built from the answer's class ([Schema]), so the model can only write JSON of that
 * shape. The phone's model writes about 24 tokens a second, so a long answer takes a while; it runs in the background too.
 *
 * @param context The app's context, for the model file.
 */
class AiClient(context: Context) {
    /** LFM3-1.7B on the phone (llama.cpp in its own engine process: NPU, then CPU). */
    val local = LocalLlm(context.applicationContext)

    /** LFM3-Omni on the phone: reads the text in photos and documents, writes down voice (see [LocalOmni]); its engine stops when idle. */
    val omni = LocalOmni(context.applicationContext)

    /** LFM3-VL on the phone: looks at meal photos (see [LocalVlm]); optional; its engine stops when idle. */
    val vision = LocalVlm(context.applicationContext)

    /**
     * A typed answer about a photo from the meal-photo model (LFM3-VL), with the class's grammar, as [onDeviceObject] for text.
     *
     * @throws AiException MODEL_UNAVAILABLE if LFM3-VL isn't on the phone; OTHER if it fails or writes something
     *   that isn't the requested JSON.
     */
    suspend fun <T> onDeviceVisionObject(serializer: KSerializer<T>, photo: android.graphics.Bitmap, prompt: String,
                                         maxTokens: Int = 600): AiResult<T> {
        val d = serializer.descriptor
        val (text, ms) = vision.ask(photo, prompt + "\n\n" + Schema.instructions(d), Schema.grammar(d), maxTokens)
        val value = try { Schema.decode(serializer, text) } catch (e: Exception) { throw AiException(AiFailure.OTHER, e) }
        return AiResult(value, Source.ON_DEVICE, ms)
    }

    /** d1 on the phone: answers questions with a probability per answer, without writing (see [Decider]). */
    val decider = Decider(context.applicationContext)

    /** GLiNER2.5 on the phone's CPU: finds who and what a text names, for learning (see [Gliner]); optional. */
    val gliner = Gliner(context.applicationContext)

    /**
     * A typed answer from the phone's model, for raw text.
     *
     * @param serializer The answer's class, e.g. `RouteDecision.serializer()`; its @Generable and @Guide texts are
     *   shown to the model and its shape becomes the grammar.
     * @param prompt The task and its input, e.g. the router's prompt with the message.
     * @param maxTokens The longest answer, in tokens, e.g. 1024 for extraction.
     * @param grammar The grammar of the answer; the class's own by default. A caller may narrow it, e.g. to one value of a
     *     closed field.
     * @return The answer, decoded.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't downloaded or won't load; OTHER if it stalled or wrote
     *   something that isn't the requested JSON.
     */
    suspend fun <T> onDeviceObject(serializer: KSerializer<T>, prompt: String, maxTokens: Int = 768,
                                   grammar: String = Schema.grammar(serializer.descriptor)): AiResult<T> {
        val d = serializer.descriptor
        val g = local.generate(SYSTEM, prompt + "\n\n" + Schema.instructions(d), grammar, maxTokens)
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

    /** The phone's model, for the settings screen and memory's records, e.g. "LFM3-1.7B (NPU)". */
    fun onDeviceModelName(): String = "LFM3-1.7B" + local.unit.takeIf { it.isNotEmpty() }?.let { " (${it.uppercase()})" }.orEmpty()

    /** "READY" when the phone's model is downloaded, else "NOT_DOWNLOADED". */
    fun modelStatus(): String = if (local.isInstalled()) "READY" else "NOT_DOWNLOADED"

    /** Loads the phone's model if needed; returns how long that took in ms (0 when already loaded). */
    suspend fun warmUp(): Long = local.warmUp()

    companion object {
        /** The system message for every call; each prompt carries its own task. */
        const val SYSTEM = "You are Nodel's language model. Follow the instructions exactly and answer only with what they ask for."
    }
}
