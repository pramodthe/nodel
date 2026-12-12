package app.nodel.memory

import android.content.Context
import android.util.Log
import app.nodel.agent.RouteMemory
import app.nodel.chat.AnswerVerdicts
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * The user's verdicts on Nodel's answers, kept in memory's graph with relate-memory's reasoning memory, so Nodel doesn't
 * give an answer the user said was wrong again, and says when an answer is one they confirmed.
 *
 * A verdict (thumbs up or down under an answer, or "That's wrong" right after it) writes one trace in the session
 * [SESSION]: `(:User)-[:HAS_TRACE]->(:ReasoningTrace {task: the question, outcome: the answer, feedback: "up" | "down"})`.
 * Queryable in Cypher like the rest of memory. Only verdicts are written, never every answer: that would be an embedding
 * and a graph write for each message, on the phone. Which step answered and which note pieces it used are kept in a
 * small preferences file by trace id ([meta]), not as the trace's steps: relate-memory writes a step's call as a `Tool`
 * node, which Actions' ontology reserves for the phone's tools (each with a tier), so a trace with steps is refused.
 *
 * A verdict is used ([precedent]) for a question that is a close rewording of the one judged: the same similarity floor
 * and the same shape of message as corrected routes ([RouteMemory.MIN_SCORE], [RouteMemory.sameShape]). Limits: a new
 * question on the same topic isn't matched; and a verdict is about an answer, not a fact, so it doesn't change memory's
 * facts (a wrong fact is corrected from Home's "Still true?" card or by editing the note).
 */
class AnswerMemory(private val memory: NodelMemory, private val context: Context) {
    /**
     * Records the user's verdict on an answer.
     *
     * @param question What the user asked, e.g. "When am I seeing Priya?".
     * @param answer What Nodel answered, as one text.
     * @param by The step that answered, e.g. "notes" or "plans".
     * @param chunks The note pieces the answer was written from; empty for a graph agent's answer.
     * @param verdict "up" or "down".
     * @return The trace's id, to change the verdict later; null if memory couldn't be written.
     */
    suspend fun record(question: String, answer: String, by: String, chunks: Set<Long>, verdict: String): String? = try {
        memory.use { m ->
            // No steps: relate-memory writes a step's call as a (:Tool) node, and Actions' ontology requires every Tool to
            // have a tier (they are the phone's tools), so a trace with a step is refused.
            val id = m.client.reasoning.recordTrace(NodelMemory.USER, SESSION, question, answer.take(2_000), true,
                emptyList(), OffsetDateTime.now(), null)
            m.setFeedback(NodelMemory.USER, id, verdict)
            prefs().edit().putString(META + id, by + "|" + chunks.joinToString(",")).putInt(COUNT, prefs().getInt(COUNT, 0) + 1).apply()
            Log.i(TAG, "verdict $verdict on \"$question\" (answered by $by)")
            id
        }
    } catch (e: Exception) {
        Log.w(TAG, "couldn't record a verdict: ${e.message}")
        null
    }

    /**
     * Changes or clears a verdict recorded by [record].
     *
     * @param traceId From [record].
     * @param verdict "up", "down", or null to clear it (a cleared verdict is no longer used).
     */
    suspend fun change(traceId: String, verdict: String?) {
        try {
            memory.use { m -> m.setFeedback(NodelMemory.USER, traceId, verdict) }
        } catch (e: Exception) {
            Log.w(TAG, "couldn't change a verdict: ${e.message}")
        }
    }

    /**
     * The user's verdict on an answer to a question like [question], if any: the closest one, with a score of at least
     * [RouteMemory.MIN_SCORE] and the same shape of message.
     *
     * Costs nothing until the user has given a verdict; then an embedding and a vector search. It doesn't wait itself:
     * Ask starts it as the question arrives and waits for it at most [LOOKUP_MS] more once it has answered.
     *
     * @return The earlier verdict; null if none qualifies, there are none, or memory can't be read.
     */
    suspend fun precedent(question: String): AnswerVerdicts.Past? = try {
        if (prefs().getInt(COUNT, 0) == 0) null else memory.use { m ->
            // successOnly = false: with true the library leaves out every trace marked "down", the verdicts this needs.
            val found = m.client.reasoning.similarTraces(NodelMemory.USER, question, CANDIDATES, RouteMemory.MIN_SCORE, false)
            Log.i(TAG, "verdicts like \"$question\": " + found.joinToString { "${it.sessionId}/${it.feedback}/%.2f".format(it.score ?: 0.0) }.ifEmpty { "none" })
            found.filter { it.sessionId == SESSION && (it.feedback == "up" || it.feedback == "down") && RouteMemory.sameShape(it.task, question) }
                .firstOrNull()?.let { t ->
                    val (by, chunks) = meta(t.id)
                    AnswerVerdicts.Past(t.task, t.outcome, t.feedback!!, by, chunks,
                        (t.askedAt ?: t.completedAt)?.atZoneSameInstant(ZoneId.systemDefault())?.toLocalDate())
                }
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "couldn't read the verdicts: ${e.message}")
        null
    }

    /**
     * Removes every verdict: their traces in memory's graph and the preferences file. For tests on a phone that is used
     * every day (debug `--ez answers_clear true`), so a test's verdict doesn't stay.
     *
     * @return How many verdict traces were removed; null if memory couldn't be written.
     */
    suspend fun clearAll(): Int? = try {
        memory.use { m ->
            val n = m.client.db.run("MATCH (:User {id: ${'$'}u})-[:HAS_TRACE]->(t:ReasoningTrace {session_id: ${'$'}s}) RETURN count(t) AS n",
                "u" to NodelMemory.USER, "s" to SESSION).firstOrNull()?.get("n")?.toString()?.toIntOrNull() ?: 0
            m.client.db.runRaw("MATCH (:User {id: ${'$'}u})-[:HAS_TRACE]->(t:ReasoningTrace {session_id: ${'$'}s}) DETACH DELETE t",
                mapOf("u" to NodelMemory.USER, "s" to SESSION))
            forget()
            n
        }
    } catch (e: Exception) {
        Log.w(TAG, "couldn't clear the verdicts: ${e.message}")
        null
    }

    /**
     * One verdict, as You → Answers you marked lists it.
     *
     * @property id The trace's id, for [forget].
     * @property question What the user asked.
     * @property answer What Nodel answered.
     * @property verdict "up" or "down".
     * @property on The day it was given; null if memory didn't keep it.
     */
    data class Verdict(val id: String, val question: String, val answer: String, val verdict: String, val on: java.time.LocalDate?)

    /**
     * The user's verdicts, newest first.
     *
     * @param limit The most to return, e.g. 100.
     * @return The verdicts; empty when there are none or memory can't be read.
     */
    suspend fun all(limit: Int = 100): List<Verdict> = try {
        if (prefs().getInt(COUNT, 0) == 0) emptyList() else memory.use { m ->
            m.client.db.run("MATCH (:User {id: ${'$'}u})-[:HAS_TRACE]->(t:ReasoningTrace {session_id: ${'$'}s}) WHERE t.feedback IN ['up', 'down'] " +
                "RETURN t.id AS id, t.task AS task, t.outcome AS outcome, t.feedback AS fb, coalesce(t.feedback_at, t.completed_at) AS at " +
                "ORDER BY at DESC LIMIT ${'$'}n", "u" to NodelMemory.USER, "s" to SESSION, "n" to limit.toLong())
                .mapNotNull { r ->
                    Verdict(r["id"]?.toString() ?: return@mapNotNull null, r["task"]?.toString().orEmpty(), r["outcome"]?.toString().orEmpty(),
                        r["fb"]?.toString() ?: return@mapNotNull null,
                        r["at"]?.toString()?.take(10)?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() })
                }
        }
    } catch (e: Exception) {
        Log.w(TAG, "couldn't list the verdicts: ${e.message}")
        emptyList()
    }

    /**
     * Forgets one verdict: its trace leaves memory's graph, so the answer is treated as never judged.
     *
     * @param traceId From [all] or [record].
     * @return True if it was removed.
     */
    suspend fun forget(traceId: String): Boolean = try {
        memory.use { m ->
            m.client.db.runRaw("MATCH (:User {id: ${'$'}u})-[:HAS_TRACE]->(t:ReasoningTrace {id: ${'$'}id, session_id: ${'$'}s}) DETACH DELETE t",
                mapOf("u" to NodelMemory.USER, "id" to traceId, "s" to SESSION))
        }
        prefs().edit().remove(META + traceId).apply()
        Log.i(TAG, "verdict forgotten")
        true
    } catch (e: Exception) {
        Log.w(TAG, "couldn't forget a verdict: ${e.message}")
        false
    }

    /** Forgets the verdicts' step names and note pieces (Delete everything; the traces go with memory). */
    fun forget() { prefs().edit().clear().apply() }

    // Which step answered and the note pieces it used, from the preferences file; "notes" and none if not kept.
    private fun meta(traceId: String): Pair<String, Set<Long>> {
        val v = prefs().getString(META + traceId, null) ?: return "notes" to emptySet()
        return v.substringBefore('|') to v.substringAfter('|', "").split(',').mapNotNull { it.toLongOrNull() }.toSet()
    }

    private fun prefs() = context.getSharedPreferences("answers", Context.MODE_PRIVATE)

    companion object {
        const val TAG = "NodelAnswers"
        /** The reasoning-memory session that holds the verdicts. */
        const val SESSION = "answers"
        /** The longest Ask waits for an earlier verdict once it has answered, in milliseconds. */
        const val LOOKUP_MS = 500L
        private const val CANDIDATES = 10
        private const val COUNT = "verdicts"
        private const val META = "trace:"
    }
}
