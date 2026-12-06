package app.brain2.memory

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.Schema
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Debug builds only: the phone's model for memory, recording every extraction call, so prompts can be studied and
 * replayed off the app (e.g. against the same llama.cpp server from a laptop).
 *
 * Each call appends one JSON line to [trace]: for the one-call extraction `{"prompt", "output"}` (the model's answer as
 * JSON, before ExtractionCleanup; `"error"` instead of `"output"` on failure); for LfmExtraction's calls
 * `{"call": "lfm3", "prompt", "output"}` and `{"call": "d1", "state", "answers": {id: {"q", "p"}}}`. Next to it, once: `<trace>.system.txt`
 * (the system message), `<trace>.instructions.txt` (appended to every prompt) and `<trace>.gbnf` (the grammar).
 *
 * @param inner The real models, e.g. `AiMemoryModels(ai)`.
 * @param trace The JSON-lines file; it is appended to, not cleared.
 */
class RecordingModels(private val inner: MemoryModels, private val trace: File) : MemoryModels by inner {
    private val json = Json { encodeDefaults = true }

    init {
        val d = MemExtraction.serializer().descriptor
        File(trace.path + ".system.txt").writeText(AiClient.SYSTEM)
        File(trace.path + ".instructions.txt").writeText(Schema.instructions(d))
        File(trace.path + ".gbnf").writeText(Schema.grammar(d))
    }

    override suspend fun extractOnPhone(prompt: String): MemExtraction {
        val line = try {
            inner.extractOnPhone(prompt).also { out ->
                record(buildJsonObject { put("prompt", prompt); put("output", json.encodeToString(MemExtraction.serializer(), out)) })
            }
        } catch (e: Exception) {
            record(buildJsonObject { put("prompt", prompt); put("error", e.message.orEmpty()) })
            throw e
        }
        return line
    }

    override suspend fun textWithGrammar(prompt: String, grammar: String, maxTokens: Int): String =
        inner.textWithGrammar(prompt, grammar, maxTokens).also { out ->
            record(buildJsonObject { put("call", "lfm3"); put("prompt", prompt); put("output", out) })
        }

    override suspend fun yesNo(state: String, questions: Map<String, String>): Map<String, Double> =
        inner.yesNo(state, questions).also { answers ->
            record(buildJsonObject {
                put("call", "d1"); put("state", state)
                put("answers", kotlinx.serialization.json.JsonObject(questions.mapValues { (id, q) ->
                    buildJsonObject { put("q", q); put("p", answers[id] ?: 0.0) } }))
            })
        }

    private fun record(o: kotlinx.serialization.json.JsonObject) = synchronized(this) { trace.appendText(o.toString() + "\n") }
}
