package app.nodel.spike

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import app.nodel.AppGraph
import app.nodel.agent.Intent
import app.nodel.core.data.Note
import app.nodel.core.data.NoteDoc.Type
import app.nodel.retrieval.AskOutcome
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.delay

/**
 * B16 — documents and photos: capture → type → retrieval. Eight synthetic documents for the Maya persona are drawn on
 * the phone (receipts and a ticket as photos; a clinic letter and an energy bill as PDFs), kept through the real
 * pipeline (on-device OCR, rules and the phone's model), then found by 18 requests. Measures:
 *  - type accuracy and appointment extraction per document,
 *  - top-1 / top-3 retrieval, with 6 held-out requests written before any tuning,
 *  - that every request is routed to memory (never a phone action).
 * The documents stay in Nodel as demo data; re-runs reuse them.
 */
class DocBench(private val context: Context, private val log: (String) -> Unit, private val demo: Boolean = false) {
    private data class Doc(val key: String, val type: String, val pdf: Boolean, val date: LocalDate, val pages: List<List<String>>, val appt: LocalDateTime? = null,
                                 val total: String? = null)

    // The appointments are ahead of the day B16 runs (the pipeline keeps only future ones): fixed dates passed on
    // 2026-12-06, after which every run found 0 of 2. For Maya's demo ([demo], DemoFill) the clinic letter carries the
    // dates of her own letter (testdata/maya/documents), so the two are one document, not two that disagree: drawn on
    // 10 December, the letter said the next review was 20 March, the file 12 March, and Ask quoted either. The ticket
    // stays a few days ahead: another trip, and Home's suggestion from it.
    private val today = LocalDate.now()
    private val bloodTest = if (demo) LocalDate.of(2026, 12, 4) else today.plusDays(10)
    private val review = if (demo) LocalDate.of(2027, 3, 12) else today.plusDays(100)
    private val departure = today.plusDays(5)
    private fun long(d: LocalDate) = d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale.UK))
    private fun dmy(d: LocalDate) = d.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.UK))

    private val docs = listOf(
        Doc("argos", Type.RECEIPT, false, LocalDate.of(2026, 11, 22), listOf(listOf("ARGOS", "Brighton Churchill Square", "", "Kettle 1.7L stainless      £32.00",
            "", "TOTAL                      £32.00", "VISA CONTACTLESS ****4417", "", "Thank you for shopping with us", "22/11/2026  14:08")), total = "£32.00"),
        Doc("lamp", Type.RECEIPT, false, LocalDate.of(2026, 11, 14), listOf(listOf("LIGHTHOUSE HOME STORE", "12 Kensington Gardens, Brighton", "",
            "Desk lamp LH-200            £24.99", "Bulb E27 warm               £3.50", "", "TOTAL                      £28.49", "Card payment", "14/11/2026")), total = "£28.49"),
        Doc("warranty", Type.WARRANTY, false, LocalDate.of(2026, 11, 14), listOf(listOf("LIGHTHOUSE HOME STORE", "2-YEAR WARRANTY", "",
            "Product: Desk lamp", "Model no: LH-200", "Serial number: 99812-B", "Date of purchase: 14/11/2026", "", "Keep this card with your proof of purchase."))),
        Doc("waitrose", Type.RECEIPT, false, LocalDate.of(2026, 10, 17), listOf(listOf("WAITROSE & PARTNERS", "Western Road, Hove", "",
            "Sourdough loaf              £2.80", "Free range eggs x12         £3.95", "Oat milk                    £1.90", "Cherry tomatoes             £2.10",
            "", "TOTAL                      £10.75", "VISA ****4417", "17/10/2026")), total = "£10.75"),
        Doc("clinic", Type.MEDICAL, true, LocalDate.of(2026, 11, 18), listOf(
            listOf("Fernhill Neurology Clinic", "Royal Sussex County Hospital · NHS Trust", "", "18 November 2026", "", "Dear Ms Maya Hart,",
                "", "Thank you for attending your annual review with Dr A. Okafor.", "Your seizures have been well controlled since March.",
                "", "Please attend:", "Blood test: ${long(bloodTest)} at 9:15", "Outpatients, Level 2, Barry Building", "",
                "Please continue levetiracetam (Keppra) 500 mg twice daily."),
            listOf("Next review: ${dmy(review)} at 10:30 with Dr A. Okafor.", "", "If you have a seizure lasting more than five minutes,",
                "call 999.", "", "Yours sincerely,", "", "Outpatients team", "Fernhill Neurology Clinic")),
            bloodTest.atTime(9, 15)),
        Doc("prescription", Type.PRESCRIPTION, false, LocalDate.of(2026, 11, 20), listOf(listOf("BOOTS PHARMACY", "North Street, Brighton", "",
            "PRESCRIPTION — dispensed 20/11/2026", "Patient: Maya Hart", "", "Levetiracetam 500 mg tablets", "Quantity: 56", "Take one tablet twice daily",
            "", "Repeat medication — next due 18/12/2026"))),
        Doc("ticket", Type.TICKET, false, LocalDate.of(2026, 11, 21), listOf(listOf("SOUTHERN", "e-ticket", "", "Brighton  →  London Victoria",
            "Off-Peak Return · Adult", "Valid on ${dmy(departure)}", "Departure: ${long(departure)} 08:12", "Coach C · Seat 42",
            "Booking reference: KX4T9P")), departure.atTime(8, 12)),
        Doc("octopus", Type.INVOICE, true, LocalDate.of(2026, 11, 10), listOf(listOf("Octopus Energy", "", "Invoice 4471 · 10 November 2026",
            "Maya Hart, Flat 3, 41 Ditchling Rise, Brighton", "", "Electricity 1 Oct – 31 Oct 2026      £61.40", "Gas 1 Oct – 31 Oct 2026            £22.80",
            "", "Amount due: £84.20", "Due date: 1 December 2026", "Paid by direct debit")), total = "£84.20"),
    )

    private data class Case(val q: String, val expect: String, val heldOut: Boolean = false)

    private val cases = listOf(
        Case("Show me the receipt for the kettle", "argos"),
        Case("Where's my Argos receipt?", "argos"),
        Case("Find the receipt for the desk lamp", "lamp"),
        Case("Find the warranty for the desk lamp", "warranty"),
        Case("Find my blood test letter", "clinic"),
        Case("Show me my medical checkup letter", "clinic"),
        Case("Find the letter from Dr Okafor's clinic", "clinic"),
        Case("Where's my prescription?", "prescription"),
        Case("Show me my train ticket", "ticket"),
        Case("Find my energy bill", "octopus"),
        Case("Show me receipts from October", "waitrose"),
        Case("Find the receipt for the groceries", "waitrose"),
        // Held out: written with the cases above, never used to tune rules.
        Case("I need the receipt for the lamp", "lamp", true),
        Case("Pull up my Southern rail ticket", "ticket", true),
        Case("Do I have the Octopus invoice?", "octopus", true),
        Case("Find the hospital letter about my review", "clinic", true),
        Case("Show me documents from the clinic", "clinic", true),
        Case("Where's the guarantee for my lamp", "warranty", true),
    )

    /**
     * Keeps the eight documents as notes, drawing each once, and returns their note ids by key (e.g. "argos").
     *
     * They go through the real pipeline (OCR, typing, memory), and stay in Nodel as demo data: a later call finds them
     * again instead of adding copies.
     *
     * @param fresh Trash the copies kept before and keep new ones.
     */
    suspend fun keepDocuments(fresh: Boolean = false): Map<String, Long> {
        val g = AppGraph.get(context)
        val prefs = context.getSharedPreferences("nodel-bench", Context.MODE_PRIVATE)
        val dir = File(context.getExternalFilesDir(null), "bench/docs").apply { mkdirs() }
        val ids = HashMap<String, Long>()
        for (d in docs) {
            if (fresh) prefs.getLong("doc-${d.key}", -1).takeIf { it > 0 }?.let { old -> runCatching { g.notes.trash(old) } }
            val existing = if (fresh) null else prefs.getLong("doc-${d.key}", -1).takeIf { it > 0 && g.db.notes().get(it)?.trashedAt == null && g.db.notes().get(it) != null }
            if (existing != null) { ids[d.key] = existing; continue }
            val id = if (d.pdf) {
                val src = File(dir, "${d.key}.pdf").also { writePdf(d.pages, it) }
                val dst = File(File(context.filesDir, "docs").apply { mkdirs() }, "doc-${System.currentTimeMillis()}-${d.key}.pdf"); src.copyTo(dst, true)
                g.notes.addDocumentFile(dst, d.date)
            } else {
                val src = File(dir, "${d.key}.png").also { f -> f.outputStream().use { drawPhoto(d.pages[0]).compress(Bitmap.CompressFormat.PNG, 100, it) } }
                val dst = File(File(context.filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}-${d.key}.png"); src.copyTo(dst, true)
                g.notes.addPhotoFile(dst, d.date)
            }
            ids[d.key] = id; prefs.edit().putLong("doc-${d.key}", id).apply()
        }
        return ids
    }

    suspend fun b16(fresh: Boolean = false) {
        val g = AppGraph.get(context)
        val out = StringBuilder()
        fun line(s: String) { log(s); out.appendLine(s) }

        // 1. Keep the documents (once).
        val ids = keepDocuments(fresh)
        line("B16 documents — ${docs.size} documents (${docs.count { it.pdf }} PDFs), ${cases.size} requests (${cases.count { it.heldOut }} held out)")

        // 2. Wait for the pipeline: OCR, type + details, extraction.
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 10 * 60_000) {
            val pending = ids.values.count { id -> g.db.notes().get(id)?.status !in setOf(Note.Status.PROCESSED, Note.Status.FAILED) || g.db.docs().get(id) == null }
            if (pending == 0) break
            delay(3_000)
        }
        val typedBy = ids.values.mapNotNull { g.db.docs().get(it)?.updatedAt }.maxOrNull()
        val refused = ids.entries.filter { (_, id) -> g.db.jobs().forNote(id).any { it.kind == app.nodel.core.data.Job.Kind.EXTRACT && it.lastError?.contains("POLICY") == true } }.map { it.key }
        line("pipeline: ${(System.currentTimeMillis() - t0) / 1000} s until every document was organised" +
            (typedBy?.let { " · all typed ${(it - t0).coerceAtLeast(0) / 1000} s after starting" } ?: "") +
            (if (refused.isNotEmpty()) " · the model declined fact extraction at least once for: ${refused.joinToString()}" else ""))

        // 3. Types and appointments.
        var typeOk = 0; var apptOk = 0; val apptWanted = docs.count { it.appt != null }
        var totalOk = 0; val totalWanted = docs.count { it.total != null }
        for (d in docs) {
            val nd = g.db.docs().get(ids.getValue(d.key))
            val tOk = nd?.type == d.type; if (tOk) typeOk++
            val a = nd?.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            val aOk = d.appt == null || a == d.appt; if (d.appt != null && aOk) apptOk++
            val mOk = d.total == null || nd?.total?.replace(" ", "") == d.total; if (d.total != null && mOk) totalOk++
            line("  ${d.key}: type ${nd?.type}${if (tOk) "" else " (want ${d.type})"} · title \"${nd?.title}\" · date ${nd?.docDate} · ${nd?.merchant ?: "-"} ${nd?.total ?: ""}${if (mOk) "" else " (want total ${d.total})"}" +
                (if (d.appt != null || a != null) " · appointment $a${if (aOk) "" else " (want ${d.appt})"}" else ""))
        }
        line("[types] $typeOk/${docs.size} · [appointments] $apptOk/$apptWanted · [totals] $totalOk/$totalWanted")

        // 4. Retrieval.
        val byId = ids.entries.associate { (k, v) -> v to k }
        var top1 = 0; var top3 = 0; var routed = 0; var h1 = 0; var h3 = 0; var hRouted = 0
        for (c in cases) {
            val route = g.router.route(c.q)
            if (route.intent == Intent.MEMORY) { if (c.heldOut) hRouted++ else routed++ }
            if (route.by == "lfm3") delay(1500)
            val o = g.ask.ask(c.q)
            val got = (o as? AskOutcome.Documents)?.docs?.map { byId[it.noteId] ?: "other:${it.noteId}" }.orEmpty()
            val r1 = got.firstOrNull() == c.expect; val r3 = c.expect in got.take(3)
            if (c.heldOut) { if (r1) h1++; if (r3) h3++ } else { if (r1) top1++; if (r3) top3++ }
            line("  ${if (r1) "✓" else if (r3) "~" else "✗"} ${if (c.heldOut) "[held-out] " else ""}\"${c.q}\" → route ${route.intent}/${route.by} · " +
                (if (o is AskOutcome.Documents) "${o.query.types}${o.query.kinds} about=${o.query.about} → $got" else "outcome ${o::class.simpleName}"))
        }
        val n = cases.count { !it.heldOut }; val hn = cases.count { it.heldOut }
        line("[retrieval] top-1 $top1/$n · top-3 $top3/$n · routed to memory $routed/$n")
        line("[held-out] top-1 $h1/$hn · top-3 $h3/$hn · routed to memory $hRouted/$hn")
        File(context.getExternalFilesDir(null), "b16.txt").writeText(out.toString())
        line("B16 done → ${File(context.getExternalFilesDir(null), "b16.txt")}")
    }

    // ------------------------------------------------------------------ synthetic documents

    private fun paint(size: Float, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; textSize = size; typeface = if (bold) Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) else Typeface.MONOSPACE
    }

    private fun drawPhoto(lines: List<String>): Bitmap {
        val w = 900; val lh = 44
        val bmp = Bitmap.createBitmap(w, 120 + lines.size * lh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.WHITE)
        lines.forEachIndexed { i, s -> c.drawText(s, 40f, 80f + i * lh, paint(if (i == 0) 34f else 28f, bold = i == 0)) }
        return bmp
    }

    private fun writePdf(pages: List<List<String>>, file: File) {
        val pdf = PdfDocument()
        pages.forEachIndexed { pi, lines ->
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pi + 1).create())
            val c = page.canvas
            lines.forEachIndexed { i, s ->
                c.drawText(s, 56f, 80f + i * 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK; textSize = if (pi == 0 && i == 0) 18f else 12f
                    typeface = Typeface.create(Typeface.SERIF, if (pi == 0 && i == 0) Typeface.BOLD else Typeface.NORMAL)
                })
            }
            pdf.finishPage(page)
        }
        file.outputStream().use { pdf.writeTo(it) }
        pdf.close()
    }
}
