package app.brain2.memory

import android.util.Log
import app.brain2.retrieval.AskAgent
import app.brain2.retrieval.AskEngine
import app.brain2.retrieval.ToolUse
import io.github.pramodthe.relatememory.agent.Agent
import kotlinx.coroutines.CancellationException

/**
 * Answers Ask's memory questions on the phone: relate-memory's own agent, without tools, with the phone's model
 * answering from what memory picked (preferences, similar past tasks, this chat's older and recent messages). Its
 * turns are saved; a turn that told memory something is also learned from.
 *
 * @param phone The model for the agent: a [Brain2ChatModel].
 */
class MemoryAgent(
    private val memory: Brain2Memory,
    private val phone: Brain2ChatModel,
    /** The memory session the chat writes to now (see MemoryPrefs.chatSession). */
    private val session: () -> String = { Brain2Memory.CHAT },
) : AskAgent {
    /**
     * Answers [question] from memory, e.g. "Which country do I live in?".
     *
     * @return The answer with its trace id (no tool calls: the agent runs without tools).
     * @throws io.github.pramodthe.relatememory.providers.LLMException If the model couldn't answer; the question is
     *     then removed from the chat again.
     */
    override suspend fun ask(question: String): AskAgent.Reply {
        val q = question.trim()
        val reply = try {
            run(q)
        } catch (e: Exception) {
            if (e !is CancellationException) dropUnanswered(q)
            throw e
        }
        // Found nothing: the turn leaves memory's chat, so "I don't have that" never comes back as context.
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
     * Something the user told Nodel in the chat ("My sister Anna lives in Melbourne"): Nodel replies, the turn is saved in
     * the chat session, and memory learns from that chat message, so each fact links to the message that stated it.
     *
     * @return The reply, with the ids of the facts learned ([AskAgent.Reply.learned]; empty if nothing new).
     * @throws io.github.pramodthe.relatememory.providers.LLMException If the model couldn't reply.
     */
    suspend fun tell(text: String): AskAgent.Reply = run(text.trim(), learn = true)

    /**
     * Answer one chat message as Nodel's one agent, the way relate-memory's agent handles a turn.
     *
     * Every message comes here, a question or not: the agent reads memory, answers, and saves the turn (question and
     * reply) in this chat's session. It doesn't learn from the turn: the chat does that after the reply is shown (see
     * [record] and [learnFrom]), so the reply isn't held up.
     *
     * @param text What the user wrote, e.g. "hi I like apple" or "What book am I reading?".
     * @return The reply with its trace id.
     * @throws io.github.pramodthe.relatememory.providers.LLMException If the model couldn't answer.
     */
    suspend fun chat(text: String): AskAgent.Reply = run(text.trim())

    private suspend fun run(question: String, learn: Boolean = false): AskAgent.Reply = memory.use { m ->
        val started = System.nanoTime()
        // [learn]: the user told Nodel something, so the agent writes long-term memory from this turn; a question doesn't.
        // Nodel's ontology, as for every other way memory learns: without it the agent's writer uses the library's own,
        // which drops the user's work and goals ("I'm an engineer").
        val turn = Agent(m.client, phone, userId = Brain2Memory.USER, useTools = false, writeMemory = learn, ontology = memory.ontology)
            .handleTurn(session(), question)
        val seconds = (System.nanoTime() - started) / 1e9
        val saved = m.client.shortTerm.getLast(Brain2Memory.USER, session(), 2)
            .filter { (it.role == "user" && it.content == question) || (it.role == "assistant" && it.content == turn.reply) }
        Log.i(Brain2Memory.TAG, "agent (%.1f s)".format(seconds))
        AskAgent.Reply(turn.reply.trim(), turn.traceId, turn.toolCalls.map { ToolUse(it.step, it.name, it.arguments, it.result, it.found) },
            seconds = seconds, savedIds = saved.map { it.id }, learned = turn.memoryUpdate?.relations?.mapNotNull { it.id }.orEmpty())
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
     * @return The ids of the facts learned, e.g. to show them; empty if nothing new (or the model call failed, logged).
     */
    suspend fun learnFrom(turn: SavedTurn): List<String> {
        val update = memory.use { m -> memory.learn(m, turn.session, turn.messages) }
        if (update.errors.isNotEmpty()) Log.w(Brain2Memory.TAG, "learning from a chat turn: ${update.errors.joinToString()}")
        Log.i(Brain2Memory.TAG, "learned from a chat turn: ${update.relations.size} fact(s), " +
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
