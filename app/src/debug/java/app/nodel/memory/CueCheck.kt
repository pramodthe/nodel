package app.nodel.memory

import android.util.Log
import app.nodel.AppGraph

/**
 * Memory's facts, current and ended (the graph viewer draws ended ones as history), checked with the rule new messages
 * now get ([FactCues]): a fact of a checked type that none of
 * its messages supports (no cue near its other end) is listed, and removed with apply. Learned before the rule, Maya's
 * memory had the user working for every letterhead and owning her lab results.
 */
object CueCheck {
    private const val TAG = "NodelCues"

    /**
     * Lists, or with [apply] removes, the current facts their own messages don't support.
     *
     * @return How many facts failed the check.
     */
    suspend fun run(graph: AppGraph, apply: Boolean): Int = graph.memory.use { m ->
        val db = m.client.db
        val rows = db.runRaw("""
            MATCH (s:Entity {user_id: ${'$'}u})-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity)
            WHERE f.type IN ${'$'}types
            MATCH (msg:Message)-[:STATES]->(f)
            RETURN f.id AS id, s.name AS s, f.type AS t, o.name AS o, collect(msg.content) AS texts
        """.trimIndent(), mapOf("u" to NodelMemory.USER, "types" to FactCues.CUES.keys.toList()))
        val failing = rows.filter { r ->
            @Suppress("UNCHECKED_CAST") val texts = (r["texts"] as? List<Any?>).orEmpty().mapNotNull { it as? String }
            texts.none { FactCues.supports(it, r["s"] as String, r["t"] as String, r["o"] as String) }
        }
        Log.i(TAG, "[cues] ${rows.size} facts of the checked types, ${failing.size} not supported by their messages")
        for (r in failing) Log.i(TAG, "[cues] ${if (apply) "removed" else "would remove"}: ${r["s"]} ${r["t"]} ${r["o"]}")
        if (apply && failing.isNotEmpty())
            db.runRaw("UNWIND ${'$'}ids AS id MATCH (f:Fact {id: id, user_id: ${'$'}u}) DETACH DELETE f", mapOf("ids" to failing.map { it["id"] }, "u" to NodelMemory.USER))
        Log.i(TAG, "[cues] done")
        failing.size
    }
}
