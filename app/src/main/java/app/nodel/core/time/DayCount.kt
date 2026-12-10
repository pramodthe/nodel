package app.nodel.core.time

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Questions about days, worked out from the phone's calendar: no model. "How many days until Christmas?", "How many
 * days since New Year's Day?", "What day of the week is 25 December?", "When is Easter?", "What's the date tomorrow?".
 * LFM3 got most of these wrong (47 days from 10 December to New Year's Day; Christmas 2026 "a Thursday"):
 * bench/results/agent/day-count.md. Only days everyone shares are answered (public days, dates, weekdays, today,
 * tomorrow, yesterday), and only when the whole phrase is one: "until my birthday" or "when is book club" is the
 * user's own, for memory. "Next Friday" is the next Friday to come, as reminders read it; every answer names the date.
 */
object DayCount {
    /** True when [text] is a question this answers; the router sends it to the general agent, which answers here. */
    fun asks(text: String): Boolean = parse(clean(text)) != null

    /**
     * The answer to [text] on [today].
     *
     * @param text E.g. "How many days until Christmas?".
     * @param today The phone's date, e.g. 10 December 2026.
     * @return E.g. "There are 15 days until Christmas Day, Friday 25 December."; null when [text] isn't a question
     *   about days this answers.
     */
    fun answer(text: String, today: LocalDate): String? {
        val q = parse(clean(text)) ?: return null
        val day = resolve(q.phrase, today, q.past, q.year)
            // "Today", "Tomorrow", "Yesterday" name a day in "Tomorrow is Friday", not in "Tomorrow is tomorrow".
            ?.let { if (q.kind != Kind.WHICH_DAY && it.name in RELATIVE) it.copy(name = null) else it } ?: return null
        val date = format(day.date, today)
        val n = ChronoUnit.DAYS.between(today, day.date)
        return when (q.kind) {
            Kind.UNTIL, Kind.SINCE -> when {
                n == 0L -> "${day.name ?: "That"} is today, $date."
                n == 1L && q.kind == Kind.UNTIL -> "${day.name ?: "That"} is tomorrow, $date."
                n == -1L && q.kind == Kind.SINCE -> "${day.name ?: "That"} was yesterday, $date."
                n > 0 -> "There are ${amount(n, q.weeks)} until ${day.name?.let { "$it, $date" } ?: date}."
                else -> "${day.name?.let { "$it, $date," } ?: date} was ${amount(-n, q.weeks)} ago."
            }
            Kind.WHICH_DAY -> {
                val verb = if (n < 0) "was" else "is"
                // "Christmas Day is Friday 25 December."; a date has no name: "25 December is a Friday."
                day.name?.let { "$it $verb $date." }
                    ?: "${format(day.date, today, weekday = false)} $verb a ${day.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.UK)}."
            }
        }
    }

    // ---------------------------------------------------------------- the question

    private enum class Kind { UNTIL, SINCE, WHICH_DAY }

    /**
     * @param past The day asked about is behind ("since", "was").
     * @param year -1, 0 or 1 for "last year", "this year", "next year"; null when not said.
     */
    private data class Question(val kind: Kind, val phrase: String, val weeks: Boolean, val past: Boolean, val year: Int?)

    private const val Q = "(?:hey |ok |okay |hi )?(?:nodel,? )?(?:please )?(?:can you |could you )?(?:tell me )?"
    private const val YEAR = "(?: (this|next|last) year)?"
    private val UNTIL = Regex("^$Q(?:how many (days|weeks|sleeps)(?: (?:are there|is it|are left|left|to go|remaining))?|how long(?: is it| is there| left)?) " +
        "(?:until|till|til|to|before) (.+?)$YEAR(?: left| to go)?$")
    private val SINCE = Regex("^$Q(?:how many (days|weeks)(?: (?:has it been|have passed|is it|has it))?|how long(?: has it been| is it)?) since (.+?)$YEAR$")
    private val AGO = Regex("^$Q(?:how many (days|weeks) ago (?:was|is)|how long ago was) (.+?)$YEAR$")
    private val WHICH = Regex("^$Q(?:what|which) day(?: of the week)? (is|was|will|does|did) (?:it )?(?:on )?(.+?)(?: be| fall on| fall| land on| on)?$YEAR$")
    private val DATE_OF = Regex("^$Q(?:what(?:'s| is| was) the date|what date (?:is|was)|when is|when's|when was) (.+?)$YEAR$")
    private val NAMED_DATE = Regex("^$Q(?:what(?:'s| is| was) )?(tomorrow|yesterday|today)'s date$")

    private fun clean(text: String) = text.lowercase().replace('’', '\'').trim().trimEnd('?', '.', '!').replace(Regex("\\s+"), " ").trim()

    private fun year(s: String?) = when (s) { "this" -> 0; "next" -> 1; "last" -> -1; else -> null }

    private fun parse(t: String): Question? {
        UNTIL.matchEntire(t)?.let { m -> return Question(Kind.UNTIL, m.groupValues[2], m.groupValues[1] == "weeks", false, year(m.groupValues[3])).takeIf(::known) }
        SINCE.matchEntire(t)?.let { m -> return Question(Kind.SINCE, m.groupValues[2], m.groupValues[1] == "weeks", true, year(m.groupValues[3])).takeIf(::known) }
        AGO.matchEntire(t)?.let { m -> return Question(Kind.SINCE, m.groupValues[2], m.groupValues[1] == "weeks", true, year(m.groupValues[3])).takeIf(::known) }
        WHICH.matchEntire(t)?.let { m ->
            return Question(Kind.WHICH_DAY, m.groupValues[2], false, m.groupValues[1] in setOf("was", "did"), year(m.groupValues[3])).takeIf(::known)
        }
        DATE_OF.matchEntire(t)?.let { m -> return Question(Kind.WHICH_DAY, m.groupValues[1], false, t.contains(" was"), year(m.groupValues[2])).takeIf(::known) }
        NAMED_DATE.matchEntire(t)?.let { m -> return Question(Kind.WHICH_DAY, m.groupValues[1], false, false, null) }
        return null
    }

    // A phrase this can read, whatever today is.
    private fun known(q: Question) = resolve(q.phrase, LocalDate.of(2026, 1, 1), q.past, q.year) != null

    // ---------------------------------------------------------------- the day

    /** A day: its name when it has one ("Christmas Day", "Tomorrow", "Next Friday"), and its date. */
    private data class Day(val name: String?, val date: LocalDate)

    /** Days everyone shares, by what people call them, with their name and their date in a year. */
    private val NAMED: List<Triple<Regex, String, (Int) -> LocalDate>> = listOf(
        Triple(Regex("christmas eve"), "Christmas Eve") { y -> LocalDate.of(y, 12, 24) },
        Triple(Regex("christmas(?: day)?|xmas(?: day)?"), "Christmas Day") { y -> LocalDate.of(y, 12, 25) },
        Triple(Regex("boxing day"), "Boxing Day") { y -> LocalDate.of(y, 12, 26) },
        Triple(Regex("new year'?s eve|nye"), "New Year's Eve") { y -> LocalDate.of(y, 12, 31) },
        Triple(Regex("(?:the )?new year(?:'?s)?(?: day)?"), "New Year's Day") { y -> LocalDate.of(y, 1, 1) },
        Triple(Regex("halloween"), "Halloween") { y -> LocalDate.of(y, 10, 31) },
        Triple(Regex("valentine'?s(?: day)?|valentines day"), "Valentine's Day") { y -> LocalDate.of(y, 2, 14) },
        Triple(Regex("easter(?: sunday)?"), "Easter Sunday") { y -> easter(y) },
        Triple(Regex("good friday"), "Good Friday") { y -> easter(y).minusDays(2) },
        Triple(Regex("easter monday"), "Easter Monday") { y -> easter(y).plusDays(1) },
        Triple(Regex("bonfire night|guy fawkes(?: night| day)?"), "Bonfire Night") { y -> LocalDate.of(y, 11, 5) },
        Triple(Regex("(?:st\\.?|saint) patrick'?s day"), "St Patrick's Day") { y -> LocalDate.of(y, 3, 17) },
        Triple(Regex("april fools?'?(?: day)?|april fool'?s day"), "April Fools' Day") { y -> LocalDate.of(y, 4, 1) },
    )

    private val RELATIVE = setOf("Today", "Tomorrow", "Yesterday")
    private val WEEKDAYS = DayOfWeek.entries.associateBy { it.name.lowercase() }
    private val MONTHS = Month.entries.associateBy { it.name.lowercase() } + Month.entries.associateBy { it.name.lowercase().take(3) } +
        mapOf("sept" to Month.SEPTEMBER)
    private val DAY_MONTH = Regex("(\\d{1,2})(?:st|nd|rd|th)?(?: of)? ([a-z]+)(?:,? (\\d{4}))?")
    private val MONTH_DAY = Regex("([a-z]+) (\\d{1,2})(?:st|nd|rd|th)?(?:,? (\\d{4}))?")
    private val WEEKDAY = Regex("(?:(this|next|last|on) )?([a-z]+)")

    /**
     * The day [phrase] names, seen from [today]: the next one to come, or with [past] the last one gone; [year] picks
     * this, next or last year's. Null when the phrase isn't a day everyone shares.
     */
    private fun resolve(phrase: String, today: LocalDate, past: Boolean, year: Int?): Day? {
        val p = phrase.trim().removePrefix("the ").trim()
        when (p) {
            "today" -> return Day("Today", today)
            "tomorrow" -> return Day("Tomorrow", today.plusDays(1))
            "yesterday" -> return Day("Yesterday", today.minusDays(1))
        }
        NAMED.firstOrNull { it.first.matches(p) }?.let { (_, name, on) -> return Day(name, pick(today, past, year, on)) }
        dayMonth(p)?.let { (md, y) ->
            val on = { yy: Int -> runCatching { md.atYear(yy) }.getOrNull() ?: LocalDate.of(yy, md.month, 28) }
            return Day(null, if (y != null) on(y) else pick(today, past, year, on))
        }
        WEEKDAY.matchEntire(p)?.let { m ->
            val dow = WEEKDAYS[m.groupValues[2]] ?: return null
            if (year != null) return null
            val which = m.groupValues[1]
            val date = when {
                which == "last" || (past && which != "next" && which != "this") -> today.with(TemporalAdjusters.previous(dow))
                which == "next" -> today.with(TemporalAdjusters.next(dow))
                else -> today.with(TemporalAdjusters.nextOrSame(dow))
            }
            val name = (if (which.isEmpty() || which == "on") "" else "$which ") + dow.getDisplayName(TextStyle.FULL, Locale.UK)
            return Day(name.replaceFirstChar { it.uppercase() }, date)
        }
        return null
    }

    // A day of the year in the right year: the one said, else the next to come (or the last gone).
    private fun pick(today: LocalDate, past: Boolean, year: Int?, on: (Int) -> LocalDate): LocalDate {
        if (year != null) return on(today.year + year)
        val thisYear = on(today.year)
        return when {
            past -> if (thisYear.isAfter(today)) on(today.year - 1) else thisYear
            else -> if (thisYear.isBefore(today)) on(today.year + 1) else thisYear
        }
    }

    private fun dayMonth(p: String): Pair<MonthDay, Int?>? {
        DAY_MONTH.matchEntire(p)?.let { m ->
            val month = MONTHS[m.groupValues[2]] ?: return null
            return monthDay(month, m.groupValues[1].toInt())?.let { it to m.groupValues[3].toIntOrNull() }
        }
        MONTH_DAY.matchEntire(p)?.let { m ->
            val month = MONTHS[m.groupValues[1]] ?: return null
            return monthDay(month, m.groupValues[2].toInt())?.let { it to m.groupValues[3].toIntOrNull() }
        }
        return null
    }

    private fun monthDay(month: Month, day: Int) = runCatching { MonthDay.of(month, day) }.getOrNull()

    /** Easter Sunday in [year] (the Gregorian calendar's rule, as Western churches keep it). */
    internal fun easter(year: Int): LocalDate {
        val a = year % 19; val b = year / 100; val c = year % 100; val d = b / 4; val e = b % 4
        val f = (b + 8) / 25; val g = (b - f + 1) / 3; val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4; val k = c % 4; val l = (32 + 2 * e + 2 * i - h - k) % 7; val m = (a + 11 * h + 22 * l) / 451
        val n = h + l - 7 * m + 114
        return LocalDate.of(year, n / 31, n % 31 + 1)
    }

    // ---------------------------------------------------------------- the answer

    // "Friday 25 December" (or "25 December" without the weekday), with the year when it isn't this year's.
    private fun format(d: LocalDate, today: LocalDate, weekday: Boolean = true) =
        d.format(DateTimeFormatter.ofPattern((if (weekday) "EEEE " else "") + (if (d.year == today.year) "d MMMM" else "d MMMM yyyy"), Locale.UK))

    // "15 days", "2 weeks and 1 day", "1 week".
    private fun amount(n: Long, weeks: Boolean): String {
        fun unit(k: Long, word: String) = "$k $word${if (k == 1L) "" else "s"}"
        if (!weeks || n < 7) return unit(n, "day")
        val w = n / 7; val r = n % 7
        return if (r == 0L) unit(w, "week") else "${unit(w, "week")} and ${unit(r, "day")}"
    }
}
