package app.brain2.spike

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import app.brain2.AppGraph
import app.brain2.agent.tasks.AgentOutcome
import app.brain2.core.data.ActionItem
import app.brain2.pipeline.OcrWorker
import java.io.File
import java.time.LocalDateTime
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** B4 (agent tool calls) and B6 (receipt structuring) — design.md §12.2. */
class Day5Bench(private val context: Context, private val log: (String) -> Unit) {
    private val g get() = AppGraph.get(context)
    private val json = Json { ignoreUnknownKeys = true }
    private val now = LocalDateTime.of(2026, 11, 22, 10, 30)   // fixed "now" so date resolution is reproducible

    // ------------------------------------------------------------------ B4

    @Serializable data class ActionCase(val id: String, val request: String, val tool: String, val text_has: List<String> = emptyList(),
                                        val due: String? = null, val person: String? = null, val target_action: String? = null)

    suspend fun b4(): Double {
        val cases = context.assets.open("spike/actions.jsonl").bufferedReader().readLines().filter { it.isNotBlank() }
            .map { json.decodeFromString(ActionCase.serializer(), it) }
        // Fixture to-dos for complete/set_due cases; removed afterwards.
        val fixtures = cases.mapNotNull { it.target_action }.distinct()
            .map { g.db.actions().insert(ActionItem(text = it, createdAt = System.currentTimeMillis())) }
        var pass = 0
        try {
            for (c in cases) {
                val o = g.agent.plan(c.request, now)
                val p = o as? AgentOutcome.Preview
                val problems = mutableListOf<String>()
                if (p == null) problems += "no preview: $o" else {
                    if (p.tool.id != c.tool) problems += "tool ${p.tool.id}"
                    val text = (p.args.text ?: "").lowercase()
                    c.text_has.filterNot { text.contains(it) }.forEach { problems += "text missing '$it'" }
                    if (c.tool != "complete_action" && c.due != p.args.dueAt) problems += "due ${p.args.dueAt} ≠ ${c.due}"
                    if (c.person != null && p.args.personName != c.person) problems += "person ${p.args.personName}"
                    c.target_action?.let { t -> if (p.args.actionId == null || g.db.actions().get(p.args.actionId)?.text != t) problems += "target ${p.args.actionId}" }
                }
                if (problems.isEmpty()) pass++
                log("${c.id} ${if (problems.isEmpty()) "PASS" else "FAIL " + problems.joinToString("; ")} — ${c.request}")
            }
        } finally { fixtures.forEach { g.db.actions().delete(it) } }
        val pct = Math.round(1000.0 * pass / cases.size) / 10.0
        log("B4 exact tool + args: $pass/${cases.size} = $pct%")
        Log.i(BENCH, "b4 pass=$pass n=${cases.size}")
        return pct
    }

    // ------------------------------------------------------------------ B6

    data class Receipt(val merchant: String, val date: String, val total: String, val lines: List<String>)

    private val receipts = listOf(
        Receipt("Lighthouse Home Store", "2026-10-30", "£24.00", listOf("42 Western Road, Brighton", "30/10/2026  14:12", "", "DESK LAMP SAGE GREEN   £24.00", "", "TOTAL                  £24.00", "VISA ****4471", "Thank you for shopping!")),
        Receipt("Fernhill Books", "2026-08-14", "£12.99", listOf("Independent booksellers", "14 Aug 2026", "", "The Overstory (pbk)    £12.99", "", "TOTAL                  £12.99", "CARD                   £12.99")),
        Receipt("Seafront Cafe", "2026-10-12", "£17.60", listOf("Madeira Drive", "12-10-2026 11:48", "Flat white x2           £6.40", "Cheese toastie           £7.20", "Brownie                  £4.00", "TOTAL                   £17.60")),
        Receipt("Western Road Pharmacy", "2026-11-03", "£9.90", listOf("Prescription services", "03/11/2026", "Prescription charge      £9.90", "", "TOTAL                    £9.90", "Paid: contactless")),
        Receipt("GreenGrocer Co", "2026-11-15", "£31.27", listOf("Fresh local produce", "15.11.2026 09:05", "Apples 1kg               £2.40", "Oat milk x3              £5.85", "Sourdough                £4.20", "Veg box                 £18.82", "TOTAL                   £31.27")),
    )

    private fun render(r: Receipt, seed: Int): Bitmap {
        val w = 720; val h = 220 + r.lines.size * 46
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.rgb(250, 248, 242))
        val rnd = Random(seed)
        c.rotate(rnd.nextFloat() * 3f - 1.5f, w / 2f, h / 2f)
        val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); color = Color.rgb(30, 30, 30) }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f; typeface = Typeface.MONOSPACE; color = Color.rgb(45, 45, 45) }
        c.drawText(r.merchant.uppercase(), 40f, 90f, head)
        r.lines.forEachIndexed { i, l -> c.drawText(l, 40f, 160f + i * 46, body) }
        val dot = Paint().apply { color = Color.argb(40, 0, 0, 0) }
        repeat(400) { c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, 1.2f, dot) }
        return bmp
    }

    suspend fun b6(): Double {
        val dir = File(context.getExternalFilesDir(null), "bench/receipts").apply { mkdirs() }
        var fields = 0; var correct = 0
        receipts.forEachIndexed { i, r ->
            val f = File(dir, "receipt-${i + 1}.png")
            f.outputStream().use { render(r, i).compress(Bitmap.CompressFormat.PNG, 100, it) }
            val t0 = System.currentTimeMillis()
            val ocr = OcrWorker.recognize(context, f)
            val got = try { g.ai.receipt(ocr, OcrWorker.loadBitmap(f, 1024)).value } catch (e: Exception) { log("receipt ${i + 1} FAILED ${e.message}"); null }
            val ms = System.currentTimeMillis() - t0
            val m = got?.merchant?.let { norm(it).contains(norm(r.merchant)) || norm(r.merchant).contains(norm(it)) } == true
            val d = got?.date == r.date
            val tot = got?.total?.let { money(it) == money(r.total) } == true
            fields += 3; correct += listOf(m, d, tot).count { it }
            log("receipt ${i + 1}: merchant ${ok(m)} date ${ok(d)} total ${ok(tot)} · ${ms} ms · $got")
        }
        val pct = Math.round(1000.0 * correct / fields) / 10.0
        log("B6 field accuracy: $correct/$fields = $pct% (images in ${dir.absolutePath})")
        Log.i(BENCH, "b6 correct=$correct fields=$fields")
        return pct
    }

    private fun ok(b: Boolean) = if (b) "✓" else "✗"
    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
    private fun money(s: String) = s.replace(Regex("[^0-9.]"), "").toDoubleOrNull()

    companion object { const val BENCH = "Brain2Bench" }
}
