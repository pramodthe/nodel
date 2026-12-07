package app.brain2.spike

import android.content.Context
import app.brain2.AppGraph
import app.brain2.chat.ChatViewModel
import app.brain2.core.data.Note
import app.brain2.live.answerThroughAsk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/**
 * Debug builds only: Maya's mock documents (`testdata/maya/documents`: receipts, a ticket, a warranty, an energy bill,
 * a clinic letter, three lab reports as PDFs, a lab report as a photo, a prescription label and a repeat slip) kept
 * through the real pipeline, LFM3-Omni reading each page, then read back: what each was sorted as, the lab results
 * and medicines found, and eight spoken-style questions answered through Ask. Push the files to the app's external
 * `files/maya-docs/` first. Started with `--es spike maya-docs`; results in logcat, tag Brain2.
 *
 * `--es spike tidy` instead removes the test leftovers: B16's synthetic documents (trashed, so memory forgets what
 * only they taught) and the conversation in Ask.
 */
class MayaDocsBench(private val context: Context, private val log: (String) -> Unit) {
    private val prefs = context.getSharedPreferences("brain2-bench", Context.MODE_PRIVATE)

    /** Trashes B16's documents and clears Ask's conversation. */
    suspend fun tidy() {
        val g = AppGraph.get(context)
        val b16 = prefs.all.filterKeys { it.startsWith("doc-") }.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }
        for ((key, id) in b16) {
            val note = g.db.notes().get(id)
            if (note != null && note.trashedAt == null) { g.notes.trash(id); log("[tidy] trashed B16's ${key.removePrefix("doc-")} (note $id)") }
            prefs.edit().remove(key).apply()
        }
        val cleared = withContext(Dispatchers.Main) { ChatViewModel(g).clear()?.size }
        log("[tidy] conversation cleared (${cleared ?: "busy, not"} turns)")
        log("[tidy] done")
    }

    suspend fun run() {
        val g = AppGraph.get(context)
        val files = context.getExternalFilesDir("maya-docs")?.listFiles { f -> f.extension in setOf("pdf", "png", "jpg") }?.sortedBy { it.name }.orEmpty()
        log("[maya] ${files.size} documents")
        val ids = linkedMapOf<String, Long>()
        for (f in files) {
            val key = "maya-${f.nameWithoutExtension}"
            var kept = prefs.getLong(key, -1).takeIf { it > 0 && g.db.notes().get(it)?.let { n -> n.trashedAt == null } == true }
            // A file changed since it was kept (a document redrawn): the old one goes to the trash and the new one is read.
            kept?.let { id -> if (f.lastModified() > (g.db.notes().get(id)?.createdAt ?: Long.MAX_VALUE)) { g.notes.trash(id); log("[maya] replaced ${f.name}"); kept = null } }
            ids[f.nameWithoutExtension] = kept ?: run {
                val pdf = f.extension == "pdf"
                val dir = File(context.filesDir, if (pdf) "docs" else "photos").apply { mkdirs() }
                val dst = File(dir, "${if (pdf) "doc" else "photo"}-${System.currentTimeMillis()}-${f.name}")
                f.copyTo(dst, overwrite = true)
                val id = if (pdf) g.notes.addDocumentFile(dst, LocalDate.now()) else g.notes.addPhotoFile(dst, LocalDate.now())
                prefs.edit().putLong(key, id).apply()
                id
            }
        }
        // Wait for every page to be read by LFM3-Omni and every document sorted.
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 20 * 60_000) {
            val pending = ids.values.count { id -> g.db.notes().get(id)?.status !in setOf(Note.Status.PROCESSED, Note.Status.FAILED) || g.db.docs().get(id) == null }
            if (pending == 0) break
            delay(3_000)
        }
        log("[maya] all read and sorted in ${(System.currentTimeMillis() - t0) / 1000} s")
        for ((name, id) in ids) {
            val d = g.db.docs().get(id)
            val n = g.db.notes().get(id)
            log("  [maya] $name: ${n?.status} · ${d?.type} · \"${d?.title}\" · date ${d?.docDate} · ${d?.merchant ?: "-"} ${d?.total ?: ""}" +
                (d?.appointmentAt?.let { " · appointment $it" } ?: ""))
        }
        val labs = g.labs.all()
        log("[maya] lab reports: ${labs.size}")
        for (r in labs) {
            val flagged = r.results.filter { it.status.name != "NORMAL" }
            log("  [maya] ${r.date} ${r.lab ?: ""}: ${r.results.size} results; out of range: ${flagged.joinToString { "${it.name} ${it.value} ${it.status}" }}")
            log("    ${r.results.joinToString(" · ") { "${it.name} ${it.value}${it.unit?.let { u -> " $u" } ?: ""}" }}")
        }
        val meds = g.medicines.current()
        log("[maya] medicines: ${meds.size}")
        for (m in meds) log("  [maya] ${m.med.name} ${m.med.strength} ${m.med.form ?: ""} · ${m.med.directions ?: ""} · dispensed ${m.med.dispensed} · repeat due ${m.med.repeatDue} · ${m.pharmacy ?: ""}")
        val chat = withContext(Dispatchers.Main) { ChatViewModel(g) }
        for (q in QUESTIONS) {
            val t = System.currentTimeMillis()
            val reply = answerThroughAsk(chat, q)
            log("  [maya] Q \"$q\" → \"$reply\" · ${System.currentTimeMillis() - t} ms")
        }
        log("[maya] done")
    }

    private companion object {
        val QUESTIONS = listOf(
            "What's my TSH?",
            "Is my vitamin D low?",
            "When is my levetiracetam repeat due?",
            "What medicines am I on?",
            "Show me the receipt for the kettle",
            "When is my train?",
            "How much was the energy bill?",
            "Find my blood test letter",
        )
    }
}
