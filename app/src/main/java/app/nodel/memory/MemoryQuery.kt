package app.nodel.memory

import ai.relatedb.Node
import ai.relatedb.Path
import ai.relatedb.Relationship
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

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
    private const val ID = "_element_id"
    private const val LABELS = "_labels"

    /**
     * [cypher] with the nodes it returns as maps of their properties without the search vectors, plus their element id
     * and labels, which [run] reads as nodes. Only the last RETURN changes, and in it only a node variable returned alone
     * (`m`, `m AS x`) or collected (`collect(k) AS chunks`): a node variable is one written in a node pattern, `(m:Message)`,
     * and never in a relationship's brackets. Relationships, paths and values are left as they are.
     *
     * @param cypher A read query, e.g. "MATCH (m:Message)-[r:NEXT_MESSAGE]->(n) RETURN m, r, n LIMIT 50".
     * @return The query to run instead; null when nothing in it would change (no RETURN, or no node returned alone).
     */
    internal fun lean(cypher: String): String? {
        // Strings blanked to the same length, so a word inside one isn't read as Cypher and positions still match.
        val bare = cypher.replace(Regex("'(?:[^'\\\\]|\\\\.)*'|\"(?:[^\"\\\\]|\\\\.)*\"")) { m -> "'" + "_".repeat(m.value.length - 2) + "'" }
        val nodes = Regex("\\(\\s*([A-Za-z_]\\w*)").findAll(bare).map { it.groupValues[1] }.toSet()
        val rels = Regex("\\[\\s*([A-Za-z_]\\w*)").findAll(bare).map { it.groupValues[1] }.toSet()
        val wanted = nodes - rels
        // The last top-level RETURN, and where its items end (ORDER BY, SKIP, LIMIT or the end).
        val at = Regex("(?i)\\bRETURN\\b").findAll(bare).lastOrNull { depth(bare, it.range.first) == 0 }?.range ?: return null
        val tail = Regex("(?i)\\b(?:ORDER\\s+BY|SKIP|LIMIT|UNION)\\b").findAll(bare, at.last + 1).firstOrNull { depth(bare, it.range.first) == 0 }?.range?.first
            ?: cypher.length
        val items = split(cypher.substring(at.last + 1, tail))
        var changed = false
        val out = items.map { item ->
            val t = item.trim()
            val alone = Regex("^(?:DISTINCT\\s+)?([A-Za-z_]\\w*)(?:\\s+AS\\s+([A-Za-z_]\\w*))?$", RegexOption.IGNORE_CASE).matchEntire(t)
            val collected = Regex("^collect\\(\\s*(DISTINCT\\s+)?([A-Za-z_]\\w*)\\s*\\)(\\s+AS\\s+[A-Za-z_]\\w*)$", RegexOption.IGNORE_CASE).matchEntire(t)
            when {
                alone != null && alone.groupValues[1] in wanted && !t.startsWith("DISTINCT", true) -> {
                    changed = true; " " + projection(alone.groupValues[1]) + " AS " + alone.groupValues[2].ifEmpty { alone.groupValues[1] }
                }
                collected != null && collected.groupValues[2] in wanted -> {
                    changed = true; " collect(" + collected.groupValues[1] + projection(collected.groupValues[2]) + ")" + collected.groupValues[3]
                }
                else -> item
            }
        }
        return if (!changed) null else (cypher.substring(0, at.last + 1) + out.joinToString(",") + " " + cypher.substring(tail).trimStart()).trimEnd()
    }

    private fun projection(v: String) = "$v {.*, embedding: null, task_embedding: null, $ID: elementId($v), $LABELS: labels($v)}"

    // How deep [i] is inside brackets, braces or a subquery's parentheses.
    private fun depth(s: String, i: Int): Int {
        var d = 0
        for (c in s.substring(0, i)) when (c) { '(', '[', '{' -> d++; ')', ']', '}' -> d-- }
        return d
    }

    // The items of a RETURN clause, split at its top-level commas.
    private fun split(s: String): List<String> {
        val out = mutableListOf<String>(); var d = 0; var start = 0; var quote: Char? = null
        s.forEachIndexed { i, c ->
            when {
                quote != null -> if (c == quote) quote = null
                c == '\'' || c == '"' -> quote = c
                c in "([{" -> d++
                c in ")]}" -> d--
                c == ',' && d == 0 -> { out += s.substring(start, i); start = i + 1 }
            }
        }
        out += s.substring(start)
        return out
    }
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
    suspend fun run(memory: NodelMemory, cypher: String, params: Map<String, Any?> = emptyMap(), allowWrites: Boolean = false): Result {
        if (!allowWrites) writeClause(cypher)?.let { throw ReadOnlyException(it) }
        val statement = cypher.trim().trimEnd(';')
        // Off the main thread: a query blocks its thread, and the browser ran it on the screen's (38 s for "Conversations").
        val rows = withContext(Dispatchers.IO) {
            val t0 = System.currentTimeMillis()
            // Without the search vectors, which Relate's Android client reads a number at a time (about 31 ms for each
            // node's 1,024): the same query, its nodes returned as their other properties. Run as written if that fails.
            val lean = if (allowWrites) null else lean(statement)
            val got = lean?.let { q -> runCatching { memory.use { it.client.db.runRaw(q, params) } }.onFailure { e ->
                    android.util.Log.i("NodelGraph", "ran as written; without vectors it failed: ${e.message}") }.getOrNull() }
                ?: memory.use { it.client.db.runRaw(statement, params) }
            android.util.Log.i("NodelGraph", "query ran in ${System.currentTimeMillis() - t0} ms${if (lean != null) " (without vectors)" else ""}")
            got
        }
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
                // A node returned by [lean]: its properties, element id and labels, as a map.
                is Map<*, *> -> if (value[ID] is String && value[LABELS] is List<*>) {
                    val id = value[ID] as String
                    nodes.getOrPut(id) { GraphNode(id, (value[LABELS] as List<*>).map { it.toString() },
                        props(value.entries.filter { it.key != ID && it.key != LABELS }.associate { it.key.toString() to it.value })) }
                } else value.values.forEach(::walk)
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
