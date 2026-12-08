package app.nodel.memory

import app.nodel.memory.sources.NotesConnector
import io.github.pramodthe.relatememory.graph.Database

/**
 * Joins each agent's records to the note or document they were read from, in the memory graph:
 * `(record)-[:FROM_SOURCE]->(Source)`, where `Source` is memory's own node for that note (it is also the note's
 * conversation: its parts hang off it with HAS_MESSAGE, and they MENTION people and STATE facts).
 *
 * Before this, a Finance, Personal or Health record kept only the note's number as a property, so no path in the graph
 * led from "Loan: Jonah £60" to the note that says it, or from a document to what each agent read in it. Relate's rules
 * for memory accept the edge without a declaration; each agent's ontology file says it exists.
 */
object SourceLinks {
    /**
     * Joins every record with one of [labels] to its note's source, by the note number in [property].
     *
     * @param labels The record labels, e.g. ["Spending", "Loan"].
     * @param property The property holding the note's number, e.g. "source" (Finance, Personal) or "document" (Health).
     * @return How many records are joined now; a record whose note isn't in memory (not learned yet) isn't.
     */
    fun link(db: Database, labels: List<String>, property: String): Int {
        if (labels.isEmpty()) return 0
        val which = labels.joinToString(" OR ") { "x:$it" }
        return db.runRaw("""
            MATCH (x) WHERE ($which) AND x.$property IS NOT NULL
            MATCH (s:Source {source_id: ${'$'}prefix + toString(x.$property)})
            MERGE (x)-[:FROM_SOURCE]->(s)
            RETURN count(DISTINCT x) AS n
        """.trimIndent(), mapOf("prefix" to NotesConnector.PREFIX)).firstOrNull()?.get("n").let { (it as? Number)?.toInt() ?: 0 }
    }
}
