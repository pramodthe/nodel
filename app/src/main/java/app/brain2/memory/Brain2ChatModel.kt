package app.brain2.memory

import app.brain2.core.ai.AiException
import app.brain2.core.ai.AiFailure
import app.brain2.core.data.LedgerDao
import app.brain2.core.data.LedgerItem
import app.brain2.core.privacy.CloudPayload
import app.brain2.core.privacy.ConsentLevel
import app.brain2.core.privacy.NameSpotter
import app.brain2.core.privacy.ScopeEntity
import app.brain2.memory.MemExtraction
import io.github.pramodthe.relatememory.providers.AssistantReply
import io.github.pramodthe.relatememory.providers.ChatMessage
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.LLMException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Brain2's models as the memory library's LLM: the phone's model (Qwen), or the cloud model with names hidden.
 *
 * The library calls this once per message to extract facts, and for summaries. On the phone, extraction uses
 * structured output (a grammar keeps a small model to the JSON shape) and the result is handed back as the JSON the library reads. In the
 * cloud, Qwen first lists the names in the new message on the phone (a rule catches capitalised words it
 * misses); then the prompt is sealed (every known name replaced by a token, leak checks) and recorded in the privacy
 * ledger, and the names are put back on the phone before the library sees the answer. If the phone can't check a
 * message for names, the message is not sent. A call made inside [OnDeviceOnly] never goes to the cloud. No tool calling: `tools` are ignored, so use
 * memory with `getContext`, not the tool-calling agent.
 *
 * @param models Qwen and the cloud model (see [MemoryModels]); [AiMemoryModels] in the app.
 * @param scope The names to hide before a cloud call (the people, places and things Brain2 knows).
 * @param names Remembers the names found in new messages, so they stay hidden in later requests.
 * @param where Read on every call: the user's choice of extractor, e.g. `{ Where.ON_DEVICE }`.
 * @param patience How many long waits (30 s, 60 s, …) to sit through when Qwen is busy or out of quota before giving
 *     up, e.g. 0 for a call the user is waiting on, 6 for a batch.
 * @param trace Debug only: log what each cloud request carried besides the fixed instructions. Never set in the app.
 */
class Brain2ChatModel(
    private val models: MemoryModels,
    private val ledger: LedgerDao,
    private val scope: suspend () -> List<ScopeEntity>,
    private val names: NameBook = InMemoryNameBook(),
    private val where: () -> Where = { Where.ON_DEVICE },
    private val patience: Int = 0,
    private val trace: Boolean = false,
) : ChatModel {
    /** Where memory's LLM calls run. */
    enum class Where { ON_DEVICE, CLOUD }

    /** Why the last call failed (null if it worked), so a job queue can decide when to try again. */
    @Volatile var lastFailure: AiFailure? = null
        private set

    /** The model that answered the last call, e.g. "Qwen3.5-4B (NPU)" or "accounts/fireworks/models/qwen3p8-max"; "" before the first call. */
    @Volatile var lastModel: String = ""
        private set

    /**
     * Returns the model's reply text for [messages], e.g. the extraction prompt (system) and one message (user).
     *
     * @param tools Ignored: neither route uses tool calling here.
     * @param temperature 0.0 with the extraction prompt selects structured extraction on the phone.
     * @return The reply; its `toolCalls` are always empty.
     * @throws LLMException When the model can't answer (busy, out of quota, unavailable, blocked before sending);
     *     the library then skips this message's facts and reports why.
     */
    override suspend fun complete(messages: List<ChatMessage>, tools: List<JsonObject>?, temperature: Double?): AssistantReply {
        val system = messages.filter { it.role == "system" }.joinToString("\n\n") { it.content }
        val rest = messages.filter { it.role != "system" }
        val text = if (rest.size == 1) rest[0].content else rest.joinToString("\n") { "${it.role}: ${it.content}" }
        // The library's extraction call: its prompt (which spells out the JSON answer) and one message, at temperature 0.
        val extraction = temperature == 0.0 && rest.size == 1 && "\"relations\"" in system && "\"entities\"" in system
        lastFailure = null
        val route = if (kotlin.coroutines.coroutineContext[OnDeviceOnly] != null) Where.ON_DEVICE else where()
        val reply = when (route) {
            Where.ON_DEVICE -> onDevice(system, text, extraction)
            Where.CLOUD -> inCloud(system, text, extraction)
        }
        return AssistantReply(reply)
    }

    private suspend fun onDevice(system: String, text: String, extraction: Boolean): String = patiently {
        // One call per message. Gemini Nano missed the second of two statements in one message ("My budget is $150 a
        // night. I'm allergic to peanuts." gave only the budget), so it read a message a sentence at a time; Qwen reads
        // whole notes, and one call per sentence made learning about 3 times slower. [SENTENCE_AT_A_TIME] brings it back.
        val out = if (!extraction) models.textOnPhone(if (system.isEmpty()) text else "$system\n\n$text")
            else if (SENTENCE_AT_A_TIME) ExtractionCleanup.clean(JSON.encodeToString(MemExtraction.serializer(),
                PhoneExtraction.merge(PhoneExtraction.pieces(text).map { models.extractOnPhone("$system\n\n## The message\n$it") })))
            else ExtractionCleanup.clean(JSON.encodeToString(MemExtraction.serializer(), models.extractOnPhone("$system\n\n## The message\n$text")))
        lastModel = models.phoneModelName()
        out
    }

    private suspend fun inCloud(system: String, text: String, extraction: Boolean): String {
        val prompt = if (extraction) "$system\n\n$TOKEN_NOTE\n\n## The message\n$text" else if (system.isEmpty()) text else "$system\n\n$text"
        // The new text is checked for names on the phone first; if that can't be done, nothing is sent.
        val listed = patiently { models.spotNames(text).names.map { it.name to it.kind } }
        // Names found in earlier messages come back in later prompts (as earlier messages and known facts), so every
        // name ever found is hidden, not only this message's.
        names.add(NameSpotter.merge(text, listed))
        val hidden = names.scope()
        val now = System.currentTimeMillis()
        // Most of an extraction request is relate-memory's fixed instructions (about 9,500 characters, more with value
        // facts), not the user's words: under the usual 12,000 cap, learning was blocked as memory grew. The agent's
        // own requests have the same 24,000 per part (PrivateModel); every other check still applies.
        val maxChars = if (extraction) EXTRACTION_MAX_CHARS else app.brain2.core.privacy.LeakAssertions.DEFAULT_MAX_CHARS
        val payload = when (val o = CloudPayload.seal(prompt, scope() + hidden, ConsentLevel.ONE_ITEM, maxChars = maxChars)) {
            is CloudPayload.Outcome.Sealed -> o.payload
            is CloudPayload.Outcome.Blocked -> {
                ledger.insert(LedgerItem(at = now, feature = FEATURE, consentLevel = "-", model = models.cloudModel, payloadText = "",
                    payloadBytes = o.redactedPreview.length, responseBytes = 0, assertionReportJson = o.report.toJson(), status = "blocked"))
                throw LLMException("Brain2 stopped this before sending: ${o.report.failures.joinToString()}")
            }
        }
        val id = ledger.insert(LedgerItem(at = now, feature = FEATURE, consentLevel = "one_item", model = models.cloudModel,
            payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0, assertionReportJson = payload.report.toJson(), status = "pending"))
        android.util.Log.i("Brain2Memory", "cloud request: ${payload.map.size} name(s) hidden")
        if (trace) android.util.Log.i("Brain2Memory", "sent (${payload.map.size} tokens): " +
            payload.text.substringAfterLast("If there is nothing:").substringAfter('\n').replace('\n', ' ').take(1500))
        // The cloud has a per-minute limit of its own: wait it out like a busy phone model, when the caller has the patience.
        var waits = 0
        while (true) {
            try {
                val out = models.cloudText(payload)
                ledger.finalize(id, "sent", payload.text, out.length, models.lastCloudModel)
                lastModel = models.lastCloudModel
                // So the library's evidence check sees the message's own words.
                return if (extraction) ExtractionCleanup.clean(NamesBack.restore(out, payload.map.tokens, payload.text.substringAfterLast("## The message\n"), text))
                    else NamesBack.restore(out, payload.map.tokens)
            } catch (e: AiException) {
                lastFailure = e.failure
                android.util.Log.w("Brain2Memory", "cloud model call failed: ${e.message?.take(400)}")
                if (e.failure == AiFailure.QUOTA && waits < patience) { waits++; delay(30_000L * waits); continue }
                ledger.fail(id, models.lastCloudModel.ifBlank { models.cloudModel })
                throw LLMException("Cloud model: ${e.failure.name.lowercase().replace('_', ' ')}", e)
            }
        }
    }

    /**
     * Lists the names in a question on the phone (Qwen, plus a rule for capitalised words it misses), so they
     * are hidden in every cloud request about it from now on. Call it before the question goes anywhere.
     *
     * @param question What the user asked, e.g. "What did Anna recommend?".
     * @throws LLMException If the phone can't check the question (the phone's model busy, not downloaded, or failing): then nothing
     *     about it may go to the cloud.
     */
    suspend fun checkNames(question: String) {
        val listed = try {
            patiently { models.spotNames(question).names.map { it.name to it.kind } }
        } catch (e: AiException) {
            throw LLMException("The phone's model couldn't check the question: ${e.failure.name.lowercase().replace('_', ' ')}", e)
        }
        names.add(NameSpotter.merge(question, listed))
    }

    // AiClient already retries short blips (a few seconds). Busy or out of quota beyond that is a rate limit that
    // clears in minutes: wait it out only when the caller said it has the patience.
    private suspend fun <T> patiently(block: suspend () -> T): T {
        var waits = 0
        while (true) {
            try {
                return block()
            } catch (e: AiException) {
                lastFailure = e.failure
                android.util.Log.w("Brain2Memory", "phone model call failed: ${e.message?.take(400)}")
                val clears = e.failure == AiFailure.BUSY || e.failure == AiFailure.QUOTA
                if (!clears || waits >= patience) throw LLMException("Phone model: ${e.failure.name.lowercase().replace('_', ' ')}", e)
                waits++
                delay(30_000L * waits)
            }
        }
    }

    private companion object {
        /** Read a message for memory a sentence at a time on the phone (a Gemini Nano workaround), instead of whole. */
        const val SENTENCE_AT_A_TIME = false
        private const val FEATURE = "memory"
        /** The size cap for an extraction request: its fixed instructions plus one message and a little context. */
        const val EXTRACTION_MAX_CHARS = 24_000
        private val JSON = Json { encodeDefaults = true }
        private const val TOKEN_NOTE = "Names in the text below are hidden as tokens such as [PERSON_1] or [PLACE_2]. " +
            "A token is that entity's name: write it exactly as it appears, with its square brackets, and never guess the real name."
    }
}
