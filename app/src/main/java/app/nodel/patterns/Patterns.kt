package app.nodel.patterns

import app.nodel.AppGraph
import app.nodel.memory.NodelMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Gathers what [PatternRules] reads: the user's own dated notes, the people, organisations and places memory knows
 * (every name, and the organisations a person belongs to), and the user's medicines by every name they write. Reads
 * the notes and memory each time.
 */
class Patterns(private val g: AppGraph) {
    /**
     * Returns the patterns in the notes now, strongest first. Empty if there are none. Worked out off the screen's thread
     * and kept for the day until the notes change (Home asks each time it's shown).
     */
    suspend fun find(): List<PatternRules.Pattern> = withContext(Dispatchers.Default) {
        val notes = g.db.notes().written().mapNotNull { n -> runCatching { LocalDate.parse(n.noteDate) }.getOrNull()?.let { PatternRules.Note(it, n.text) } }
        if (notes.isEmpty()) return@withContext emptyList()
        val stamp = "${LocalDate.now()}:${notes.size}:${notes.sumOf { it.text.length }}"
        cache?.takeIf { it.first == stamp }?.let { return@withContext it.second }
        val t0 = System.nanoTime()
        compute(notes).also { cache = stamp to it; android.util.Log.i("NodelPatterns", "${it.size} patterns in ${(System.nanoTime() - t0) / 1_000_000} ms") }
    }

    private suspend fun compute(notes: List<PatternRules.Note>): List<PatternRules.Pattern> {
        val (things, objects) = g.memory.use { m ->
            val db = m.client.db
            val things = db.runRaw("""
                MATCH (e:Entity {user_id: ${'$'}u}) WHERE e.type IN ['PERSON', 'ORGANIZATION', 'LOCATION'] AND toLower(e.name) <> 'user'
                  AND NOT (e)-[:MERGED_INTO]->()
                OPTIONAL MATCH (x:Entity)-[:MERGED_INTO]->(e)
                OPTIONAL MATCH (e)-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity)
                  WHERE f.type IN ['EMPLOYED_BY', 'MEMBER_OF'] AND f.valid_until IS NULL
                RETURN e.name AS name, e.type AS type, coalesce(e.aliases, []) AS aliases, collect(DISTINCT x.name) AS merged,
                       collect(DISTINCT o.name) AS orgs
            """.trimIndent(), mapOf("u" to NodelMemory.USER)).mapNotNull { r ->
                val name = (r["name"] as? String)?.takeIf { it.length >= 3 } ?: return@mapNotNull null
                fun list(k: String) = (r[k] as? List<*>).orEmpty().filterIsInstance<String>()
                PatternRules.Thing(name, (listOf(name) + list("aliases") + list("merged")).map { it.trim() }.filter { it.length >= 3 }
                    .distinctBy { it.lowercase() }, r["type"].toString(), list("orgs"))
            }
            val objects = db.runRaw("MATCH (e:Entity {user_id: \$u, type: 'OBJECT'}) RETURN e.name AS name", mapOf("u" to NodelMemory.USER))
                .mapNotNull { it["name"] as? String }
            things to objects
        }
        val t1 = System.nanoTime()
        val health = runCatching { g.medicines.current().map { it.med.name } }.getOrDefault(emptyList())
        val texts = notes.map { it.text } + g.db.notes().documents().map { it.text }
        val medicines = PatternRules.medicines(health, objects, texts)
        val t2 = System.nanoTime()
        val events = PatternRules.events(notes, medicines)
        return PatternRules.find(notes, things, events).also {
            android.util.Log.i("NodelPatterns", "events ${events.map { e -> "${e.id} ${e.notes.size}" }} (medicines ${(t2 - t1) / 1_000_000} ms, " +
                "rules ${(System.nanoTime() - t2) / 1_000_000} ms)")
        }
    }

    private companion object {
        // The last result, by day and notes; one Nodel process works for one user.
        @Volatile var cache: Pair<String, List<PatternRules.Pattern>>? = null
    }
}
