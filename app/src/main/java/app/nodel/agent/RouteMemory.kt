package app.nodel.agent

import android.util.Log
import app.nodel.agent.device.DeviceRules
import app.nodel.memory.NodelMemory
import kotlinx.coroutines.async
import java.time.OffsetDateTime

/**
 * The router's memory of corrections, kept in memory's graph with relate-memory's reasoning memory, so a message the
 * user had to correct isn't routed wrong again.
 *
 * A correction ("Search my notes" under a general answer, "I was asking" under something kept) writes two traces in the
 * session [SESSION]: `(:User)-[:HAS_TRACE]->(:ReasoningTrace {task: the message, outcome: the route, feedback})`, the
 * route the router took marked "down" and the one the user gave marked "up" (who chose it and d1's probability are
 * logged, not kept: a step would be a `Tool` node, which Actions' ontology reserves for the phone's tools, and the trace
 * was refused). Queryable in Cypher like the rest of memory. Only corrections are
 * written: a write per message would mean an embedding and a graph write for every message, on the phone.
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
class RouteMemory(private val memory: NodelMemory, private val context: android.content.Context) {
    /** A route: the helper, and for memory whether the message is answered as a question even if it reads as a statement. */
    data class Route(val intent: Intent, val asked: Boolean = false)

    /** A route the user gave for [message], found for a new message, with the similarity [score]. */
    data class Precedent(val message: String, val route: Route, val score: Double)

    /**
     * Records that the user corrected the route of [message]: [wrong] marked "down", [right] marked "up".
     *
     * @param wrongBy Who chose [wrong]: "rules", "d1", "lfm3" or "default".
     * @param wrongConfidence d1's probability for [wrong], when d1 chose it.
     * @return The trace of [right]; null if memory couldn't be written.
     */
    suspend fun corrected(message: String, wrong: Route, wrongBy: String, wrongConfidence: Double?, right: Route): String? = try {
        memory.use { m ->
            suspend fun trace(route: Route, by: String, p: Double?, verdict: String): String {
                // No step: relate-memory writes a step's call as a (:Tool) node, and since Actions' ontology every Tool
                // must have a tier (they are the phone's tools), so the trace with a `route` call was refused and no
                // correction was kept. Who chose the route is logged instead.
                Log.i(TAG, "route correction: \"$message\" ${outcome(route)} $verdict (chosen by $by${p?.let { ", %.2f".format(it) }.orEmpty()})")
                val id = m.client.reasoning.recordTrace(NodelMemory.USER, SESSION, message, outcome(route), true,
                    emptyList(), OffsetDateTime.now(), null)
                m.setFeedback(NodelMemory.USER, id, verdict)
                return id
            }
            trace(wrong, wrongBy, wrongConfidence, "down")
            trace(right, "user", null, "up").also { prefs().edit().putInt(CORRECTIONS, prefs().getInt(CORRECTIONS, 0) + 1).apply() }
        }
    } catch (e: Exception) {
        Log.w(TAG, "couldn't record a correction: ${e.message}")
        null
    }

    /**
     * The route the user gave for a message like [message], if any: the closest one they corrected or confirmed, with a
     * score of at least [MIN_SCORE] and the same [shape].
     *
     * Costs nothing until the user has corrected a route; then an embedding and a vector search, given at most
     * [LOOKUP_MS] (on a cold start memory may still be opening: the router goes on without it).
     *
     * @return The precedent; null if none qualifies, there are no corrections, or memory can't be read in time.
     */
    suspend fun precedent(message: String): Precedent? = try {
        if (prefs().getInt(CORRECTIONS, 0) == 0) null else {
            // Memory's calls block their thread, so the lookup runs on its own and the router waits for it at most
            // LOOKUP_MS; a slow one (memory still opening) finishes in the background and is dropped.
            val lookup = lookups.async {
                memory.use { m ->
                    m.client.reasoning.similarTraces(NodelMemory.USER, message, CANDIDATES, MIN_SCORE, true)
                        .filter { it.sessionId == SESSION && it.feedback == "up" && sameShape(it.task, message) }
                        .firstNotNullOfOrNull { t -> route(t.outcome)?.let { Precedent(t.task, it, t.score ?: 0.0) } }
                }
            }
            kotlinx.coroutines.withTimeoutOrNull(LOOKUP_MS) { lookup.await() }
                ?: null.also { if (lookup.isActive) Log.i(TAG, "no precedent in time; routing without it") }
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "couldn't read the routes: ${e.message}")
        null
    }

    private fun prefs() = context.getSharedPreferences("routes", android.content.Context.MODE_PRIVATE)
    private val lookups = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    companion object {
        const val TAG = "NodelRouter"
        /** The reasoning-memory session that holds the routes. */
        const val SESSION = "routes"
        /** The lowest similarity at which a corrected route is reused, (1 + cosine) / 2. */
        const val MIN_SCORE = 0.88
        /** The longest the router waits for a precedent, in milliseconds. */
        const val LOOKUP_MS = 500L
        private const val CANDIDATES = 5
        private const val CORRECTIONS = "route_corrections"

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
