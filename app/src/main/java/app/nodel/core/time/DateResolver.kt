package app.nodel.core.time

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.temporal.TemporalAdjusters

/**
 * Deterministic resolution of human date/time expressions in the device's local time (* "dates resolved locally"). The model passes the phrase through as written; it never computes dates.
 */
object DateResolver {

    data class Resolved(val at: LocalDateTime, val hadTime: Boolean)

    private val WEEKDAYS = DayOfWeek.entries.associateBy { it.name.lowercase() } +
        mapOf("mon" to DayOfWeek.MONDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY, "wed" to DayOfWeek.WEDNESDAY,
            "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY, "fri" to DayOfWeek.FRIDAY,
            "sat" to DayOfWeek.SATURDAY, "sun" to DayOfWeek.SUNDAY)
    private val MONTHS = Month.entries.associateBy { it.name.lowercase() } + Month.entries.associateBy { it.name.lowercase().take(3) }
    private val DEFAULT_TIME = LocalTime.of(9, 0)

    /**
     * A printed date → ISO (receipts, B6). UK day-first: 30/10/2026, 12-10-2026, 15.11.2026, 14 Aug 2026, 2026-11-03.
     * The model copies the date as printed; the phone normalises it deterministically.
     */
    fun normalizeDate(printed: String?): String? {
        if (printed.isNullOrBlank()) return null
        val p = printed.lowercase().trim()
        isoDate(p)?.let { return it.toString() }
        Regex("\\b(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{2,4})\\b").find(p)?.let { m ->
            val (d, mo, y) = m.destructured
            val year = y.toInt().let { if (it < 100) 2000 + it else it }
            return runCatching { LocalDate.of(year, mo.toInt(), d.toInt()) }.getOrNull()?.toString()
        }
        Regex("\\b(\\d{1,2})(?:st|nd|rd|th)? ([a-z]{3,9}) (\\d{4})\\b").find(p)?.let { m ->
            val month = MONTHS[m.groupValues[2]] ?: return null
            return runCatching { LocalDate.of(m.groupValues[3].toInt(), month, m.groupValues[1].toInt()) }.getOrNull()?.toString()
        }
        Regex("\\b([a-z]{3,9}) (\\d{1,2})(?:st|nd|rd|th)?,? (\\d{4})\\b").find(p)?.let { m ->
            val month = MONTHS[m.groupValues[1]] ?: return null
            return runCatching { LocalDate.of(m.groupValues[3].toInt(), month, m.groupValues[2].toInt()) }.getOrNull()?.toString()
        }
        return null
    }

    /** Returns null when nothing date-like is found. Results are always in the future relative to [now]. */
    fun resolve(phrase: String?, now: LocalDateTime = LocalDateTime.now()): Resolved? {
        if (phrase.isNullOrBlank()) return null
        // Spoken times first ("at ten", "10.30"), before the dots go.
        val p = SpokenTime.digits(phrase.lowercase()).replace(Regex("[,.]"), " ").replace(Regex("\\s+"), " ").trim()
        // Bare hour without am/pm: 1–7 means afternoon/evening ("call at 6" → 18:00).
        val time = parseTime(p)?.let { t ->
            if (!Regex("(?:\\b|(?<=\\d))(am|pm|a m|p m)\\b|\\d{1,2}:\\d{2}|noon|midnight").containsMatchIn(p) && t.hour in 1..7) t.plusHours(12) else t
        }
        val today = now.toLocalDate()

        val date: LocalDate? = when {
            Regex("\\b(today|tonight|this evening|this afternoon|this morning)\\b").containsMatchIn(p) -> today
            Regex("\\btomorrow\\b").containsMatchIn(p) -> today.plusDays(1)
            Regex("\\bday after tomorrow\\b").containsMatchIn(p) -> today.plusDays(2)
            Regex("\\bnext week\\b").containsMatchIn(p) -> today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            Regex("\\bin (\\d+) days?\\b").find(p) != null -> today.plusDays(Regex("\\bin (\\d+) days?\\b").find(p)!!.groupValues[1].toLong())
            Regex("\\bin (\\d+) weeks?\\b").find(p) != null -> today.plusWeeks(Regex("\\bin (\\d+) weeks?\\b").find(p)!!.groupValues[1].toLong())
            else -> isoDate(p) ?: dayMonth(p, today) ?: weekday(p, today, time, now) ?: ordinalOnly(p, today)
        }
        if (date == null && time == null) return null
        val d = date ?: today
        val t = time ?: when {
            Regex("\\b(tonight|this evening)\\b").containsMatchIn(p) -> LocalTime.of(19, 0)
            Regex("\\bthis afternoon\\b").containsMatchIn(p) -> LocalTime.of(15, 0)
            else -> DEFAULT_TIME
        }
        var at = LocalDateTime.of(d, t)
        if (!at.isAfter(now)) {
            at = if (date == null) at.plusDays(1) else if (isoDate(p) == null && dayMonth(p, today) != null) at.plusYears(1) else at
        }
        return Resolved(at, time != null)
    }

    private fun parseTime(p: String): LocalTime? {
        if (Regex("\\bnoon|midday\\b").containsMatchIn(p)) return LocalTime.NOON
        if (Regex("\\bmidnight\\b").containsMatchIn(p)) return LocalTime.of(23, 59)
        Regex("\\b(\\d{1,2}):(\\d{2})\\s*(am|pm)?\\b").find(p)?.let { m ->
            var h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
            if (m.groupValues[3] == "pm" && h < 12) h += 12
            if (m.groupValues[3] == "am" && h == 12) h = 0
            if (h in 0..23 && min in 0..59) return LocalTime.of(h, min)
        }
        Regex("\\b(\\d{1,2})\\s*(am|pm)\\b").find(p)?.let { m ->
            var h = m.groupValues[1].toInt()
            if (m.groupValues[2] == "pm" && h < 12) h += 12
            if (m.groupValues[2] == "am" && h == 12) h = 0
            if (h in 0..23) return LocalTime.of(h, 0)
        }
        Regex("\\bat (\\d{1,2})\\b(?!\\s*(st|nd|rd|th))").find(p)?.let { m ->
            val h = m.groupValues[1].toInt(); if (h in 0..23) return LocalTime.of(h, 0)
        }
        return null
    }

    private fun isoDate(p: String) = Regex("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b").find(p)?.let {
        runCatching { LocalDate.of(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }.getOrNull()
    }

    /** "29 November", "november 29th", "the 3rd of december". */
    private fun dayMonth(p: String, today: LocalDate): LocalDate? {
        val m1 = Regex("\\b(\\d{1,2})(?:st|nd|rd|th)?(?: of)? ([a-z]{3,9})\\b").findAll(p).firstOrNull { it.groupValues[2] in MONTHS }
        val m2 = Regex("\\b([a-z]{3,9}) (\\d{1,2})(?:st|nd|rd|th)?\\b").findAll(p).firstOrNull { it.groupValues[1] in MONTHS }
        val (day, month) = when {
            m1 != null -> m1.groupValues[1].toInt() to MONTHS.getValue(m1.groupValues[2])
            m2 != null -> m2.groupValues[2].toInt() to MONTHS.getValue(m2.groupValues[1])
            else -> return null
        }
        val d = runCatching { LocalDate.of(today.year, month, day) }.getOrNull() ?: return null
        return if (d.isBefore(today)) d.plusYears(1) else d
    }

    /** "Thursday", "on friday", "next tuesday" — the next occurrence (today only if the time is still ahead). */
    private fun weekday(p: String, today: LocalDate, time: LocalTime?, now: LocalDateTime): LocalDate? {
        val m = Regex("\\b(next )?([a-z]{3,9})\\b").findAll(p).firstOrNull { it.groupValues[2] in WEEKDAYS } ?: return null
        val dow = WEEKDAYS.getValue(m.groupValues[2])
        val next = m.groupValues[1].isNotEmpty()
        if (!next && today.dayOfWeek == dow && (time ?: DEFAULT_TIME).isAfter(now.toLocalTime())) return today
        // "next Thursday" is treated like "Thursday": the next occurrence (the preview shows the exact date).
        return today.with(TemporalAdjusters.next(dow))
    }

    /** "on the 29th" → that day this month, or next month if passed. */
    private fun ordinalOnly(p: String, today: LocalDate): LocalDate? {
        val m = Regex("\\b(?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)\\b").find(p) ?: return null
        val day = m.groupValues[1].toInt()
        val d = runCatching { today.withDayOfMonth(day) }.getOrNull() ?: return null
        return if (d.isBefore(today)) runCatching { today.plusMonths(1).withDayOfMonth(day) }.getOrNull() else d
    }
}
