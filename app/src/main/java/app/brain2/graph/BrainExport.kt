package app.brain2.graph

import ai.relatedb.Database
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.brain2.AppGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime

/**
 * "Your brain, as a file": exports the context graph as one Relate `.rl` bundle the user owns.
 *
 * The live brain is already a `.rl` file, so an export is Relate's documented backup — checkpoint, copy the
 * file — followed by stamping the *copy* with Relate itself: a `Brain2` node (when, which ontology, what is
 * inside) and, only if the user asks, each note's full text on its `Note` node. The live brain is never
 * modified. The file opens anywhere Relate runs: `relate -d brain2.rl`, Python's `relate-db`, or
 * `relate serve --mcp stdio --read-only -d brain2.rl` for an assistant on a laptop (docs/brain-on-laptop.md).
 */
object BrainExport {

    data class Result(val file: File, val bytes: Long, val counts: Map<String, Long>, val withNoteText: Boolean)

    suspend fun export(context: Context, graph: AppGraph, includeNoteText: Boolean): Result = withContext(Dispatchers.IO) {
        graph.contextGraph.backfillIfNeeded()
        val dir = File(context.cacheDir, EXPORT_DIR).apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "brain2-${LocalDate.now()}.rl")

        // 1. Relate's backup: flush the WAL into the bundle, then copy the file while no handle is open.
        graph.graphDb.checkpoint()
        graph.graphDb.closed { graph.graphDb.file.copyTo(out, overwrite = true) }

        // 2. Stamp the copy (and add note text if asked) through Relate, then checkpoint it.
        val notes = if (includeNoteText) graph.db.retrieval().liveNotes() else emptyList()
        val db = Database.open(out.absolutePath)
        val conn = db.connect()
        val counts = try {
            conn.query(
                "MERGE (b:Brain2 {key: 'export'}) SET b.exported_at = \$at, b.ontology = \$ontology, " +
                    "b.extraction = \$extraction, b.note_text = \$withText, b.app = 'Brain2'",
                mapOf("at" to OffsetDateTime.now().toString(), "ontology" to Ontology.VERSION,
                    "extraction" to app.brain2.ai.Prompts.EXTRACT_VERSION, "withText" to includeNoteText),
            )
            if (notes.isNotEmpty()) {
                notes.chunked(200).forEach { chunk ->
                    conn.query("UNWIND \$rows AS r MATCH (n:Note {id: r.id}) SET n.text = r.text, n.title = r.title",
                        mapOf("rows" to chunk.map { mapOf("id" to it.id, "text" to it.text, "title" to (it.title ?: "")) }))
                }
            }
            db.checkpoint()
            linkedMapOf(
                "people and things" to count(conn, "MATCH (e:${Ontology.ENTITY_LABEL}) RETURN count(e)"),
                "memories" to count(conn, "MATCH (f:Fact) RETURN count(f)"),
                "notes" to count(conn, "MATCH (n:Note) RETURN count(n)"),
                "relationships" to count(conn, "MATCH ()-[r:${Ontology.REL_TYPES}]->() RETURN count(r)"),
            )
        } finally {
            conn.close(); db.close()
        }
        Result(out, out.length(), counts, includeNoteText)
    }

    /** The Android share sheet for an exported brain (Drive, Quick Share, email, Files…). */
    fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Save or send your brain")
    }

    /** Removes exported copies (Delete everything). */
    fun clear(context: Context) { File(context.cacheDir, EXPORT_DIR).deleteRecursively() }

    private fun count(conn: Database.Connection, q: String) = (conn.query(q).rows().firstOrNull()?.firstOrNull() as? Number)?.toLong() ?: 0L

    const val EXPORT_DIR = "exports"
}
