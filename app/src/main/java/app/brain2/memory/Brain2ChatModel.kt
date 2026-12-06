package app.brain2.memory

import app.brain2.core.ai.AiException
import app.brain2.core.ai.AiFailure
import io.github.pramodthe.relatememory.providers.AssistantReply
import io.github.pramodthe.relatememory.providers.ChatMessage
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.LLMException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * The phone's model as the memory library's LLM.
 *
 * The library calls this once per message to extract facts, and for summaries and its agent's answers. Extraction is
 * [LfmExtraction] (LFM3 names what the message mentions, d1 decides the facts) when d1 is on the phone, else one LFM3
 * call with structured output; either way the result is handed back as the JSON the library reads. No tool calling: `tools` are ignored, so the library's agent runs without tools.
 *
 * @param models The phone's model (see [MemoryModels]); [AiMemoryModels] in the app.
 * @param patience How many long waits (30 s, 60 s, …) to sit through when the model is busy before giving up, e.g. 0
 *     for a call the user is waiting on, 6 for a batch.
 */
class Brain2ChatModel(
    private val models: MemoryModels,
    private val patience: Int = 0,
) : ChatModel {
    /** Why the last call failed (null if it worked), so a job queue can decide when to try again. */
    @Volatile var lastFailure: AiFailure? = null
        private set

    /** The model that answered the last call, e.g. "LFM3-1.7B (NPU)"; "" before the first call. */
    @Volatile var lastModel: String = ""
        private set

    /**
     * Returns the model's reply text for [messages], e.g. the extraction prompt (system) and one message (user).
     *
     * @param tools Ignored: no tool calling here.
     * @param temperature 0.0 with the extraction prompt selects structured extraction.
     * @return The reply; its `toolCalls` are always empty.
     * @throws LLMException When the model can't answer (busy, not downloaded, failing); the library then skips this
     *     message's facts and reports why.
     */
    override suspend fun complete(messages: List<ChatMessage>, tools: List<JsonObject>?, temperature: Double?): AssistantReply {
        val system = messages.filter { it.role == "system" }.joinToString("\n\n") { it.content }
        val rest = messages.filter { it.role != "system" }
        val text = if (rest.size == 1) rest[0].content else rest.joinToString("\n") { "${it.role}: ${it.content}" }
        // The library's extraction call: its prompt (which spells out the JSON answer) and one message, at temperature 0.
        val extraction = temperature == 0.0 && rest.size == 1 && "\"relations\"" in system && "\"entities\"" in system
        lastFailure = null
        val reply = patiently {
            when {
                !extraction -> models.textOnPhone(if (system.isEmpty()) text else "$system\n\n$text")
                // LFM3 names things and d1 decides the facts (see LfmExtraction); without d1, one LFM3 call does all.
                models.canDecide() -> ExtractionCleanup.clean(LfmExtraction.extract(system, text, models))
                else -> ExtractionCleanup.clean(JSON.encodeToString(MemExtraction.serializer(), models.extractOnPhone("$system\n\n## The message\n$text")))
            }
        }
        lastModel = models.phoneModelName()
        return AssistantReply(reply)
    }

    // AiClient already retries short blips (a few seconds). Busy beyond that clears in minutes: wait it out only when
    // the caller said it has the patience.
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
        private val JSON = Json { encodeDefaults = true }
    }
}
