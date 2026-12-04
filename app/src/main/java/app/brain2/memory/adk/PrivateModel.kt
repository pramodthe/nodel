package app.brain2.memory.adk

import android.util.Log
import app.brain2.core.data.LedgerDao
import app.brain2.core.data.LedgerItem
import app.brain2.core.privacy.CloudPayload
import app.brain2.core.privacy.ConsentLevel
import app.brain2.core.privacy.ScopeEntity
import app.brain2.memory.HealthGuard
import app.brain2.memory.NamesBack
import com.google.adk.kt.models.LlmCapabilities
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import app.brain2.core.ai.Fireworks
import com.google.adk.kt.models.openai.ChatCompletions
import com.google.adk.kt.types.HttpOptions
import kotlin.time.Duration.Companion.seconds
import io.github.pramodthe.relatememory.providers.LLMException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList

/**
 * The cloud model (Fireworks) for the ADK agents, with Brain2's privacy rules around every call.
 *
 * Before a request leaves the phone, lines that came from health notes are dropped ([HealthGuard]) and every name
 * Brain2 knows becomes a token such as `[PERSON_1]`: in the instructions, the question, and earlier tool calls and their
 * results. The leak checks run on every part; a part that fails stops the request. Each request is listed in the
 * privacy ledger with exactly what was sent. In the reply, names are put back on the phone, in the text and in tool
 * arguments, so a tool runs with the real name and the answer reads naturally.
 *
 * A name gets the same token in every part, because tokens follow the order of the name list, not the text.
 *
 * @param models The cloud models to try in order: the main one, then any lighter ones for when it is overloaded.
 * @param ledger The privacy ledger.
 * @param scope The names to hide, read once per request.
 * @param guard What came from health notes, for this turn.
 * @param log Where to note how many names were hidden and which model failed (never what was sent).
 */
class PrivateModel(
    private val models: List<Model>,
    private val ledger: LedgerDao,
    private val scope: suspend () -> List<ScopeEntity>,
    private val guard: HealthGuard,
    private val log: (String) -> Unit = { Log.i(TAG, it) },
    /** How its requests are labelled in the ledger ("What left this phone"), e.g. "ask" or "think_ahead". */
    private val feature: String = FEATURE,
) : Model {
    init { require(models.isNotEmpty()) { "PrivateModel needs at least one model" } }

    override val name: String get() = models.first().name
    override val capabilities: LlmCapabilities get() = models.first().capabilities

    override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> = flow {
        val at = System.currentTimeMillis()
        val started = System.nanoTime()
        val names = scope()
        val scoped = (System.nanoTime() - started) / 1e9
        val sealer = Sealer(names, guard)
        val sealed = try {
            sealer.seal(request)
        } catch (e: Blocked) {
            ledger.insert(LedgerItem(at = at, feature = feature, consentLevel = "-", model = name, payloadText = "",
                payloadBytes = e.preview.length, responseBytes = 0, assertionReportJson = e.report, status = "blocked"))
            throw LLMException("Brain2 stopped this before sending: ${e.message}")
        }
        val id = ledger.insert(LedgerItem(at = at, feature = feature, consentLevel = "answer_fallback", model = name,
            payloadText = sealer.sent, payloadBytes = sealer.sent.length, responseBytes = 0, assertionReportJson = sealer.report, status = "pending"))
        val sealing = (System.nanoTime() - started) / 1e9
        log("cloud request (ADK): ${sealer.tokens.size} name(s) hidden in %.1f s (scope of ${names.size} read in %.1f s; ${sealer.partCount} part(s)), ".format(sealing, scoped) +
            "${request.config.tools.orEmpty().sumOf { it.functionDeclarations.orEmpty().size }} tool(s) offered")
        var failure: Exception? = null
        for ((i, model) in models.withIndex()) {
            try {
                val asked = System.nanoTime()
                val replies = model.generateContent(sealed, stream).toList()
                val answering = (System.nanoTime() - asked) / 1e9
                ledger.finalize(id, "sent", sealer.sent, replies.sumOf { it.content?.text()?.length ?: 0 }, model.name)
                // What came back, without its words: tool calls by name, text length, why the model stopped.
                log("cloud reply (ADK) in %.1f s: ".format(answering) + replies.joinToString(" | ") { r ->
                    val calls = r.content?.parts.orEmpty().mapNotNull { it.functionCall?.name }
                    "calls=$calls text=${r.content?.text()?.length ?: 0} finish=${r.finishReason} error=${r.errorCode ?: "-"} ${r.errorMessage?.take(80) ?: ""}"
                })
                replies.forEach { emit(sealer.restore(it)) }
                return@flow
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
                log("${model.name} failed: ${e.message?.take(300)}")
                if (i == models.lastIndex || !overloaded(e)) break
            }
        }
        ledger.fail(id, name)
        throw LLMException("Cloud model: ${failure?.message?.take(200)}", failure)
    }

    companion object {
        private const val TAG = "Brain2Memory"
        private const val FEATURE = "ask"

        /**
         * An ADK agent's model: the user's Fireworks model through ADK's OpenAI-compatible client, wrapped in Brain2's
         * privacy rules. Reads the key and model name now, so build one per request to follow changes on the You screen.
         *
         * @param fireworks The saved key and model.
         * @param feature How its requests are labelled in the ledger, e.g. "think_ahead"; "ask" by default.
         * @throws LLMException If no Fireworks key is saved.
         */
        fun fireworks(fireworks: Fireworks, ledger: LedgerDao, scope: suspend () -> List<ScopeEntity>, guard: HealthGuard,
                      feature: String = FEATURE): PrivateModel {
            val key = fireworks.apiKey?.takeIf { it.isNotBlank() } ?: throw LLMException("No Fireworks key saved, so there is no cloud model")
            val model = ChatCompletions(fireworks.model, key, HttpOptions(baseUrl = Fireworks.BASE_URL, timeout = 90.seconds))
            return PrivateModel(listOf(model), ledger, scope, guard, feature = feature)
        }

        // Overloaded, or it thought for so long that the request timed out: the lighter model answers instead.
        private fun overloaded(e: Exception): Boolean {
            val m = buildString { var c: Throwable? = e; while (c != null) { append(c.message.orEmpty().lowercase()); append(' '); c = c.cause } }
            return listOf("high demand", "overloaded", "unavailable", "503", "allotted time", "timed out").any { it in m }
        }
    }
}

// The longest part of a request: the instructions with the memory block, or one tool result.
private const val PART_MAX_CHARS = 24_000

/** A part of a request failed the leak checks. */
private class Blocked(val report: String, val preview: String, failures: List<String>) : Exception(failures.joinToString())

/** Seals one request part by part, and puts the names back in the reply with the same tokens. */
private class Sealer(private val scope: List<ScopeEntity>, private val guard: HealthGuard) {
    /** Token → real name, for every token used in this request. */
    val tokens = LinkedHashMap<String, String>()
    private val parts = mutableListOf<String>()
    private val reports = mutableListOf<String>()

    /** How many text parts were sealed. */
    val partCount: Int get() = parts.size
    /** Everything that leaves the phone, part by part, for the ledger. */
    val sent: String get() = parts.joinToString("\n\n")
    /** The leak checks' findings for every part (empty lists when they passed). */
    val report: String get() = reports.joinToString(",", "[", "]")

    fun seal(r: LlmRequest): LlmRequest = r.copy(
        contents = r.contents.map(::content),
        config = r.config.copy(systemInstruction = r.config.systemInstruction?.let(::content)),
    )

    fun restore(r: LlmResponse): LlmResponse = r.copy(content = r.content?.let { c ->
        c.copy(parts = c.parts.map { p ->
            p.copy(
                text = p.text?.let { NamesBack.restore(it, tokens) },
                functionCall = p.functionCall?.let { f -> f.copy(args = f.args.mapValues { (_, v) -> back(v) }) },
            )
        })
    })

    private fun content(c: Content) = c.copy(parts = c.parts.map(::part))

    // Text and tool results can carry what came from health notes; the model's own tool arguments can't.
    private fun part(p: Part): Part = p.copy(
        text = p.text?.let { seal(guard.strip(it)) },
        functionCall = p.functionCall?.let { f -> f.copy(args = f.args.mapValues { (_, v) -> value(v, strip = false) }) },
        functionResponse = p.functionResponse?.let { f -> f.copy(response = f.response.mapValues { (_, v) -> value(v, strip = true) }) },
    )

    private fun value(v: Any?, strip: Boolean): Any? = when (v) {
        is String -> seal(if (strip) guard.strip(v) else v)
        is Map<*, *> -> v.entries.associate { (k, x) -> k.toString() to value(x, strip) }
        is List<*> -> v.map { value(it, strip) }
        else -> v
    }

    private fun back(v: Any?): Any? = when (v) {
        is String -> NamesBack.restore(v, tokens)
        is Map<*, *> -> v.entries.associate { (k, x) -> k.toString() to back(x) }
        is List<*> -> v.map(::back)
        else -> v
    }

    private fun seal(text: String): String {
        if (text.isBlank()) return text
        return when (val o = CloudPayload.seal(text, scope, ConsentLevel.ANSWER_FALLBACK, maxChars = PART_MAX_CHARS)) {
            is CloudPayload.Outcome.Sealed -> {
                tokens += o.payload.map.tokens
                reports += o.payload.report.toJson()
                parts += o.payload.text
                o.payload.text
            }
            is CloudPayload.Outcome.Blocked -> throw Blocked(o.report.toJson(), o.redactedPreview, o.report.failures)
        }
    }
}
