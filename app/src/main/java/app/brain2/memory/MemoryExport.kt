package app.brain2.memory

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
    suspend fun export(context: Context, memory: Brain2Memory, withNoteText: Boolean, model: String): Result = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, EXPORT_DIR).apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "nodel-memory-${LocalDate.now()}.rl")
        val raw = File(dir, "live-copy.rl")
        memory.withFileClosed { live -> live.copyTo(raw, overwrite = true) }

        val db = try { cleanCopy(raw, out, withNoteText) } finally { raw.delete() }
        val counts = try {
            db.run("MERGE (x:Export {key: 'export'}) SET x.app = 'Nodel', x.exported_at = \$at, x.model = \$model, x.note_text = \$text",
                mapOf("at" to OffsetDateTime.now().toString(), "model" to model, "text" to withNoteText))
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
    private const val PROPS = "[k IN keys(x) | [k, CASE WHEN valueType(x[k]) STARTS WITH 'ZONED DATETIME' THEN toString(x[k]) ELSE x[k] END, " +
        "valueType(x[k]) STARTS WITH 'ZONED DATETIME']]"

    /**
     * Writes a fresh Relate file at [to] holding only the live nodes and relationships of [from], with their properties.
     *
     * @return The new database, still open (the caller closes it).
     */
    private fun cleanCopy(from: File, to: File, withNoteText: Boolean): Database {
        val src = Database(from.absolutePath)
        val dst = Database(to.absolutePath)
        try {
            val nodes = src.run("MATCH (x) RETURN elementId(x) AS id, labels(x) AS labels, $PROPS AS props")
            val skipped = HashSet<String>()
            val dates = HashMap<String, MutableList<String>>()
            val groups = LinkedHashMap<List<String>, MutableList<Map<String, Any?>>>()
            for (n in nodes) {
                val id = n["id"].toString()
                @Suppress("UNCHECKED_CAST") val labels = (n["labels"] as List<Any?>).map { it.toString() }.sorted()
                if (!withNoteText && CHUNK in labels) { skipped += id; continue }
                val drop = if (withNoteText) emptySet() else labels.flatMap { NOTE_TEXT[it].orEmpty() }.toSet()
                val props = LinkedHashMap<String, Any?>()
                @Suppress("UNCHECKED_CAST") for (p in n["props"] as List<List<Any?>>) {
                    val key = p[0].toString()
                    if (key in drop) continue
                    props[key] = p[1]
                    if (p[2] == true) dates.getOrPut(key) { mutableListOf() } += id
                }
                groups.getOrPut(labels) { mutableListOf() } += mapOf("id" to id, "props" to props)
            }
            for ((labels, rows) in groups) for (chunk in rows.chunked(BATCH))
                dst.run("UNWIND \$rows AS row CREATE (n${labels.joinToString("") { ":" + name(it) }}) SET n = row.props, n.__eid = row.id",
                    mapOf("rows" to chunk))
            for ((key, ids) in dates) for (chunk in ids.chunked(BATCH))
                dst.run("UNWIND \$ids AS i MATCH (n {__eid: i}) SET n.${name(key)} = datetime(n.${name(key)})", mapOf("ids" to chunk))

            val rels = src.run("MATCH (a)-[x]->(b) RETURN elementId(x) AS id, elementId(a) AS a, elementId(b) AS b, type(x) AS type, $PROPS AS props")
            val relDates = HashMap<String, MutableList<String>>()
            val byType = LinkedHashMap<String, MutableList<Map<String, Any?>>>()
            for (r in rels) {
                if (r["a"].toString() in skipped || r["b"].toString() in skipped) continue
                val id = r["id"].toString()
                val props = LinkedHashMap<String, Any?>()
                @Suppress("UNCHECKED_CAST") for (p in r["props"] as List<List<Any?>>) {
                    props[p[0].toString()] = p[1]
                    if (p[2] == true) relDates.getOrPut(p[0].toString()) { mutableListOf() } += id
                }
                byType.getOrPut(r["type"].toString()) { mutableListOf() } += mapOf("id" to id, "a" to r["a"].toString(), "b" to r["b"].toString(), "props" to props)
            }
            for ((type, rows) in byType) for (chunk in rows.chunked(BATCH))
                dst.run("UNWIND \$rows AS row MATCH (a {__eid: row.a}) MATCH (b {__eid: row.b}) " +
                    "CREATE (a)-[x:${name(type)}]->(b) SET x = row.props, x.__rid = row.id", mapOf("rows" to chunk))
            for ((key, ids) in relDates) for (chunk in ids.chunked(BATCH))
                dst.run("UNWIND \$ids AS i MATCH ()-[x {__rid: i}]->() SET x.${name(key)} = datetime(x.${name(key)})", mapOf("ids" to chunk))
            dst.run("MATCH (n) REMOVE n.__eid")
            dst.run("MATCH ()-[x]->() REMOVE x.__rid")
            return dst
        } catch (e: Exception) {
            dst.close(); throw e
        } finally {
            src.close()
        }
    }

    private const val BATCH = 200

    private fun count(db: Database, query: String) = (db.run(query).firstOrNull()?.get("n") as? Number)?.toLong() ?: 0L

    /** Where exports wait to be shared, in the app's cache (emptied by Delete everything). */
    const val EXPORT_DIR = "exports"
}
