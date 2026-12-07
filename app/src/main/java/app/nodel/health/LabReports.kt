package app.nodel.health

import app.nodel.core.data.NodelDatabase
import app.nodel.health.LabParser
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The blood-test reports among the user's documents, read on the phone. Nothing is stored apart from the documents:
 * each report is parsed from its recognised text ([LabParser]) when it's needed, so a report deleted, edited or added
 * is reflected at once and nothing can drift out of step.
 */
class LabReports(private val db: NodelDatabase) {
    /** One report: its document, the date printed on it, the lab, and its results in printed order. */
    data class Report(val noteId: Long, val date: LocalDate, val lab: String?, val results: List<LabParser.Result>)

    /** One test in one report, for a test's history. */
    data class Point(val date: LocalDate, val noteId: Long, val result: LabParser.Result)

    /** Every lab report on the phone, oldest first. Empty if none. A document with fewer than three results isn't one. */
    suspend fun all(): List<Report> = withContext(Dispatchers.IO) {
        db.docs().stored().filter { it.kind == "document" || it.kind == "photo" }.mapNotNull { r ->
            val rows = r.mediaPath?.let { File("$it.rows.txt") }?.takeIf { it.exists() }?.readText()
            val results = LabParser.parse(rows?.takeIf { it.isNotBlank() } ?: r.text)
            if (results.size < 3) return@mapNotNull null
            val date = (r.docDate ?: r.noteDate).let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null
            Report(r.noteId, date, r.merchant, results)
        }.sortedWith(compareBy({ it.date }, { it.noteId }))
    }

    companion object {
        /** [key]'s value in every report that has it, oldest first. */
        fun history(reports: List<Report>, key: String): List<Point> =
            reports.mapNotNull { rep -> rep.results.firstOrNull { it.key == key }?.let { Point(rep.date, rep.noteId, it) } }
    }
}

/**
 * Which lab question a message is: the latest report ("my blood test results"), one test ("what's my TSH?"), or an
 * explanation of one ("explain my vitamin D"). Pure, so it is unit-tested.
 */
object LabRules {
    sealed interface Ask {
        data object Report : Ask
        data class Test(val key: String) : Ask
        data class Explain(val key: String) : Ask
    }

    private val REPORT = Regex("(?i)\\b(blood ?tests?|lab(?:oratory)? (?:results?|reports?|tests?)|test results?|blood results?|bloods|my results)\\b")
    private val EVERYDAY = setOf("total", "free", "white", "red", "mean", "serum", "plasma", "blood", "full")

    /** Words of a question about food (the health log), not about a blood test. */
    internal val FOOD = Regex("\\b(eat|ate|eaten|eating|meals?|food|intake|calories|kcal|diet|snack|breakfast|lunch|dinner|drink|drank)\\b")
    private val EXPLAIN = Regex("(?i)^(?:please )?(?:can you |could you )?(?:explain|what does .{2,40} mean|what is .{2,40} telling me|help me understand)")

    /**
     * The question in [message], or null. [tests] are the tests in the user's reports as (key, names), so "TSH",
     * "thyroid stimulating hormone" and "vitamin D" are recognised by the names printed on their own reports.
     */
    fun parse(message: String, tests: List<Pair<String, List<String>>>): Ask? {
        val m = message.lowercase()
        // "How much sodium did I eat?" is about food (the health log), not the sodium on a blood test.
        if (FOOD.containsMatchIn(m) && !REPORT.containsMatchIn(message)) return null
        val hit = tests.firstOrNull { (_, names) -> names.any { n -> n.length >= 2 && Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(n.lowercase()) + "(?![\\p{L}\\p{N}])").containsMatchIn(m) } }
        if (hit != null) return if (EXPLAIN.containsMatchIn(message.trim())) Ask.Explain(hit.first) else Ask.Test(hit.first)
        return if (REPORT.containsMatchIn(message)) Ask.Report else null
    }

    /** The short name for a test, for tight spaces: its bracket ("TSH") or its name without one ("Vitamin D, 25-Hydroxy"). */
    fun shortName(r: LabParser.Result): String =
        Regex("\\(([^)]{2,12})\\)").find(r.name)?.groupValues?.get(1)
            ?: r.name.replace(Regex("\\s*\\([^)]*\\)"), "").replace(Regex("(?i),?\\s*25-?hydroxy"), "").trim().ifBlank { r.name }

    /** The names a test can be asked about: as printed, without its bracket, the bracket alone ("TSH"), and a short form. */
    fun names(r: LabParser.Result): List<String> = names(r.name)

    /**
     * The names the test printed as [name] can be asked about, e.g. "Thyroid Stimulating Hormone (TSH)" gives the name,
     * "Thyroid Stimulating Hormone" and "TSH"; "Total Cholesterol" also "cholesterol" (said alone, people mean the total).
     */
    fun names(name: String): List<String> {
        val key = LabParser.keyOf(name)
        val bracket = Regex("\\(([^)]{2,12})\\)").find(name)?.groupValues?.get(1)
        val plain = name.replace(Regex("\\s*\\([^)]*\\)"), "").trim()
        // A short form that is an everyday word ("Total" from "Total Cholesterol") would name the test in "how much in total".
        val short = plain.replace(Regex("(?i),?\\s*25-?hydroxy|\\s+cholesterol$"), "").trim()
            .takeIf { it.length >= 3 && it != plain && it.lowercase() !in EVERYDAY }
        val extra = when (key) { "ldl" -> listOf("LDL", "bad cholesterol"); "hdl" -> listOf("HDL", "good cholesterol"); "vitamind" -> listOf("vitamin D", "vit D"); "hba1c" -> listOf("HbA1c", "blood sugar"); else -> emptyList() } +
            listOfNotNull("cholesterol".takeIf { plain.equals("Total Cholesterol", ignoreCase = true) })
        return (listOfNotNull(name, plain, bracket, short) + extra).distinct()
    }
}
