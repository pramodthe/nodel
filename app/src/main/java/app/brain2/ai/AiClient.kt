package app.brain2.ai

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.brain2.privacy.CloudPayload
import app.brain2.trace.Span
import app.brain2.trace.Tracing
import app.brain2.trace.Tracing.SpanType
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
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

    private suspend fun <T> structured(task: String, serializer: KSerializer<T>, prompt: String, maxTokens: Int): AiResult<T> {
        val d = serializer.descriptor
        val full = prompt + "\n\n" + Schema.instructions(d)
        return Tracing.span("qwen.$task", SpanType.LLM, mapOf("system" to SYSTEM, "prompt" to full, "grammar" to d.serialName, "max_tokens" to maxTokens)) { s ->
            val g = generate(s, full, Schema.grammar(d), maxTokens)
            val value = try { Schema.decode(serializer, g.text) } catch (e: Exception) {
                s.meta("parsed" to false)
                throw AiException(AiFailure.OTHER, IllegalStateException("unparseable model output: ${g.text.take(160)}", e))
            }
            s.output("parsed" to runCatching { TRACE_JSON.encodeToJsonElement(serializer, value) }.getOrNull()).meta("parsed" to true)
            AiResult(value, Source.ON_DEVICE, g.ms, localEngine())
        }
    }

    /** One Qwen call on the NPU, recorded on [s] (raw text, tokens, speed). */
    private suspend fun generate(s: Span, prompt: String, grammar: String?, maxTokens: Int): LocalLlm.Generation {
        s.model("Qwen3.5-4B", "on-device:${local.unit.ifEmpty { "npu" }}")
        val g = try { local.generate(SYSTEM, prompt, grammar, maxTokens) } catch (e: AiException) { throw e } catch (e: Exception) {
            throw AiException(AiFailure.OTHER, e)
        }
        s.output("text" to g.text).usage(g.promptTokens, g.generatedTokens).meta("latency_ms" to g.ms, "decode_tps" to g.decodeTps)
        return g
    }

    private fun localEngine() = "Qwen on the ${local.unit.ifEmpty { "npu" }.uppercase()}"

    suspend fun extract(noteDate: String, text: String): AiResult<Extraction> =
        structured("extract", Extraction.serializer(), Prompts.extract(noteDate, text), 1_500)   // 900 truncated notes once entity lists were filled

    /** Question → ParsedQuery (raw question: on the device only). */
    suspend fun parse(today: String, question: String): AiResult<ParsedQuery> =
        structured("parse", ParsedQuery.serializer(), Prompts.parse(today, question), 200)

    /** Document or photo structuring from its recognised text (on the device only). */
    suspend fun docFields(ocrText: String, @Suppress("UNUSED_PARAMETER") image: android.graphics.Bitmap): AiResult<DocFields> {
        val r = structured("doc", DocFields.serializer(), Prompts.doc(ocrText), 300)
        return r.copy(value = r.value.copy(date = app.brain2.agent.DateResolver.normalizeDate(r.value.date) ?: r.value.date))
    }

    suspend fun receipt(ocrText: String, @Suppress("UNUSED_PARAMETER") image: android.graphics.Bitmap): AiResult<ReceiptFields> {
        val r = structured("receipt", ReceiptFields.serializer(), Prompts.receipt(ocrText), 200)
        return r.copy(value = r.value.copy(date = app.brain2.agent.DateResolver.normalizeDate(r.value.date) ?: r.value.date))
    }

    // ---------------------------------------------------------------- on-device, free text

    /**
     * Answer over numbered sources. The payload is sealed (redacted + leak-checked) because answers may be shown
     * next to cloud content; it is answered on the device.
     */
    suspend fun answer(payload: CloudPayload): AiResult<String> = text("answer", payload.text, 600)

    /** General agent on the phone (raw message: on the device only). */
    suspend fun general(prompt: String): AiResult<String> = text("general", prompt, 500)

    private suspend fun text(task: String, prompt: String, maxTokens: Int): AiResult<String> =
        Tracing.span("qwen.$task", SpanType.LLM, mapOf("system" to SYSTEM, "prompt" to prompt, "max_tokens" to maxTokens)) { s ->
            val g = generate(s, prompt, null, maxTokens)
            AiResult(g.text, Source.ON_DEVICE, g.ms, localEngine())
        }

    // ---------------------------------------------------------------- confidence-gated routing (Needle → Qwen)

    /** Router: device | memory | general | notes. Needle when it is sure, else the on-device LLM. */
    suspend fun route(message: String): AiResult<RouteDecision> {
        needleCall(Needle.Toolset.ROUTER, message)?.let { c ->
            val intent = when (c.name) { Needle.PHONE -> "device"; Needle.NOTES -> "notes"; Needle.GENERAL -> "general"; else -> "memory" }
            return AiResult(RouteDecision(intent), Source.ON_DEVICE, c.ms, NEEDLE)
        }
        return structured("route", RouteDecision.serializer(), Prompts.route(message), 20)
    }

    /** Needle's phone-action call (tool id + its own argument names), or null when Needle isn't sure. */
    suspend fun deviceCall(request: String): AiResult<Pair<String, Map<String, String>>>? =
        needleCall(Needle.Toolset.DEVICE, request)?.let { AiResult(it.name!! to it.args, Source.ON_DEVICE, it.ms, NEEDLE) }

    /** The on-device LLM's device intent (used when Needle isn't sure). */
    suspend fun deviceIntent(request: String, today: String): AiResult<DeviceIntent> =
        structured("device", DeviceIntent.serializer(), Prompts.device(request, today), 160)

    /** Note/to-do action: Needle when it is sure (its five most common tools), else the on-device LLM. */
    suspend fun agentCall(request: String): AiResult<AgentCall> {
        needleCall(Needle.Toolset.ACTIONS, request)?.let { c ->
            val a = c.args
            return AiResult(AgentCall(tool = c.name!!, text = a["text"], target = a["target"], time = a["time"]), Source.ON_DEVICE, c.ms, NEEDLE)
        }
        return structured("action", AgentCall.serializer(), Prompts.action(request), 200)
    }

    /** A confident Needle call, or null (not installed, not sure, or failed) so the caller escalates. */
    private suspend fun needleCall(toolset: Needle.Toolset, input: String): Needle.Call? {
        if (!needle.isInstalled()) return null
        return Tracing.span("needle.${toolset.name.lowercase()}", SpanType.LLM, mapOf("input" to input)) { s ->
            s.model("Cactus Needle 3", "on-device:cpu")
            val c = runCatching { needle.call(toolset, input) }.onFailure { Log.w(Needle.TAG, "needle $toolset failed", it) }.getOrNull()
            // "accepted" is the routing decision: below the threshold the caller escalates to Qwen.
            s.output("tool" to c?.name, "args" to c?.args, "confidence" to c?.confidence, "sure" to c?.sure, "accepted" to (c?.confident() == true))
                .meta("latency_ms" to c?.ms, "threshold" to Needle.CONFIDENT, "failed" to (c == null))
            c?.takeIf { it.confident() }
        }
    }

    // ---------------------------------------------------------------- cloud (optional, sealed payloads only)

    /** One Fireworks call over a sealed payload (already redacted, so the trace holds only what the cloud saw). */
    private suspend fun cloudChat(task: String, system: String?, user: String, grammar: String? = null, tools: JsonArray? = null,
                                  maxTokens: Int = 1024): Fireworks.Reply =
        Tracing.span("fireworks.$task", SpanType.LLM, mapOf("system" to system, "prompt" to user, "tools" to tools?.size, "max_tokens" to maxTokens)) { s ->
            val r = cloud.chat(system, user, grammar = grammar, tools = tools, maxTokens = maxTokens)
            lastCloudModel = r.model
            s.model(r.model, "fireworks").output("text" to r.text, "tool" to r.toolName, "args" to r.toolArgs.ifEmpty { null }).meta("latency_ms" to r.ms)
            r
        }

    private suspend fun cloudText(task: String, payload: CloudPayload, system: String? = null): AiResult<String> {
        val r = cloudChat(task, system, payload.text)
        return AiResult(r.text, Source.IN_CLOUD, r.ms, "Fireworks")
    }

    suspend fun generalCloud(payload: CloudPayload): AiResult<String> = cloudText("general", payload)

    /** Cloud tool call over the redacted request (OpenAI function format): (tool, args) or null. */
    suspend fun deviceCloud(payload: CloudPayload, tools: JsonArray, system: String): AiResult<Pair<String, Map<String, String>>?> {
        val r = cloudChat("device", system, payload.text, tools = tools, maxTokens = 300)
        return AiResult(r.toolName?.let { it to r.toolArgs }, Source.IN_CLOUD, r.ms, "Fireworks")
    }

    /** Reflect over a sealed, quote-free outline, constrained by the same grammar the phone uses. */
    suspend fun reflect(payload: CloudPayload): AiResult<Reflection> {
        val d = Reflection.serializer().descriptor
        val r = cloudChat("reflect", null, payload.text + "\n\n" + Schema.instructions(d), grammar = Schema.grammar(d), maxTokens = 1200)
        val v = runCatching { Schema.decode(Reflection.serializer(), r.text) }.getOrElse { Reflection() }
        return AiResult(v, Source.IN_CLOUD, r.ms, "Fireworks")
    }

    /** GenUI writer: a sealed payload holding the redacted request and the *shape* of the data, never values. */
    suspend fun genui(payload: CloudPayload): AiResult<String> = cloudText("genui", payload)

    suspend fun deepLook(payload: CloudPayload): AiResult<String> = cloudText("deep_look", payload)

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
        private val TRACE_JSON = Json { encodeDefaults = true }
        private const val SYSTEM = "You are Brain2, a private assistant that runs entirely on the user's phone. Follow the instructions exactly."

        /** For callers that classify arbitrary failures (e.g. the pipeline's retry policy). */
        fun classify(e: Throwable): AiFailure = (e as? AiException)?.failure ?: AiFailure.OTHER
    }
}
