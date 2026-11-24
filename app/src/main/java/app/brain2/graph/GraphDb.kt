package app.brain2.graph

import app.brain2.trace.Tracing
import app.brain2.trace.Tracing.SpanType
import android.content.Context
import android.util.Log
import ai.relatedb.Database
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The context graph's storage: an embedded **Relate by Neo4j** database (Cypher) in app-private storage
 * (design.md §4.4), stored as one single-file `.rl` bundle (WAL, snapshot and catalog in one file) so the whole
 * brain can be exported by copying that file after a checkpoint. Relate runs in-process through its C ABI (librelate_ffi.so, cross-compiled for Android)
 * and the official Java client. One connection, serialised by a mutex; every query takes parameters, so
 * names like "Daniel's" never become Cypher syntax.
 */
class GraphDb(context: Context) {
    /** The live brain: one Relate `.rl` bundle. */
    val file = File(context.filesDir, "brain2.rl")
    private val lock = Mutex()
    @Volatile private var db: Database? = null
    @Volatile private var conn: Database.Connection? = null

    private fun open(): Database.Connection {
        conn?.let { return it }
        val d = Database.open(file.absolutePath)
        val c = d.connect()
        db = d; conn = c
        SCHEMA.forEach { q -> run(c, q, emptyMap()) }
        return c
    }

    /** Executes a statement (DDL or write). */
    suspend fun exec(cypher: String, params: Map<String, Any?> = emptyMap()) = cypherSpan(cypher, params) {
        withContext(Dispatchers.IO) { lock.withLock { run(open(), cypher, params); Unit } }
    }

    /** Runs a query and returns rows of plain Kotlin values (String, Long, Double, Boolean, LocalDate, List, null). */
    suspend fun rows(cypher: String, params: Map<String, Any?> = emptyMap()): List<List<Any?>> = cypherSpan(cypher, params) {
        withContext(Dispatchers.IO) { lock.withLock { run(open(), cypher, params) } }
    }

    /** Debug traces: each Cypher statement as a tool span (only inside a trace), with its row count. */
    private suspend fun <T> cypherSpan(cypher: String, params: Map<String, Any?>, block: suspend () -> T): T =
        Tracing.span("cypher", SpanType.TOOL, mapOf("cypher" to cypher.trim(), "params" to params), onlyInTrace = true) { s ->
            block().also { r -> if (r is List<*>) s.output("rows" to r.size, "first" to r.take(5)) }
        }

    /**
     * Several statements in one lock hold and **one Relate transaction** (used by the per-note sync): a note's
     * facts, entities and edges land together or not at all.
     */
    suspend fun batch(block: suspend Batch.() -> Unit) = Tracing.span("relate.transaction", SpanType.TOOL, onlyInTrace = true) { batchImpl(block) }

    private suspend fun batchImpl(block: suspend Batch.() -> Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            val c = open()
            c.begin()
            try {
                Batch(c).block()
                c.commit()
            } catch (e: Throwable) {
                runCatching { c.rollback() }
                throw e
            }
        }
    }

    inner class Batch(private val c: Database.Connection) {
        fun exec(cypher: String, params: Map<String, Any?> = emptyMap()) { run(c, cypher, params) }
        fun rows(cypher: String, params: Map<String, Any?> = emptyMap()) = run(c, cypher, params)
    }

    /** Flushes the write-ahead log into a checkpoint (used before exporting the brain as a file). */
    suspend fun checkpoint() = withContext(Dispatchers.IO) {
        lock.withLock { open(); db?.checkpoint() }
    }

    /** Closes the store so its files can be copied or replaced; the next call reopens it. */
    suspend fun <T> closed(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching { conn?.close(); db?.close() }
            conn = null; db = null
            block()
        }
    }

    /** Wipes the graph (Delete everything, R20): the bundle and any sidecar files Relate keeps beside it. */
    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching { conn?.close(); db?.close() }
            conn = null; db = null
            file.parentFile?.listFiles { f -> f.name.startsWith(file.name) || f.name.startsWith(".${file.name}") }
                ?.forEach { it.deleteRecursively() }
        }
    }

    private fun run(c: Database.Connection, cypher: String, params: Map<String, Any?>): List<List<Any?>> {
        val nonNull = params.filterValues { it != null }
        val result = if (nonNull.isEmpty()) c.query(cypher) else c.query(cypher, nonNull)
        return result.rows()
    }

    companion object {
        const val TAG = "Brain2Graph"

        /** Generated from the Brain2 Life Ontology (Ontology.kt, design.md §4.4) — idempotent, run on every open. */
        val SCHEMA = Ontology.ddl()

        fun warn(msg: String, e: Throwable? = null) = Log.w(TAG, msg, e)
    }
}
