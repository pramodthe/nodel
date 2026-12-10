package app.nodel.memory

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.pramodthe.relatememory.graph.Database
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Your memory, as one file": exports the memory graph as a Relate `.rl` file the user owns and can take anywhere.
 *
 * The live memory already is one Relate file, so an export closes it for a moment and copies it, then writes a fresh
 * Relate file with only what is live in that copy: every node and relationship with its properties, through Relate
 * itself. A fresh file matters: Relate leaves deleted data in a file's free space, so a plain copy could carry text
 * the user deleted, and removing note text in place would leave it readable in the bytes. Unless the user keeps it,
 * the full text of their notes is left out (each fact keeps its short quote as evidence). An `Export` node says when
 * and from which app it came. Indexes and constraints are not copied: the file is for reading. The live memory is
 * never modified, and nothing is uploaded: the file goes to the Android share sheet and the user picks where it goes.
 *
 * The file opens wherever Relate runs: `relate -d nodel-memory.rl "MATCH …"`, or `relate serve --mcp stdio --read-only`
 * so an assistant on a laptop can read it without being able to change it (docs/memory-on-laptop.md).
 */
object MemoryExport {

    /**
     * One export.
     *
     * @property file The exported copy, in the app's cache until the user shares it.
     * @property bytes Its size.
     * @property counts What is inside, e.g. "facts" to 99, in the order to show them.
     * @property withNoteText True if the notes' full text is inside.
     */
    data class Result(val file: File, val bytes: Long, val counts: Map<String, Long>, val withNoteText: Boolean)

    /**
     * Copies the memory into a new `.rl` file and prepares the copy.
     *
     * @param memory The app's memory.
     * @param withNoteText Keep the notes' full text (and the search vectors made from it). False keeps facts, people,
     *   places, preferences and each fact's short quote, but not whole notes.
     * @return The export, ready for [shareIntent].
     * @throws IllegalStateException If the memory stayed busy (learning) for two minutes.
     */
    /**
     * The agents' parts of memory, which an export can leave out: each agent keeps its records under its own labels in
     * the same graph, so a part is left out with its labels, and the relationships to it. Personal details are left
     * out unless the user includes them: a "memories only" export once carried the Wi-Fi password and the NHS number.
     *
     * @property byDefault Whether it is in an export until the user says otherwise.
     */
    enum class Part(val title: String, val about: String, val labels: Set<String>, val byDefault: Boolean) {
        HEALTH("Health", "Medicines, prescriptions and lab results", setOf("Medicine", "Prescription", "LabReport", "LabResult"), true),
        MONEY("Money", "Spending, bills, income, loans and savings",
            setOf("Spending", "Bill", "Income", "Payment", "Loan", "Regular", "Saving", "Warranty"), true),
        PLANS("Plans", "Plans, promises, deadlines and whether you kept them",
            setOf("Plan", "Promise", "Deadline", "Outcome"), true),
        ACTIONS("Actions", "What you asked Nodel to do: calls and texts it opened, alarms, calendar events", setOf("Action", "Tool"), true),
        PERSONAL("Personal details", "ID numbers, passwords and codes, contact details, addresses",
            setOf("Identifier", "Secret", "ContactPoint", "Address", "Expiry", "MedicalDetail"), false),
    }

    /** The parts in an export unless the user chooses: all but [Part.PERSONAL]. */
    val DEFAULT_PARTS: Set<Part> = Part.entries.filter { it.byDefault }.toSet()

    /**
     * Writes the export.
     *
     * @param parts The agents' parts to include; memory's own people, places and facts are always in.
     */
    suspend fun export(context: Context, memory: NodelMemory, withNoteText: Boolean, model: String,
                       parts: Set<Part> = DEFAULT_PARTS): Result = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, EXPORT_DIR).apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "nodel-memory-${LocalDate.now()}.rl")
        val raw = File(dir, "live-copy.rl")
        memory.withFileClosed { live -> live.copyTo(raw, overwrite = true) }

        val leftOut = (Part.entries - parts).flatMap { it.labels }
        val db = try { cleanCopy(raw, out, withNoteText, leftOut) } finally { raw.delete() }
        val counts = try {
            db.run("MERGE (x:Export {key: 'export'}) SET x.app = 'Nodel', x.exported_at = \$at, x.model = \$model, x.note_text = \$text, " +
                "x.parts = \$parts, x.left_out = \$out",
                mapOf("at" to OffsetDateTime.now().toString(), "model" to model, "text" to withNoteText,
                    "parts" to parts.map { it.title }, "out" to (Part.entries - parts).map { it.title }))
            linkedMapOf(
                "facts" to count(db, "MATCH (f:Fact) RETURN count(f) AS n"),
                "people, places and things" to count(db, "MATCH (e:Entity) RETURN count(e) AS n"),
                "preferences" to count(db, "MATCH (p:Preference) RETURN count(p) AS n"),
                "notes" to count(db, "MATCH (s:Source) RETURN count(s) AS n"),
            )
        } finally {
            db.close()
        }
        Result(out, out.length(), counts, withNoteText)
    }

    /**
     * The Android share sheet for an export: Files, Drive, Quick Share, email…
     *
     * @return The chooser to start.
     */
    fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            // As ClipData too, so the read grant also reaches the share sheet itself (its preview of the file).
            clipData = android.content.ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Save or send your memory")
    }

    // Properties that hold the notes' full text, or vectors made from it, left out of a "memories only" export.
    private val NOTE_TEXT = mapOf(
        "Message" to setOf("content", "embedding"),
        "Source" to setOf("title"), "Conversation" to setOf("title"),
        "Preference" to setOf("embedding"),
        "ReasoningTrace" to setOf("task", "task_embedding", "outcome"),
    )
    private const val CHUNK = "Chunk"

    private fun name(s: String) = "`" + s.replace("`", "``") + "`"

    // Reads a property list as [key, value, isDateTime] triples: date-times travel as text and are rebuilt with datetime().
    private fun props(keys: String) = "[k IN $keys | [k, CASE WHEN valueType(x[k]) STARTS WITH 'ZONED DATETIME' THEN toString(x[k]) ELSE x[k] END, " +
        "valueType(x[k]) STARTS WITH 'ZONED DATETIME']]"

    /**
     * Writes a fresh Relate file at [to] holding only the live nodes and relationships of [from], with their properties.
     *
     * Each copied node carries a temporary label with an index on its old id while the relationships are joined to it,
     * and date-times are set as each node or relationship is made: matched without an index, a memory of 9,000 nodes and
     * 20,000 relationships took more than 12 minutes to copy (every lookup read every node).
     *
     * @return The new database, still open (the caller closes it).
     */
    private fun cleanCopy(from: File, to: File, withNoteText: Boolean, leftOut: List<String>): Database {
        val src = Database(from.absolutePath)
        val dst = Database(to.absolutePath)
        try {
            dst.run("CREATE INDEX $INDEX IF NOT EXISTS FOR (n:${name(COPY)}) ON (n.__eid)")
            var at = System.currentTimeMillis()
            fun step(what: String) { val now = System.currentTimeMillis(); android.util.Log.i(TAG, "export: $what in ${now - at} ms"); at = now }
            // "Memories only" leaves out the notes' chunks and text, and their vectors (99% of what a node holds): they
            // aren't read at all. Nodes are read and written a page at a time, so "Everything" (190 MB of vectors for
            // Maya's notes) doesn't sit in memory at once: read whole, it took 3.5 GB and five minutes on the phone.
            // A part left out isn't read: its labels, and the relationships to it.
            val out = (leftOut + if (withNoteText) emptyList() else listOf(CHUNK)).joinToString(", ") { "'" + it.replace("'", "") + "'" }
            val where = if (out.isEmpty()) "" else "WHERE NOT any(l IN labels(x) WHERE l IN [$out])"
            val keys = if (withNoteText) "keys(x)" else "[k IN keys(x) WHERE NOT (" +
                NOTE_TEXT.entries.joinToString(" OR ") { (label, ks) -> "(x:${name(label)} AND k IN [${ks.joinToString { "'$it'" }}])" } + ")]"
            var read = 0
            while (true) {
                // The page is chosen before its properties are read: sorted after, every page read every node's vectors.
                val page = src.run("MATCH (x) $where WITH x ORDER BY elementId(x) SKIP \$skip LIMIT \$limit " +
                    "RETURN elementId(x) AS id, labels(x) AS labels, ${props(keys)} AS props", mapOf("skip" to read, "limit" to PAGE))
                val groups = LinkedHashMap<List<String>, MutableList<Map<String, Any?>>>()
                for (n in page) {
                    @Suppress("UNCHECKED_CAST") val labels = (n["labels"] as List<Any?>).map { it.toString() }.sorted()
                    @Suppress("UNCHECKED_CAST") val (props, dates) = split(n["props"] as List<List<Any?>>, emptySet())
                    groups.getOrPut(labels) { mutableListOf() } += mapOf("id" to n["id"].toString(), "props" to props, "dates" to dates)
                }
                for ((labels, rows) in groups) for (chunk in rows.chunked(BATCH))
                    dst.run("UNWIND \$rows AS row CREATE (n${(labels + COPY).joinToString("") { ":" + name(it) }}) SET n = row.props, n.__eid = row.id " +
                        "WITH n, row UNWIND row.dates AS d SET n[d.k] = datetime(d.v)", mapOf("rows" to chunk))
                read += page.size
                if (page.size < PAGE) break
            }
            step("$read nodes copied")

            val relWhere = if (out.isEmpty()) "" else "WHERE NOT any(l IN labels(a) + labels(b) WHERE l IN [$out])"
            val rels = src.run("MATCH (a)-[x]->(b) $relWhere RETURN elementId(a) AS a, elementId(b) AS b, type(x) AS type, ${props("keys(x)")} AS props")
            val byType = LinkedHashMap<String, MutableList<Map<String, Any?>>>()
            for (r in rels) {
                @Suppress("UNCHECKED_CAST") val (props, dates) = split(r["props"] as List<List<Any?>>, emptySet())
                byType.getOrPut(r["type"].toString()) { mutableListOf() } += mapOf("a" to r["a"].toString(), "b" to r["b"].toString(), "props" to props, "dates" to dates)
            }
            for ((type, rows) in byType) for (chunk in rows.chunked(BATCH))
                dst.run("UNWIND \$rows AS row MATCH (a:${name(COPY)} {__eid: row.a}) MATCH (b:${name(COPY)} {__eid: row.b}) " +
                    "CREATE (a)-[x:${name(type)}]->(b) SET x = row.props WITH x, row UNWIND row.dates AS d SET x[d.k] = datetime(d.v)", mapOf("rows" to chunk))
            step("${rels.size} relationships copied")
            dst.run("MATCH (n:${name(COPY)}) REMOVE n:${name(COPY)}, n.__eid")
            dst.run("DROP INDEX $INDEX")
            step("cleaned up")
            return dst
        } catch (e: Exception) {
            dst.close(); throw e
        } finally {
            src.close()
        }
    }

    // A node's or relationship's properties without those left out, and its date-times apart as [k, v] (text), to be
    // set with datetime() once made.
    private fun split(props: List<List<Any?>>, drop: Set<String>): Pair<Map<String, Any?>, List<Map<String, Any?>>> {
        val kept = LinkedHashMap<String, Any?>()
        val dates = mutableListOf<Map<String, Any?>>()
        for (p in props) {
            val key = p[0].toString()
            if (key in drop) continue
            if (p[2] == true) dates += mapOf("k" to key, "v" to p[1]) else kept[key] = p[1]
        }
        return kept to dates
    }

    // The temporary label and index of the copy (removed before the file is shared).
    private const val COPY = "__NodelCopy"
    private const val INDEX = "nodel_copy_eid"

    private const val BATCH = 200
    private const val PAGE = 500
    private const val TAG = "NodelExport"

    private fun count(db: Database, query: String) = (db.run(query).firstOrNull()?.get("n") as? Number)?.toLong() ?: 0L

    /** Where exports wait to be shared, in the app's cache (emptied by Delete everything). */
    const val EXPORT_DIR = "exports"
}
