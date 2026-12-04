package app.brain2.genui

import app.brain2.health.LabParser
import app.brain2.health.LabReports
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The screens for lab reports in Ask: LabReport (one report: how many results are high, low or in range, the ones
 * outside the range first) and LabTest (one test: the latest value against the lab's range, and every earlier value).
 * Built on the phone from [LabReports]; like health, never laid out by the cloud.
 */
object LabSurface {
    private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
    private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)
    /** Under a bar: the month over the year ("Sep" / "2026"), so four or more reports fit side by side. */
    private val BAR = DateTimeFormatter.ofPattern("MMM'\n'yyyy", Locale.US)

    private fun status(s: LabParser.Status) = when (s) {
        LabParser.Status.HIGH -> "high"; LabParser.Status.LOW -> "low"; LabParser.Status.IN_RANGE -> "in"; LabParser.Status.UNKNOWN -> "unknown"
    }

    private fun trend(now: Double, before: Double?) = when { before == null -> ""; now > before -> "up"; now < before -> "down"; else -> "same" }

    /** The latest report, or null when there is none. */
    fun reportMessages(reports: List<LabReports.Report>): List<String>? {
        val latest = reports.lastOrNull() ?: return null
        val previous = reports.dropLast(1)
        val ordered = latest.results.sortedBy { when (it.status) { LabParser.Status.HIGH -> 0; LabParser.Status.LOW -> 1; else -> 2 } }
        val record = buildJsonObject {
            put("kind", "lab.report"); put("about", latest.date.format(DAY)); latest.lab?.let { put("lab", it) }; put("note", latest.noteId)
            put("high", latest.results.count { it.status == LabParser.Status.HIGH })
            put("low", latest.results.count { it.status == LabParser.Status.LOW })
            put("inRange", latest.results.count { it.status == LabParser.Status.IN_RANGE })
            put("reports", reports.size)
            put("items", JsonArray(ordered.map { r ->
                val before = previous.lastOrNull { p -> p.results.any { it.key == r.key } }?.results?.first { it.key == r.key }
                buildJsonObject {
                    put("key", r.key); put("name", r.name); put("value", r.value); r.unit?.let { put("unit", it) }; r.range?.let { put("range", it) }
                    put("status", status(r.status)); before?.let { put("last", it.value) }; put("trend", trend(r.number, before?.number))
                }
            }))
        }
        return GenUiEngine.compile(listOf(Part("p0", "LabReport", "d.lab", null)), Dataset(buildJsonObject { put("lab", record) }))
    }

    /** One test across every report, or null when no report has it. */
    fun testMessages(reports: List<LabReports.Report>, key: String): List<String>? {
        val points = LabReports.history(reports, key).takeIf { it.isNotEmpty() } ?: return null
        val now = points.last(); val before = points.dropLast(1).lastOrNull()
        val r = now.result
        val record = buildJsonObject {
            put("kind", "lab.test"); put("about", now.date.format(DAY)); put("key", key); put("name", r.name); put("value", r.value)
            r.unit?.let { put("unit", it) }; r.range?.let { put("range", it) }; r.low?.let { put("low", it) }; r.high?.let { put("high", it) }
            put("status", status(r.status)); put("note", now.noteId)
            before?.let { put("last", it.result.value); put("lastDate", it.date.format(MONTH)) }; put("trend", trend(r.number, before?.result?.number))
            put("items", JsonArray(points.map { p ->
                buildJsonObject { put("label", p.date.format(BAR)); put("value", p.result.number); put("display", p.result.value); put("status", status(p.result.status)) }
            }))
        }
        return GenUiEngine.compile(listOf(Part("p0", "LabTest", "d.test", null)), Dataset(buildJsonObject { put("test", record) }))
    }

    /**
     * The on-phone instruction for explaining one result in plain words. The facts in it (value, range, above or below)
     * come from the report and from code; the model only says what the test measures. No diagnosis, causes or advice.
     */
    fun explainPrompt(reports: List<LabReports.Report>, key: String): String? {
        val points = LabReports.history(reports, key).takeIf { it.isNotEmpty() } ?: return null
        val r = points.last().result; val before = points.dropLast(1).lastOrNull()?.result
        val where = when (r.status) {
            LabParser.Status.HIGH -> "above"; LabParser.Status.LOW -> "below"; LabParser.Status.IN_RANGE -> "inside"; else -> "compared with"
        }
        return buildString {
            append("Explain one blood test result to the person it belongs to, in plain words, in two or three short sentences.\n")
            append("Test: ${r.name}. Their result: ${r.value}${r.unit?.let { " $it" } ?: ""}.")
            r.range?.let { append(" The lab's reference range: $it.") }
            append(" The result is $where that range.")
            before?.let { append(" Last time it was ${it.value}.") }
            append("\nSay in general terms what this test measures, then say plainly that this result is $where the lab's range")
            if (before != null) append(" and whether it went up or down since last time")
            append(". Do not diagnose. Do not guess causes. Do not suggest treatments, supplements, doses or lifestyle changes.")
            append(" Do not use the words 'may suggest' or 'could indicate'. End with exactly: Ask your doctor what it means for you.")
        }
    }

    private fun fmt(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()

    /** What the person sees when Qwen can't explain on the phone: the facts, from code. */
    fun plainFacts(reports: List<LabReports.Report>, key: String): String? {
        val points = LabReports.history(reports, key).takeIf { it.isNotEmpty() } ?: return null
        val r = points.last().result; val before = points.dropLast(1).lastOrNull()?.result
        val where = when (r.status) { LabParser.Status.HIGH -> "above"; LabParser.Status.LOW -> "below"; LabParser.Status.IN_RANGE -> "inside"; else -> "next to" }
        // A one-sided range reads as a limit: "above the lab's upper limit of 5.0", not "above the range of < 5.0".
        val against = when {
            r.low != null && r.high != null -> "$where the lab's range of ${r.range}"
            r.high != null -> if (r.status == LabParser.Status.HIGH) "above the lab's upper limit of ${fmt(r.high)}" else "under the lab's upper limit of ${fmt(r.high)}"
            r.low != null -> if (r.status == LabParser.Status.LOW) "below the lab's lower limit of ${fmt(r.low)}" else "over the lab's lower limit of ${fmt(r.low)}"
            else -> "with no range printed"
        }
        return "Your ${r.name} was ${r.value}${r.unit?.let { " $it" } ?: ""}, $against." +
            (before?.let { " Last time it was ${it.value}." } ?: "") + " Ask your doctor what it means for you."
    }
}
