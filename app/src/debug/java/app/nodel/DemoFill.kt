package app.nodel

import android.content.Context
import android.util.Log
import app.nodel.demo.DemoMemoryLoader
import app.nodel.spike.DocBench
import java.io.File
import java.time.LocalDate

/**
 * Fills Nodel with Maya, the fictional demo persona (testdata/maya), so a demo starts with a full context graph.
 *
 * Everything goes in the way a user's own things do, so each becomes a memory source and is learned (health ones on
 * the phone only):
 * - a short "about me" note (her name, work and best friend, from what her diary and documents already say), so
 *   "What's my name?" has an answer;
 * - her 40 diary notes (the bundled demo notes);
 * - the eight documents of the document benchmark (receipts, a warranty, a clinic letter, a prescription, a train
 *   ticket, an energy bill), drawn on the phone; the clinic letter with the dates of her own letter in
 *   testdata/maya/documents;
 * - any files pushed to `<external files>/demo-import/`, named `<yyyy-MM-dd>_<name>.<pdf|png|jpg>` (the date is when
 *   the document was kept), e.g. Maya's blood test reports.
 *
 * It can run again: what is already in Nodel is not added twice. Learning takes a while; keep Nodel on screen so ColorOS
 * doesn't pause it. Progress is in logcat, tags NodelDemo and NodelMemory.
 */
object DemoFill {
    private const val TAG = "NodelDemo"
    private const val PREFS = "nodel-demo"
    // Nothing here that her notes don't already say, and no health. Dated the day after her last diary note: a summary
    // of the year dated 1 March told memory she worked with Halcyon in March (her first contract was in May).
    private const val ABOUT = "About me: I'm Maya Hart. I live in Brighton and I'm a designer at Northlight. " +
        "I also do freelance brand work for Halcyon on evenings and weekends. Priya is my best friend, " +
        "and Aunt Carol is Mum's younger sister; she lives in Hove."
    private val ABOUT_DATE: LocalDate = LocalDate.of(2026, 11, 22)

    /**
     * Adds Maya's notes and documents that are not in Nodel yet.
     *
     * @return How many notes and documents were added.
     */
    suspend fun run(context: Context, graph: AppGraph): Int {
        val about = if (graph.db.notes().idWithText(ABOUT) == null) { graph.notes.addText(ABOUT, ABOUT_DATE); 1 } else 0
        val notes = DemoMemoryLoader.load(context, graph) + about
        Log.i(TAG, "demo: $notes diary note(s) added")
        val bench = DocBench(context, { Log.i(TAG, it) }, demo = true).keepDocuments().size
        Log.i(TAG, "demo: $bench benchmark document(s) in Nodel")
        val more = importFolder(context, graph, File(context.getExternalFilesDir(null), "demo-import"))
        Log.i(TAG, "demo: $more pushed document(s) added; done")
        return notes + more
    }

    // Files named "<yyyy-MM-dd>_<name>.<ext>"; each is kept once (its note id is remembered by file name).
    private suspend fun importFolder(context: Context, graph: AppGraph, dir: File): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var added = 0
        dir.listFiles().orEmpty().sortedBy { it.name }.forEach { f ->
            val date = runCatching { LocalDate.parse(f.name.substringBefore('_')) }.getOrNull()
            val ext = f.extension.lowercase()
            if (date == null || ext !in setOf("pdf", "png", "jpg", "jpeg")) { Log.w(TAG, "demo: skipped ${f.name}"); return@forEach }
            val kept = prefs.getLong(f.name, -1).takeIf { it > 0 }?.let { graph.db.notes().get(it) }
            if (kept != null && kept.trashedAt == null) return@forEach
            val stamp = System.currentTimeMillis()
            val id = if (ext == "pdf") {
                val dst = File(File(context.filesDir, "docs").apply { mkdirs() }, "doc-$stamp-${f.name.substringAfter('_')}")
                f.copyTo(dst, true); graph.notes.addDocumentFile(dst, date)
            } else {
                val dst = File(File(context.filesDir, "photos").apply { mkdirs() }, "photo-$stamp-${f.name.substringAfter('_')}")
                f.copyTo(dst, true); graph.notes.addPhotoFile(dst, date)
            }
            prefs.edit().putLong(f.name, id).apply()
            added++
        }
        return added
    }
}
