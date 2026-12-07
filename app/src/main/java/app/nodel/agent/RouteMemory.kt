package app.nodel.agent

import android.util.Log
import app.nodel.agent.device.DeviceRules
import app.nodel.memory.NodelMemory
import io.github.pramodthe.relatememory.memory.StepRecord
import io.github.pramodthe.relatememory.memory.ToolCallRecord
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.OffsetDateTime

/**
 * The router's memory: every message it routed, and the routes the user corrected, kept in memory's graph with
 * relate-memory's reasoning memory, so a message the user had to correct isn't routed wrong again.
 *
 * Each routed message is a trace in the session [SESSION]:
 * `(:User)-[:HAS_TRACE]->(:ReasoningTrace {task: the message, outcome: the route, feedback})`, with one step whose
 * `route` call holds who chose it ("rules", "d1", "precedent", "user") and d1's probability. A correction ("Search my
 * notes" under a general answer, "I was asking" under something kept) marks the first route "down" and records the
 * right one "up". Queryable in Cypher like the rest of memory.
 *
 * A route is reused ([precedent]) only when the user gave it ("up"), the new message is a close rewording (score
 * [MIN_SCORE] or more: (1 + cosine) / 2 of LFM2.5-Embedding's query vectors, as relate-memory stores traces) and it
 * has the same [shape]. Measured on the Mac with the phone's model file: pairs that need the same route scored
 * 0.78–0.99, pairs that look alike but need different routes 0.51–0.97 ("how long do I boil an egg" / "how long did I
 * boil the egg": 0.97), unrelated messages about 0.5. The shape check rejected all 10 look-alike pairs and kept 8 of 10
 * same-route pairs; one pair of the same shape with different routes scored 0.84 ("what was the name of that ramen
 * place" / "what was the first ramen shop in Japan"), hence the floor of 0.88. Limits: it only helps a close rewording
 * of a message the user corrected ("what was that ramen place called"), not a new topic; and a correction is only
 * possible where Ask offers one (towards memory).
 */
class RouteMemory(private val memory: NodelMemory) {
    /** A route: the helper, and for memory whether the message is answered as a question even if it reads as a statement. */
    data class Route(val intent: Intent, val asked: Boolean = false)

    /** A route the user gave for [message], found for a new message, with the similarity [score]. */
    data class Precedent(val message: String, val route: Route, val score: Double)

    /**
     * Records that [message] was routed to [route].
     *
     * @param by Who chose it: "rules", "d1", "nano", "precedent", "user" or "default".
     * @param confidence d1's probability for the route, when d1 chose it.
     * @param corrects The trace of the earlier route this one corrects (the user tapped "Search my notes" or "I was
     *   asking"): marked "down", and this one "up".
     * @return The new trace's id; null if memory couldn't be written.
     */
    suspend fun record(message: String, route: Route, by: String, confidence: Double? = null, corrects: String? = null): String? = try {
        memory.use { m ->
            val call = ToolCallRecord("route", buildJsonObject { put("by", by); confidence?.let { put("p", it) } },
                outcome(route), "success", 0L, emptyList(), true, true, emptyList())
            val id = m.client.reasoning.recordTrace(NodelMemory.USER, SESSION, message, outcome(route), true,
                listOf(StepRecord(1, mutableListOf(call))), OffsetDateTime.now(), null)
            if (corrects != null) {
                m.setFeedback(NodelMemory.USER, corrects, "down")
                m.setFeedback(NodelMemory.USER, id, "up")
            }
            id
        }
    } catch (e: Exception) {
        Log.w(TAG, "couldn't record a route: ${e.message}")
        null
    }

    /**
     * The route the user gave for a message like [message], if any: the closest one they corrected or confirmed, with a
     * score of at least [MIN_SCORE] and the same [shape].
     *
     * @return The precedent; null if none qualifies or memory can't be read.
     */
    suspend fun precedent(message: String): Precedent? = try {
        memory.use { m ->
            m.client.reasoning.similarTraces(NodelMemory.USER, message, CANDIDATES, MIN_SCORE, true)
                .filter { it.sessionId == SESSION && it.feedback == "up" && sameShape(it.task, message) }
                .firstNotNullOfOrNull { t -> route(t.outcome)?.let { Precedent(t.task, it, t.score ?: 0.0) } }
        }
    } catch (e: Exception) {
        Log.w(TAG, "couldn't read the routes: ${e.message}")
        null
    }

    companion object {
        const val TAG = "NodelRouter"
        /** The reasoning-memory session that holds the routes. */
        const val SESSION = "routes"
        /** The lowest similarity at which a corrected route is reused, (1 + cosine) / 2. */
        const val MIN_SCORE = 0.88
        private const val CANDIDATES = 5

        /** [route] as a trace's outcome, e.g. "memory" or "memory-asked". */
        fun outcome(route: Route): String = route.intent.name.lowercase() + if (route.asked) "-asked" else ""

        /** A trace's outcome as a route; null for one this version doesn't know. */
        fun route(outcome: String): Route? {
            val asked = outcome.endsWith("-asked")
            val intent = Intent.entries.firstOrNull { it.name.lowercase() == outcome.removeSuffix("-asked") } ?: return null
            return Route(intent, asked)
        }

        /**
         * What a message is, apart from its words: a question, a command or a statement; whether it is about the user
         * (I, my, me…); and whether it is about the past (did, was, -ed). "how long do I boil an egg" and "how long did
         * I boil the egg" differ in the last.
         */
        fun shape(text: String): Triple<String, Boolean, Boolean> {
            val s = text.lowercase().replace('’', '\'').trim()
            val n = DeviceRules.norm(text)
            val kind = when {
                s.endsWith("?") || QUESTION.containsMatchIn(n) -> "question"
                COMMAND.containsMatchIn(n) -> "command"
                else -> "statement"
            }
            return Triple(kind, FIRST_PERSON.containsMatchIn(n.replace(HELPER_ME, " ")), PAST.containsMatchIn(s))
        }

        /** True when [a] and [b] have the same [shape]. */
        fun sameShape(a: String, b: String) = shape(a) == shape(b)

        private val QUESTION = Regex("^(?:who|whose|what|what's|whats|when|where|where's|why|how|which|is|are|was|were|do|does|did|can|could|will|would|should|have|has)\\b")
        private val COMMAND = Regex("^(?:please )?(?:turn|switch|set|play|open|call|text|send|remind|add|log|translate|take|start|stop|show|find|tell|write|make|book)\\b")
        private val FIRST_PERSON = Regex("\\b(?:i|i'm|i've|i'd|i'll|me|my|mine|myself|we|we're|our|us)\\b")
        private val HELPER_ME = Regex("\\b(?:tell|give|show|help|let|teach|time|wake|find|get|take|send|bring|call|text|email|remind) me\\b")
        private val PAST = Regex("\\b(?:did|was|were|had|didn't|wasn't|weren't)\\b|\\b[a-z]{3,}ed\\b")
    }
}
