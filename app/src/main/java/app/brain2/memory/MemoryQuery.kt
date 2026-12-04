package app.brain2.memory

import ai.relatedb.Node
import ai.relatedb.Path
import ai.relatedb.Relationship

/**
 * Runs a Cypher query against the memory file and returns the graph it found, for the memory browser.
 *
 * A query that would change memory (CREATE, MERGE, SET, DELETE, REMOVE, DROP, …) is refused unless the caller says the
 * user confirmed it. Memory's own writes keep facts, their evidence and their history in step; a hand-written change
 * does not, and it can't be undone.
 */
object MemoryQuery {
    /** A node as stored: its element id, labels, and properties as text (an embedding as its size and first values, long values cut). */
    data class GraphNode(val id: String, val labels: List<String>, val props: List<Pair<String, String>>)

    /** A relationship as stored: its element id, the element ids of its two ends, its type and its properties. */
    data class GraphRelationship(val id: String, val from: String, val to: String, val type: String, val props: List<Pair<String, String>>)

    /**
     * What a query returned.
     *
     * @property nodes Every node in the result, each once.
     * @property relationships Every relationship in the result, each once.
     * @property rows How many rows came back.
     * @property values For a query that returns values instead of a graph (e.g. `RETURN count(n) AS n`): the first
     *     rows as "column: value" lines. Empty when the result is a graph.
     */
    data class Result(val nodes: List<GraphNode>, val relationships: List<GraphRelationship>, val rows: Int, val values: List<String>)

    /** The query was not run because it would change memory and was not confirmed; [clause] is what would, e.g. "DELETE". */
    class ReadOnlyException(val clause: String) : IllegalArgumentException("$clause would change memory. Confirm it first.")

    // Clauses that change the graph. SET, REMOVE and CALL count only in their clause form ("SET n.x =", "REMOVE n:Label",
    // "CALL db.something"), so a variable or label such as "call" or "ToolCall" is not one.
    private val WRITES = Regex("(?i)\\b(CREATE|MERGE|DELETE|DETACH|DROP|FOREACH|LOAD\\s+CSV)\\b" +
        "|\\b(SET)\\s+[A-Za-z_]\\w*\\s*(?:[.:]|\\+?=)|\\b(REMOVE)\\s+[A-Za-z_]\\w*\\s*[.:]|\\b(CALL)\\s+[A-Za-z_]\\w*\\.")
    // Embeddings: shown as their size and first values, not hundreds of numbers.
    private val VECTORS = setOf("embedding", "task_embedding")
    // Lower-case copies of names, for matching only.
    private val HIDDEN = setOf("alias_keys")
    private const val MAX_VALUE = 400
    private const val MAX_VALUE_ROWS = 30

    /** The first clause in [cypher] that would change memory ("DELETE"), or null if it only reads. Text in quotes is ignored. */
    fun writeClause(cypher: String): String? {
        val bare = cypher.replace(Regex("'(?:[^'\\\\]|\\\\.)*'|\"(?:[^\"\\\\]|\\\\.)*\""), "''").replace(Regex("//[^\\n]*"), "")
        val m = WRITES.find(bare) ?: return null
        return m.groupValues.drop(1).first { it.isNotEmpty() }.uppercase().replace(Regex("\\s+"), " ")
    }

    /**
     * Runs a Cypher query on the memory graph.
     *
     * @param cypher The query, e.g. "MATCH (e:Entity)-[r:SUBJECT_OF]->(f:Fact) RETURN e, r, f LIMIT 50".
     * @param params Values for `$name` placeholders, e.g. mapOf("id" to "4:abc:12").
     * @param allowWrites True only after the user confirmed a query that changes memory; each statement commits at once.
     * @return The nodes and relationships found (also those inside returned paths and lists), or the first rows as
     *     text for a query that returns values. All empty if nothing matches.
     * @throws ReadOnlyException If the query would change memory and [allowWrites] is false.
     * @throws ai.relatedb.RelateException If the query is not valid Cypher or fails.
     */
    suspend fun run(memory: Brain2Memory, cypher: String, params: Map<String, Any?> = emptyMap(), allowWrites: Boolean = false): Result {
        if (!allowWrites) writeClause(cypher)?.let { throw ReadOnlyException(it) }
        val rows = memory.use { it.client.db.runRaw(cypher.trim().trimEnd(';'), params) }
        val nodes = LinkedHashMap<String, GraphNode>()
        val rels = LinkedHashMap<String, GraphRelationship>()
        fun walk(value: Any?) {
            when (value) {
                is Node -> nodes.getOrPut(value.elementId()) { GraphNode(value.elementId(), value.labels(), props(value.properties())) }
                is Relationship -> rels.getOrPut(value.elementId()) {
                    GraphRelationship(value.elementId(), value.startElementId(), value.endElementId(), value.type(), props(value.properties()))
                }
                is Path -> value.elements().forEach(::walk)
                is List<*> -> value.forEach(::walk)
                is Map<*, *> -> value.values.forEach(::walk)
            }
        }
        rows.forEach { row -> row.values.forEach(::walk) }
        val values = if (nodes.isNotEmpty() || rels.isNotEmpty()) emptyList()
            else rows.take(MAX_VALUE_ROWS).map { row -> row.entries.joinToString("   ") { (k, v) -> "$k: ${text(v)}" } }
        return Result(nodes.values.toList(), rels.values.toList(), rows.size, values)
    }

    private fun props(map: Map<String, Any?>): List<Pair<String, String>> =
        map.filter { (k, v) -> k !in HIDDEN && v != null }.map { (k, v) -> k to if (k in VECTORS) vector(v) else text(v) }.sortedBy { it.first }

    /**
     * Return an embedding as its size and first three values.
     *
     * @param value The stored vector: a list of numbers, or a float or double array.
     * @return e.g. "256 numbers: 0.012, -0.046, 0.079, …"; the plain text of [value] if it isn't a vector.
     */
    internal fun vector(value: Any?): String {
        val xs = when (value) {
            is List<*> -> value.map { (it as? Number)?.toDouble() ?: return text(value) }
            is FloatArray -> value.map { it.toDouble() }
            is DoubleArray -> value.toList()
            else -> return text(value)
        }
        val first = xs.take(3).joinToString(", ") { String.format(java.util.Locale.ROOT, "%.3f", it) }
        return "${xs.size} numbers" + if (xs.isEmpty()) "" else ": $first" + if (xs.size > 3) ", …" else ""
    }

    private fun text(value: Any?): String = value.toString().let { if (it.length > MAX_VALUE) it.take(MAX_VALUE - 1) + "…" else it }
}
