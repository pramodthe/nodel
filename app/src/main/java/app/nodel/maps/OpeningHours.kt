package app.nodel.maps

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/**
 * A place's opening hours as OpenStreetMap writes them ("Mo-Fr 08:00-18:00; Sa 09:00-17:00; Su off", "24/7"), read by
 * rule to say whether it is open at a time and when that changes.
 *
 * Reads the common forms: rules separated by ";", days and day ranges ("Mo-Fr", "Sa,Su"), one or more times a day
 * ("08:00-12:00,13:00-17:30"), times past midnight ("18:00-02:00"), "off"/"closed", "24/7", and a later rule replacing an
 * earlier one for its days. Public and school holiday rules ("PH off") are left out, so a holiday reads as a usual day.
 * Anything else (months, dates, week numbers, sunrise…) makes the hours unreadable, and the caller says them as written.
 */
object OpeningHours {
    /**
     * Whether a place is open at a time, and when that changes.
     *
     * @param open True when it is open.
     * @param change When it next closes (if open) or opens (if closed); null when it never does (24/7, or closed all week).
     */
    data class Status(val open: Boolean, val change: LocalDateTime?)

    /**
     * Returns whether [hours] say a place is open at [at].
     *
     * @param hours OpenStreetMap's `opening_hours`, e.g. "Mo-Sa 09:00-17:30; Su off".
     * @return The status; null when the hours can't be read.
     */
    fun status(hours: String, at: LocalDateTime): Status? {
        val week = week(hours) ?: return null
        val now = at.hour * 60 + at.minute
        fun spans(d: DayOfWeek) = week[d].orEmpty()
        // Open now: a span today, or yesterday's running past midnight.
        val today = spans(at.dayOfWeek).firstOrNull { now >= it.first && now < it.last }?.let { at.toLocalDate().atStartOfDay().plusMinutes(it.last.toLong()) }
        val carried = spans(at.dayOfWeek.minus(1)).firstOrNull { it.last > DAY && now + DAY >= it.first && now + DAY < it.last }
            ?.let { at.toLocalDate().minusDays(1).atStartOfDay().plusMinutes(it.last.toLong()) }
        val closes = listOfNotNull(today, carried).maxOrNull()
        if (closes != null) return Status(true, extend(week, closes))
        // Closed: the next span that starts after now, within a week.
        for (ahead in 0..7) {
            val day = at.toLocalDate().plusDays(ahead.toLong())
            spans(day.dayOfWeek).map { it.first }.sorted().firstOrNull { ahead > 0 || it > now }?.let { return Status(false, day.atStartOfDay().plusMinutes(it.toLong())) }
        }
        return Status(false, null)
    }

    /**
     * Returns a short sentence for [status] at [at]: "open now, until 18:00", "closed now; it opens at 09:00 tomorrow",
     * "open now, all day and night".
     */
    fun say(status: Status, at: LocalDateTime): String {
        val c = status.change
        return when {
            status.open && c == null -> "open now, all day and night"
            status.open -> "open now, until ${time(c!!)}" + if (c.toLocalDate() != at.toLocalDate() && c.hour >= 6) " ${day(c, at)}" else ""
            c == null -> "closed now, and its hours on the map don't say when it opens"
            else -> "closed now; it opens at ${time(c)} ${day(c, at)}"
        }
    }

    /** Returns "Open" or "Closed" for a place's line on a card, now; null when [hours] are missing or can't be read. */
    fun openNow(hours: String?): String? =
        hours?.let { status(it, LocalDateTime.now()) }?.let { if (it.open) "Open" else "Closed" }

    // ---- reading the hours ----

    private const val DAY = 24 * 60
    private val DAYS = listOf("mo", "tu", "we", "th", "fr", "sa", "su")
    private val TIME = Regex("^(\\d{1,2}):(\\d{2})$")
    private val SPAN = Regex("^(\\d{1,2}:\\d{2})-(\\d{1,2}:\\d{2})\\+?$|^(\\d{1,2}:\\d{2})\\+$")
    private val DAY_PART = Regex("^(?:mo|tu|we|th|fr|sa|su)(?:-(?:mo|tu|we|th|fr|sa|su))?(?:,(?:mo|tu|we|th|fr|sa|su)(?:-(?:mo|tu|we|th|fr|sa|su))?)*$")

    // Each day's open spans in minutes from that day's midnight; an end past 1440 runs into the next day. Null when
    // something in the hours isn't one of the forms read here.
    internal fun week(hours: String): Map<DayOfWeek, List<IntRange>>? {
        val text = hours.trim().lowercase(Locale.ROOT).replace("||", ";")
        if (text.isEmpty()) return null
        val week = DayOfWeek.entries.associateWith { emptyList<IntRange>() }.toMutableMap()
        if (text == "24/7") return DayOfWeek.entries.associateWith { listOf(0..DAY) }
        for (raw in text.split(';').map { it.trim() }.filter { it.isNotEmpty() }) {
            // Holiday rules can't be told from the date alone: left out.
            if (Regex("^(?:ph|sh)\\b").containsMatchIn(raw)) continue
            var rule = raw.replace(Regex("\\s*,\\s*"), ",").replace(Regex("\\s*-\\s*"), "-")
            // "Mo-Fr,PH 09:00-17:00": the holiday part goes, the days stay.
            rule = rule.replace(Regex(",(?:ph|sh)\\b"), "").replace(Regex("\\b(?:ph|sh),"), "")
            val parts = rule.split(' ').filter { it.isNotEmpty() }
            val days: List<DayOfWeek>
            val rest: List<String>
            if (parts.isNotEmpty() && DAY_PART.matches(parts[0])) { days = days(parts[0]); rest = parts.drop(1) }
            else { days = DayOfWeek.entries; rest = parts }
            val spans: List<IntRange> = when {
                rest.isEmpty() -> listOf(0..DAY)
                rest.size == 1 && rest[0] in setOf("off", "closed") -> emptyList()
                rest.size == 1 && rest[0] == "24/7" -> listOf(0..DAY)
                rest.size == 1 -> rest[0].split(',').map { span(it) ?: return null }
                else -> return null
            }
            days.forEach { week[it] = spans }
        }
        return week
    }

    private fun days(s: String): List<DayOfWeek> = s.split(',').flatMap { part ->
        val (a, b) = part.split('-').let { it[0] to (it.getOrNull(1) ?: it[0]) }
        val i = DAYS.indexOf(a); val j = DAYS.indexOf(b)
        // "Fr-Mo" wraps round the weekend.
        (if (j >= i) (i..j).toList() else (i..6).toList() + (0..j).toList()).map { DayOfWeek.of(it + 1) }
    }

    private fun span(s: String): IntRange? {
        val m = SPAN.matchEntire(s) ?: return null
        val start = minutes(m.groupValues[1].ifEmpty { m.groupValues[3] }) ?: return null
        // "18:00+": open from then with no end given; taken as until midnight.
        val endText = m.groupValues[2]
        var end = if (endText.isEmpty()) DAY else minutes(endText) ?: return null
        if (end <= start) end += DAY
        return start..end
    }

    private fun minutes(s: String): Int? = TIME.matchEntire(s)?.let { (it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt()).takeIf { m -> m <= DAY } }

    // A span that ends at midnight just as the next day's starts at midnight runs on; null when it never closes ("24/7").
    private fun extend(week: Map<DayOfWeek, List<IntRange>>, closes: LocalDateTime): LocalDateTime? {
        var c = closes
        repeat(8) {
            if (c.hour != 0 || c.minute != 0) return c
            val next = week[c.dayOfWeek].orEmpty().firstOrNull { it.first == 0 } ?: return c
            c = c.toLocalDate().atStartOfDay().plusMinutes(next.last.toLong())
        }
        return null
    }

    private fun time(t: LocalDateTime) = "%02d:%02d".format(t.hour, t.minute)

    private fun day(t: LocalDateTime, at: LocalDateTime): String = when (t.toLocalDate()) {
        at.toLocalDate() -> "today"
        at.toLocalDate().plusDays(1) -> "tomorrow"
        else -> "on " + t.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.UK)
    }
}
