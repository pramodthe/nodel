package app.brain2.memory

import android.util.Log
import app.brain2.AppGraph
import io.github.pramodthe.relatememory.Memory
import io.github.pramodthe.relatememory.memory.Entity
import io.github.pramodthe.relatememory.memory.Relation

/**
 * Debug builds only: checks relate-memory's duplicate merging in a scratch memory file, so the user's memory is never
 * touched. Builds the library's own three cases with its write calls (so extraction can't join the names first), runs
 * the merge step, then answers the flagged pair the way the app will. Tag "Brain2Merge". Started with
 * `adb shell am start -n app.brain2/.MainActivity --ez merge_check true`.
 *
 * - A: "Granvia" and "Hotel Granvia" share two neighbours (Anna, Kyoto Station): merged.
 * - B: "Tom" and "Tom Baker" share one (Acme): flagged "maybe the same", both kept until the user answers.
 * - C: "brother" and Ben are both the user's sibling, and Ben is the only named one: merged, "brother" an alias.
 */
object MergeCheck {
    private const val TAG = "Brain2Merge"
    private const val USER = "merge-user"
    private const val SESSION = "merge-s"

    /** Builds the scratch memory, runs the merge step, and logs every step. */
    suspend fun run(graph: AppGraph) {
        val dir = graph.context.cacheDir
        dir.listFiles { f -> f.name.startsWith("merge-check") }?.forEach { it.deleteRecursively() }
        val m = Memory.open(java.io.File(dir, "merge-check.rl").path, llm = graph.memoryModel, embedder = GemmaMemoryEmbedder(graph.embedder))
        try {
            val st = m.client.shortTerm
            val e = m.client.longTerm.entities
            suspend fun say(text: String, entities: List<Entity>, relations: List<Relation>) {
                val msg = st.addMessage(USER, SESSION, "user", text)
                e.addMentions(msg.id, entities + Entity("user", "PERSON"))
                e.addRelations(msg.id, relations, symmetric = setOf("SIBLING_OF"))
                log("said: $text")
            }
            val anna = Entity("Anna", "PERSON"); val station = Entity("Kyoto Station", "LOCATION"); val acme = Entity("Acme", "ORGANIZATION")
            say("My sister Anna recommended the Granvia, right by Kyoto Station.", listOf(anna, Entity("Granvia", "LOCATION"), station),
                listOf(Relation("Anna", "RECOMMENDED", "Granvia"), Relation("Granvia", "LOCATED_IN", "Kyoto Station")))
            say("We booked the Hotel Granvia next to Kyoto Station, as Anna suggested.", listOf(anna, Entity("Hotel Granvia", "LOCATION"), station),
                listOf(Relation("Anna", "RECOMMENDED", "Hotel Granvia"), Relation("Hotel Granvia", "LOCATED_IN", "Kyoto Station")))
            say("Tom Baker works at Acme.", listOf(Entity("Tom Baker", "PERSON"), acme), listOf(Relation("Tom Baker", "WORKS_AT", "Acme")))
            say("Tom from Acme called about the invoice.", listOf(Entity("Tom", "PERSON"), acme), listOf(Relation("Tom", "WORKS_AT", "Acme")))
            say("My brother is coming for dinner.", listOf(Entity("brother", "PERSON")), listOf(Relation("brother", "SIBLING_OF", "user")))
            say("Ben is my brother, he lives in Leeds.", listOf(Entity("Ben", "PERSON"), Entity("Leeds", "LOCATION")),
                listOf(Relation("Ben", "SIBLING_OF", "user"), Relation("Ben", "RESIDES_AT", "Leeds")))
            entities(m, "before the merge step")

            val matches = m.client.longTerm.resolver.resolveDuplicates(USER, symmetric = listOf("SIBLING_OF"))
            matches.forEach { log("merge step: ${it.action} ${it.other} → ${it.kept} (shared: ${it.shared.joinToString()})") }
            if (matches.isEmpty()) log("merge step: nothing")
            entities(m, "after the merge step")

            val pending = m.duplicates(USER)
            pending.forEach { p -> log("maybe the same: ${p.aName} / ${p.bName} (${p.type}; shared: ${p.shared.joinToString()}); ${p.aFacts} | ${p.bFacts}") }
            if (pending.isEmpty()) log("maybe the same: none")
            pending.firstOrNull()?.let { p ->
                val r = m.settleDuplicate(USER, p, same = true)
                log("answered 'same' for ${p.aName} / ${p.bName}: ${r?.action} → kept ${r?.kept}")
            }
            entities(m, "after the answer")
            // A lookup by a merged-away name still finds the kept entity.
            for (name in listOf("Granvia", "Tom", "brother")) {
                log("facts found by \"$name\": " + e.relationsOf(USER, name).joinToString { "${it.source} ${it.type} ${it.target}" }.ifEmpty { "none" })
            }
        } catch (x: Exception) {
            Log.w(TAG, "check failed", x)
        } finally {
            runCatching { m.close() }
        }
        log("done")
    }

    private fun entities(m: Memory, title: String) {
        val rows = m.client.db.run("MATCH (e:Entity {user_id: \$u}) OPTIONAL MATCH (e)-[:MERGED_INTO]->(k:Entity) " +
            "OPTIONAL MATCH (e)-[s:SAME_AS]->(o:Entity) RETURN e.name AS name, e.aliases AS aliases, k.name AS mergedInto, " +
            "o.name AS maybe, s.status AS status ORDER BY name", "u" to USER)
        log("-- entities $title: " + rows.joinToString(" | ") { r ->
            "${r["name"]}" + (r["aliases"] as? List<*>)?.takeIf { it.isNotEmpty() }?.let { " (aka ${it.joinToString()})" }.orEmpty() +
                (r["mergedInto"]?.let { " → merged into $it" } ?: "") + (r["maybe"]?.let { " ~ maybe $it [${r["status"]}]" } ?: "")
        })
    }

    private fun log(s: String) = Log.i(TAG, s)
}
