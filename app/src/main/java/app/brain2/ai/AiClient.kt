package app.brain2.ai

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.brain2.privacy.CloudPayload
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray

enum class Source { ON_DEVICE, IN_CLOUD }

/** A model result plus where it was produced ([engine] is shown to the user, e.g. "Needle · on this phone"). */
data class AiResult<T>(val value: T, val source: Source, val latencyMs: Long, val engine: String = "")

/** Failure classes the pipeline reacts to differently (design.md §5.3, §13). */
enum class AiFailure { BUSY, QUOTA, BACKGROUND_BLOCKED, MODEL_UNAVAILABLE, POLICY, CLOUD_UNAVAILABLE, OTHER }

class AiException(val failure: AiFailure, cause: Throwable) : Exception("${failure.name}: ${cause.message}", cause)

/**
 * Brain2's models, routed by where each job should run (design.md §6):
 *  - [Needle] (Cactus Needle 3, CPU, ~0.2 s): the router, phone actions and note/to-do actions. Its calibrated
 *    confidence decides: act when sure, otherwise escalate to
 *  - [LocalLlm] (Qwen3.5-4B on the Snapdragon NPU through GenieX): extraction, question parsing, answers, documents,
 *    general chat — always grammar-constrained when the caller needs structure.
 *  - [Fireworks] (optional, the user's own key): only over a sealed, redacted [CloudPayload], only when the user asks.
 * Raw text only ever goes to the on-device engines; the cloud methods accept nothing but a [CloudPayload].
 */
class AiClient(context: Context) {
    val local = LocalLlm(context)
    val needle = Needle(context)
    val cloud = Fireworks(context)

    /** The cloud model that produced the last cloud response (for the ledger). */
    @Volatile var lastCloudModel: String = ""
        private set
    val cloudModel get() = cloud.model
    val isCloudConfigured get() = cloud.isConfigured

    fun onDeviceModelName(): String = "Qwen3.5-4B" + (local.unit.takeIf { it.isNotEmpty() }?.let { " · ${it.uppercase()}" } ?: "")

    // ---------------------------------------------------------------- on-device, structured (Qwen + grammar)

    private suspend fun <T> structured(serializer: KSerializer<T>, prompt: String, maxTokens: Int): AiResult<T> {
        val d = serializer.descriptor
        val g = try {
            local.generate(SYSTEM, prompt + "\n\n" + Schema.instructions(d), Schema.grammar(d), maxTokens)
        } catch (e: AiException) { throw e } catch (e: Exception) { throw AiException(AiFailure.OTHER, e) }
        val value = try { Schema.decode(serializer, g.text) } catch (e: Exception) {
            throw AiException(AiFailure.OTHER, IllegalStateException("unparseable model output: ${g.text.take(160)}", e))
        }
        return AiResult(value, Source.ON_DEVICE, g.ms, localEngine())
    }

    private fun localEngine() = "Qwen on the ${local.unit.ifEmpty { "npu" }.uppercase()}"

    suspend fun extract(noteDate: String, text: String): AiResult<Extraction> =
        structured(Extraction.serializer(), Prompts.extract(noteDate, text), 900)

    /** Question → ParsedQuery (raw question: on the device only). */
    suspend fun parse(today: String, question: String): AiResult<ParsedQuery> =
        structured(ParsedQuery.serializer(), Prompts.parse(today, question), 200)

    /** Document or photo structuring from its recognised text (on the device only). */
    suspend fun docFields(ocrText: String, @Suppress("UNUSED_PARAMETER") image: android.graphics.Bitmap): AiResult<DocFields> {
        val r = structured(DocFields.serializer(), Prompts.doc(ocrText), 300)
        return r.copy(value = r.value.copy(date = app.brain2.agent.DateResolver.normalizeDate(r.value.date) ?: r.value.date))
    }

    suspend fun receipt(ocrText: String, @Suppress("UNUSED_PARAMETER") image: android.graphics.Bitmap): AiResult<ReceiptFields> {
        val r = structured(ReceiptFields.serializer(), Prompts.receipt(ocrText), 200)
        return r.copy(value = r.value.copy(date = app.brain2.agent.DateResolver.normalizeDate(r.value.date) ?: r.value.date))
    }

    // ---------------------------------------------------------------- on-device, free text

    /**
     * Answer over numbered sources. The payload is sealed (redacted + leak-checked) because answers may be shown
     * next to cloud content; it is answered on the device.
     */
    suspend fun answer(payload: CloudPayload): AiResult<String> = text(payload.text, 600)

    /** General agent on the phone (raw message: on the device only). */
    suspend fun general(prompt: String): AiResult<String> = text(prompt, 500)

    private suspend fun text(prompt: String, maxTokens: Int): AiResult<String> {
        val g = try { local.generate(SYSTEM, prompt, null, maxTokens) } catch (e: AiException) { throw e } catch (e: Exception) {
            throw AiException(AiFailure.OTHER, e)
        }
        return AiResult(g.text, Source.ON_DEVICE, g.ms, localEngine())
    }

    // ---------------------------------------------------------------- confidence-gated routing (Needle → Qwen)

    /** Router: device | memory | general | notes. Needle when it is sure, else the on-device LLM. */
    suspend fun route(message: String): AiResult<RouteDecision> {
        needleCall(Needle.Toolset.ROUTER, message)?.let { c ->
            val intent = when (c.name) { Needle.PHONE -> "device"; Needle.NOTES -> "notes"; Needle.GENERAL -> "general"; else -> "memory" }
            return AiResult(RouteDecision(intent), Source.ON_DEVICE, c.ms, NEEDLE)
        }
        return structured(RouteDecision.serializer(), Prompts.route(message), 20)
    }

    /** Needle's phone-action call (tool id + its own argument names), or null when Needle isn't sure. */
    suspend fun deviceCall(request: String): AiResult<Pair<String, Map<String, String>>>? =
        needleCall(Needle.Toolset.DEVICE, request)?.let { AiResult(it.name!! to it.args, Source.ON_DEVICE, it.ms, NEEDLE) }

    /** The on-device LLM's device intent (used when Needle isn't sure). */
    suspend fun deviceIntent(request: String, today: String): AiResult<DeviceIntent> =
        structured(DeviceIntent.serializer(), Prompts.device(request, today), 160)

    /** Note/to-do action: Needle when it is sure (its five most common tools), else the on-device LLM. */
    suspend fun agentCall(request: String): AiResult<AgentCall> {
        needleCall(Needle.Toolset.ACTIONS, request)?.let { c ->
            val a = c.args
            return AiResult(AgentCall(tool = c.name!!, text = a["text"], target = a["target"], time = a["time"]), Source.ON_DEVICE, c.ms, NEEDLE)
        }
        return structured(AgentCall.serializer(), Prompts.action(request), 200)
    }

    /** A confident Needle call, or null (not installed, not sure, or failed) so the caller escalates. */
    private suspend fun needleCall(toolset: Needle.Toolset, input: String): Needle.Call? {
        if (!needle.isInstalled()) return null
        return runCatching { needle.call(toolset, input) }.onFailure { Log.w(Needle.TAG, "needle $toolset failed", it) }
            .getOrNull()?.takeIf { it.confident() }
    }

    // ---------------------------------------------------------------- cloud (optional, sealed payloads only)

    private suspend fun cloudText(payload: CloudPayload, system: String? = null): AiResult<String> {
        val r = cloud.chat(system, payload.text)
        lastCloudModel = r.model
        return AiResult(r.text, Source.IN_CLOUD, r.ms, "Fireworks")
    }

    suspend fun generalCloud(payload: CloudPayload): AiResult<String> = cloudText(payload)

    /** Cloud tool call over the redacted request (OpenAI function format): (tool, args) or null. */
    suspend fun deviceCloud(payload: CloudPayload, tools: JsonArray, system: String): AiResult<Pair<String, Map<String, String>>?> {
        val r = cloud.chat(system, payload.text, tools = tools, maxTokens = 300)
        lastCloudModel = r.model
        return AiResult(r.toolName?.let { it to r.toolArgs }, Source.IN_CLOUD, r.ms, "Fireworks")
    }

    /** Reflect over a sealed, quote-free outline, constrained by the same grammar the phone uses. */
    suspend fun reflect(payload: CloudPayload): AiResult<Reflection> {
        val d = Reflection.serializer().descriptor
        val r = cloud.chat(null, payload.text + "\n\n" + Schema.instructions(d), grammar = Schema.grammar(d), maxTokens = 1200)
        lastCloudModel = r.model
        val v = runCatching { Schema.decode(Reflection.serializer(), r.text) }.getOrElse { Reflection() }
        return AiResult(v, Source.IN_CLOUD, r.ms, "Fireworks")
    }

    /** GenUI writer: a sealed payload holding the redacted request and the *shape* of the data, never values. */
    suspend fun genui(payload: CloudPayload): AiResult<String> = cloudText(payload)

    suspend fun deepLook(payload: CloudPayload): AiResult<String> = cloudText(payload)

    // ---------------------------------------------------------------- model lifecycle

    /** One line per engine for the You screen. */
    fun modelStatus(): String = buildString {
        append(if (local.isInstalled()) "Qwen3.5-4B ready" else "Qwen3.5-4B not downloaded")
        append(" · ")
        append(if (needle.isInstalled()) "Needle ready" else "Needle not downloaded")
    }

    suspend fun warmUp(): Long = local.warmUp()

    companion object {
        const val NEEDLE = "Needle"
        private const val SYSTEM = "You are Brain2, a private assistant that runs entirely on the user's phone. Follow the instructions exactly."

        /** For callers that classify arbitrary failures (e.g. the pipeline's retry policy). */
        fun classify(e: Throwable): AiFailure = (e as? AiException)?.failure ?: AiFailure.OTHER
    }
}
