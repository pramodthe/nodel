package app.brain2.memory

import android.util.Log
import app.brain2.core.privacy.HealthWords
import app.brain2.memory.adk.AdkMemoryAgent
import app.brain2.retrieval.AskAgent
import app.brain2.retrieval.AskEngine
import app.brain2.retrieval.ToolUse
import io.github.pramodthe.relatememory.agent.Agent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Answers Ask's memory questions.
 *
 * Two ways:
 * - in the cloud, with tools: a Google ADK agent with relate-memory as its memory ([AdkMemoryAgent]). The cloud model
 *   sees every name hidden and nothing from health sources; the turn is saved and learned from, and recorded as a
 *   reasoning trace.
 * - on the phone, without tools: Qwen answers from what memory picked (relate-memory's own agent). Used for a
 *   question that mentions health, when the user keeps everything on the phone, and when the cloud agent failed or
 *   found nothing (it can't see health sources, so the phone's model gets a turn with everything memory has). Its
 *   turns are saved, not learned from.
 *
 * @param cloud The cloud agent.
 * @param phone The model for the phone agent: a [Brain2ChatModel] that always runs on the phone.
 * @param names Checks a question's names on the phone before it goes to the cloud (see [Brain2ChatModel.checkNames]).
 * @param healthSessions Returns the memory conversations of sources about health, whose words must not reach the cloud.
 * @param inCloud Read on every question: true if the user lets Brain2 use the cloud model with names hidden.
 */
class MemoryAgent(
    private val memory: Brain2Memory,
    private val cloud: AdkMemoryAgent,
    private val phone: Brain2ChatModel,
    private val names: Brain2ChatModel,
    private val healthSessions: suspend () -> List<String>,
    /** The memory session the chat writes to now (see MemoryPrefs.chatSession). */
    private val session: () -> String = { Brain2Memory.CHAT },
    private val inCloud: () -> Boolean,
) : AskAgent {
    /**
     * Answers [question] from memory, e.g. "Which country do I live in?".
     *
     * @return The answer with its trace id and the tool calls that found it (empty on the phone).
     * @throws io.github.pramodthe.relatememory.providers.LLMException If no model could answer. If the phone couldn't
     *     check the question's names, nothing was saved; after that point the question is saved, with a failed trace.
     */
    override suspend fun ask(question: String): AskAgent.Reply {
        val q = question.trim()
        if (inCloud() && !HealthWords.matches(q)) {
            // The answer is most likely in a health note, which the cloud never sees: it would only search in vain.
            if (privateEvidence(q)) {
                Log.i(Brain2Memory.TAG, "the closest matches are health sources: answering on the phone from the notes")
                return AskAgent.Reply("", null, emptyList(), onPhone = true, seconds = 0.0)
            }
            val reply = try {
                inTheCloud(q)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(Brain2Memory.TAG, "cloud agent failed; the phone's model answers instead", e)
                null
            }
            if (reply != null && !AskEngine.declined(reply.text)) return reply
            // Found nothing: the turn leaves the chat, and the notes answer (the phone's small model, with the same
            // memory minus nothing the cloud couldn't see, has never found more). Failed: the phone's model answers.
            if (reply != null) { discard(reply.savedIds); return reply.copy(savedIds = emptyList()) }
            dropUnanswered(q)
        }
        val reply = try {
            run(q, phone, tools = false)
        } catch (e: Exception) {
            if (e !is CancellationException) dropUnanswered(q)
            throw e
        }
        // Found nothing either: the turn leaves memory's chat, so "I don't have that" never comes back as context.
        if (AskEngine.declined(reply.text)) discard(reply.savedIds)
        return reply
    }

    /**
     * Records the user's verdict on an answer, so similar questions can reuse a confirmed answer and skip a wrong one.
     *
     * @param traceId From the answer's [AskAgent.Reply.traceId].
     * @param verdict "up", "down", or null to clear it.
     * @return After a "down": the stored facts the answer relied on, each with whether it is still current. Null
     *     otherwise; empty if it relied on none.
     */
    suspend fun feedback(traceId: String, verdict: String?): List<Pair<String, Boolean>>? = memory.use { m ->
        m.setFeedback(Brain2Memory.USER, traceId, verdict)
        if (verdict == "down") m.client.reasoning.factsUsed(Brain2Memory.USER, traceId) else null
    }

    /**
     * Returns true if [text] touches the user's health as their notes show it: a health word, a name only health
     * notes mention (a medicine such as "Keppra"), a line from a health note, or a question whose closest memories
     * come from health notes. For features that would send [text] to the cloud. Searches memory each time.
     */
    suspend fun aboutHealth(text: String): Boolean {
        if (app.brain2.core.privacy.HealthWords.matches(text)) return true
        val guard = runCatching { memory.use { m -> HealthGuard.load(m, healthSessions()) } }.getOrDefault(HealthGuard.WORDS_ONLY)
        return guard.strip(text).isBlank() || privateEvidence(text)
    }

    // True if one of the messages closest to the question comes from a health source (searched on the phone).
    private suspend fun privateEvidence(question: String): Boolean = runCatching {
        val health = healthSessions().toSet()
        health.isNotEmpty() && memory.use { m -> m.search(question, Brain2Memory.USER, limit = PRIVATE_CHECK) }
            .messages.take(PRIVATE_CHECK).any { it.sessionId in health }
    }.onFailure { Log.w(Brain2Memory.TAG, "couldn't check for health matches", it) }.getOrDefault(false)

    /**
     * Something the user told Brain2 in the chat ("My sister Anna lives in Melbourne"): Brain2 replies, the turn is saved in
     * the chat session, and memory learns from that chat message, so each fact links to the message that stated it.
     * About health, it stays on the phone: Qwen replies and learns there.
     *
     * @return The reply, with the ids of the facts learned ([AskAgent.Reply.learned]; empty if nothing new).
     * @throws io.github.pramodthe.relatememory.providers.LLMException If no model could reply.
     */
    suspend fun tell(text: String): AskAgent.Reply {
        val q = text.trim()
        if (inCloud() && !aboutHealth(q)) {
            val reply = runCatching { inTheCloud(q, learn = true) }
                .onFailure { if (it is CancellationException) throw it; Log.w(Brain2Memory.TAG, "cloud agent failed to take what was told; the phone learns it", it) }
                .getOrNull()
            if (reply != null) return reply
            dropUnanswered(q)
        }
        return run(q, phone, tools = false, learn = true)
    }

    /**
     * Answer one chat message as Brain2's one agent, the way relate-memory's agent handles a turn.
     *
     * Every message comes here, a question or not: the agent reads memory (preferences, similar past tasks, this
     * chat's older and recent messages), answers, and saves the turn (question and reply) in this chat's session. It
     * doesn't learn from the turn: the chat does that after the reply is shown (see [record] and [learnFrom]), so the
     * reply isn't held up. In the cloud, with memory's tools and names hidden; on the phone (Qwen, no tools) for a
     * message about health, when the user keeps everything on the phone, or if the cloud failed.
     *
     * @param text What the user wrote, e.g. "hi I like apple" or "What book am I reading?".
     * @return The reply with its trace id and tool calls (none on the phone).
     * @throws io.github.pramodthe.relatememory.providers.LLMException If no model could answer.
     */
    suspend fun chat(text: String): AskAgent.Reply {
        val q = text.trim()
        if (inCloud() && !aboutHealth(q)) {
            val reply = runCatching { inTheCloud(q) }
                .onFailure { if (it is CancellationException) throw it; Log.w(Brain2Memory.TAG, "cloud agent failed; the phone's model answers instead", it) }
                .getOrNull()
            if (reply != null) return reply
            dropUnanswered(q)
        }
        return run(q, phone, tools = false)
    }

    private suspend fun inTheCloud(question: String, learn: Boolean = false): AskAgent.Reply {
        // Before anything is saved or sent: what came from health sources is known, and the phone has checked the names.
        val health = runCatching { memory.use { m -> HealthGuard.load(m, healthSessions()) } }
            .onFailure { Log.w(Brain2Memory.TAG, "couldn't read the health notes; leaving out health words only", it) }
            .getOrDefault(HealthGuard.WORDS_ONLY)
        names.checkNames(question)
        return cloud.ask(question, health, session(), learn)
    }

    private suspend fun run(question: String, llm: Brain2ChatModel, tools: Boolean, learn: Boolean = false): AskAgent.Reply = memory.use { m ->
        val started = System.nanoTime()
        // [learn]: the user told Brain2 something, so the agent writes long-term memory from this turn; a question doesn't.
        // Brain2's ontology, as for every other way memory learns: without it the agent's writer uses the library's own,
        // which drops the user's work and goals ("I'm an engineer").
        val turn = Agent(m.client, llm, userId = Brain2Memory.USER, useTools = tools, writeMemory = learn, ontology = memory.ontology)
            .handleTurn(session(), question)
        val seconds = (System.nanoTime() - started) / 1e9
        val saved = m.client.shortTerm.getLast(Brain2Memory.USER, session(), 2)
            .filter { (it.role == "user" && it.content == question) || (it.role == "assistant" && it.content == turn.reply) }
        Log.i(Brain2Memory.TAG, "agent (${if (tools) "cloud" else "phone"}, %.1f s): ${turn.toolCalls.size} tool call(s)".format(seconds) +
            turn.toolCalls.joinToString("") { "; ${it.name}(${it.arguments.take(60)}) -> ${if (it.found) "found" else "nothing"}" })
        AskAgent.Reply(turn.reply.trim(), turn.traceId, turn.toolCalls.map { ToolUse(it.step, it.name, it.arguments, it.result, it.found) },
            onPhone = !tools, seconds = seconds, savedIds = saved.map { it.id }, learned = turn.memoryUpdate?.relations?.mapNotNull { it.id }.orEmpty())
    }

    /** A chat turn's messages as saved in memory, ready to learn from with [learnFrom]. */
    class SavedTurn(val session: String, val messages: List<io.github.pramodthe.relatememory.memory.Message>)

    /**
     * Save a chat turn into this chat's conversation, whichever agent answered it.
     *
     * relate-memory keeps every turn of a conversation. The memory agent saves its own turns; this saves the rest (the
     * health, phone, web and general agents' turns), so short-term memory holds the whole chat, in order. When the
     * memory agent already saved this turn (its question is the newest user message saved since the turn started),
     * nothing is saved again, and its saved messages are returned unless it already learned from them.
     *
     * @param question The user's message, e.g. "hi I like apple".
     * @param reply What Brain2 showed in reply, e.g. "You have 3512 steps left today."; null or blank saves the question alone.
     * @param since When the turn started, in epoch milliseconds: a copy of the question saved before then is an earlier turn's.
     * @param learned True if this turn was already learned from (a told turn learns as it is answered).
     * @return The turn's saved messages, to learn from; null if there is nothing to learn (already learned, or blank).
     */
    suspend fun record(question: String, reply: String?, since: Long, learned: Boolean = false): SavedTurn? = memory.use { m ->
        val st = m.client.shortTerm
        val session = session()
        val q = question.trim()
        if (q.isEmpty()) return@use null
        val last = st.getLast(Brain2Memory.USER, session, 4)
        if (alreadySaved(last, q, since)) {
            if (learned) return@use null
            // The memory agent saved this turn (its question and answer) but learned nothing from a question.
            val mine = last.filter { (it.createdAt?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE) >= since }
            return@use SavedTurn(session, mine).takeIf { mine.isNotEmpty() }
        }
        val saved = listOfNotNull(st.addMessage(Brain2Memory.USER, session, "user", q),
            reply?.trim()?.takeIf { it.isNotEmpty() }?.let { st.addMessage(Brain2Memory.USER, session, "assistant", it) })
        SavedTurn(session, saved)
    }

    /**
     * Return the "maybe the same" pairs waiting for the user's answer (relate-memory's `duplicates`).
     *
     * Memory merges two entities on its own only when the evidence is clear (a shared word in their names and two
     * shared neighbours, or a role word that is already one person's alias). When it is weaker, it keeps both and
     * flags the pair for the user to decide.
     *
     * @return The pairs, oldest first, each with a few current facts of both. Empty if none.
     */
    suspend fun duplicates(): List<io.github.pramodthe.relatememory.memory.DuplicatePair> = memory.use { it.duplicates(Brain2Memory.USER) }

    /**
     * Answer a "maybe the same" pair (relate-memory's `settleDuplicate`).
     *
     * @param pair The pair, from [duplicates].
     * @param same True merges the two (a real name is kept over a role word); false keeps them apart for good, and no
     *     automatic rule merges or flags them again.
     * @return What was done ("merged" with the kept name, or "different"); null if the pair no longer exists.
     */
    suspend fun settle(pair: io.github.pramodthe.relatememory.memory.DuplicatePair, same: Boolean) =
        memory.use { it.settleDuplicate(Brain2Memory.USER, pair, same) }

    /**
     * Learn from a saved chat turn, as relate-memory's agent does after every turn (`handle_turn` step 6).
     *
     * One model call per message, so it takes a few seconds: call it after the reply is shown. The facts link to the
     * messages that stated them; preferences come only from the user's message.
     *
     * @param turn The turn, from [record].
     * @param health True for a turn about health: it is learned on the phone only, never by the cloud model.
     * @return The ids of the facts learned, e.g. to show them; empty if nothing new (or the model call failed, logged).
     */
    suspend fun learnFrom(turn: SavedTurn, health: Boolean): List<String> {
        val onPhone = health || aboutHealth(turn.messages.first().content)
        val update = withContext(if (onPhone) OnDeviceOnly() else EmptyCoroutineContext) {
            memory.use { m -> memory.learn(m, turn.session, turn.messages) }
        }
        if (update.errors.isNotEmpty()) Log.w(Brain2Memory.TAG, "learning from a chat turn: ${update.errors.joinToString()}")
        Log.i(Brain2Memory.TAG, "learned from a chat turn${if (onPhone) " on the phone" else ""}: ${update.relations.size} fact(s), " +
            "${update.preferenceChanges.size} preference(s), ${update.endedFacts.size} ended")
        // What the rules kept out: facts the ontology doesn't allow, and what had none of the message's words behind it.
        if (update.dropped.isNotEmpty()) Log.i(Brain2Memory.TAG, "not stored, the ontology doesn't allow: ${update.dropped.joinToString()}")
        if (update.unsupported.isNotEmpty()) Log.i(Brain2Memory.TAG, "not stored, no words of the message behind it: ${update.unsupported.joinToString()}")
        return update.relations.mapNotNull { it.id }
    }

    // Removes a turn that found nothing (its question and answer) from the chat: a later turn would read the question as
    // still waiting for an answer, and answer it instead of its own.
    private suspend fun discard(ids: List<String>) {
        if (ids.isEmpty()) return
        runCatching { memory.use { m -> ids.forEach { m.client.shortTerm.deleteMessage(Brain2Memory.USER, it) } } }
            .onFailure { Log.w(Brain2Memory.TAG, "couldn't remove an unanswered turn", it) }
    }

    // After a failed turn: removes its question if nothing answered it (the library saves the question first).
    private suspend fun dropUnanswered(question: String) {
        val last = runCatching { memory.use { m -> m.client.shortTerm.getLast(Brain2Memory.USER, session(), 1) } }.getOrNull()
        last?.lastOrNull()?.takeIf { it.role == "user" && it.content == question }?.let { discard(listOf(it.id)) }
    }

    internal companion object {
        // How many of the closest messages are checked for health sources.
        const val PRIVATE_CHECK = 3

        /**
         * Return whether [question] is among [last] as a user message saved at or after [since].
         *
         * @param last The newest messages of the chat session, e.g. its last two.
         * @param question The turn's question, trimmed.
         * @param since When the turn started, in epoch milliseconds.
         * @return True if this turn's question is already saved; false if it is missing, or only an earlier turn asked it.
         */
        internal fun alreadySaved(last: List<io.github.pramodthe.relatememory.memory.Message>, question: String, since: Long): Boolean =
            last.any { it.role == "user" && it.content.trim() == question && (it.createdAt?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE) >= since }
    }
}
