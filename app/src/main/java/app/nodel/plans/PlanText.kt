package app.nodel.plans

import app.nodel.core.time.SpokenTime
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/**
 * The plans and promises in a note's words, found by rule: each sentence that names a time ("on the 29th", "Saturday
 * 14th at 11", "sunday the thirteenth of december", "by the thirtieth", "the end of October", "next week") or a promise
 * ("I promised I'd send it", "I said I'd design the invitations", "made me promise", "he says he'll pay me back"), with
 * the time read against the note's own date. What each one *is* (an event, the user's promise, someone's promise to
 * the user, a deadline) is d1's choice ([PlansGraph]); this only finds and reads. Pure, so it is unit-tested.
 *
 * Nodel's reminder dates ([app.nodel.core.time.DateResolver]) always look forward from now, so a note's "by 6 November"
 * written in October came out a year late, and "Saturday 14th" the next Saturday; these are read from the note's day.
 * Limits: English, one date per phrase; a date without a year is the one nearest the note (a month or more before it
 * is next year's); "this week" is its Sunday.
 */
object PlanText {
    /**
     * One plan or promise in a note.
     *
     * @property sentence The sentence it is in, as written.
     * @property on The day it is on or due by; null for a promise without a time ("I said I'd design the invitations").
     * @property at The time of day, when the note gives one ("at 11", "2:40pm").
     * @property said The words that gave the time, e.g. "Saturday 14th at 11"; null without one.
     * @property month True when only a month is known ("in January"): [on] is its first day.
     * @property promise True when the sentence has promise words.
     */
    data class Item(val sentence: String, val on: LocalDate?, val at: LocalTime?, val said: String?, val month: Boolean, val promise: Boolean)

    private val MONTHS = Month.entries.associateBy { it.name.lowercase() } + Month.entries.associateBy { it.name.lowercase().take(3) }
    private val WEEKDAYS = DayOfWeek.entries.associateBy { it.name.lowercase() }
    private val ORDINALS = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth", "eleventh",
        "twelfth", "thirteenth", "fourteenth", "fifteenth", "sixteenth", "seventeenth", "eighteenth", "nineteenth", "twentieth")
        .withIndex().associate { (i, w) -> w to i + 1 } +
        (1..9).associate { "twenty-${listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth")[it - 1]}" to 20 + it } +
        (1..9).associate { "twenty ${listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth")[it - 1]}" to 20 + it } +
        mapOf("thirtieth" to 30, "thirty-first" to 31, "thirty first" to 31)

    private val MONTH = "(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)"
    private val WEEKDAY = "(monday|tuesday|wednesday|thursday|friday|saturday|sunday)"
    private val ORD = "(" + ORDINALS.keys.sortedByDescending { it.length }.joinToString("|") + ")"
    private val DAY = "(\\d{1,2})(?:st|nd|rd|th)?"

    // In order: a day and a month ("26 November", "the thirteenth of december", "Tuesday 19 January 2027"), a month and
    // a day ("November 26"), a day alone ("the 29th", "Saturday 14th", "the thirtieth"), the end of a month, a
    // weekday, a week, a month alone, today and tomorrow.
    private val DAY_MONTH = Regex("\\b(?:$WEEKDAY,? )?(?:the )?(?:$DAY|$ORD)(?: of)? $MONTH\\b(?:,? (\\d{4}))?")
    private val MONTH_DAY = Regex("\\b$MONTH (\\d{1,2})(?:st|nd|rd|th)?\\b(?:,? (\\d{4}))?")
    private val DAY_ALONE = Regex("\\b(?:$WEEKDAY )?the (?:(\\d{1,2})(?:st|nd|rd|th)|$ORD)\\b|\\b$WEEKDAY (\\d{1,2})(?:st|nd|rd|th)\\b")
    private val MONTH_END = Regex("\\b(?:the )?end of $MONTH\\b")
    private val ON_WEEKDAY = Regex("\\b(last |next |this )?$WEEKDAY\\b(?: (night|morning|afternoon|evening))?")
    private val WEEK = Regex("\\b(this|next) week\\b")
    private val IN_MONTH = Regex("\\b(?:in|from|by|until|before) $MONTH\\b")
    private val NEAR = Regex("\\b(today|tonight|tomorrow|yesterday|last night)\\b")
    private val TIME = Regex("\\b(?:at )?(\\d{1,2})(?::(\\d{2}))? ?(am|pm)\\b|\\b(\\d{1,2}):(\\d{2})\\b|\\bat (\\d{1,2})\\b(?![:\\d]| ?(?:am|pm))")
    // Past words before a day alone: "it was due on the 14th" is the 14th before the note, not after it.
    private val PAST = Regex("\\b(?:was|were|had|last|ago|did|went|got)\\b")

    private val PROMISE = Regex("\\b(?:i promised|promised (?:\\w+ )?(?:i'd|i would|to)|i said i'd|i said i would|said yes to|i'll|i will|" +
        "i agreed|agreed to|made me promise|i won't|i need to|you need to|i have to|i've got to|need to|(?:he|she|they)'ll|(?:he|she|they) will|" +
        "will pay|says (?:he|she|they)'ll|asked me to|i owe|told (?:\\w+ )?(?:i'd|i would))\\b")
    private val SENTENCE = Regex("(?<!\\b(?:Dr|Mr|Mrs|Ms|Miss|Prof|[A-Z]))(?<=[.!?])\\s+|\\n+")

    /** True when [low] (lower case) has promise words: "I promised", "I'll", "need to", "he says he'll". */
    fun hasPromise(low: String): Boolean = PROMISE.containsMatchIn(low)

    /**
     * The plans and promises in [text], a note written on [written].
     *
     * @return One item per time named (two in "send carol the money by the thirtieth and get the invitations done this
     *   week"), and one for a promise that names no time; in the order written. Empty when there is neither.
     */
    fun items(text: String, written: LocalDate): List<Item> = text.split(SENTENCE).map { it.trim() }.filter { it.isNotEmpty() }.flatMap { s ->
        val low = s.lowercase().replace('’', '\'')
        val promise = PROMISE.containsMatchIn(low)
        val dates = dates(low, written)
        when {
            dates.isNotEmpty() -> dates.map { (on, said, month) -> Item(s, on, time(said, low), said, month, promise) }
            promise -> listOf(Item(s, null, null, null, false, true))
            else -> emptyList()
        }
    }

    /** Each time named in [low] (lower case), read against [written]: the day, the words, and whether only a month is known. */
    internal fun dates(low: String, written: LocalDate): List<Triple<LocalDate, String, Boolean>> {
        val out = mutableListOf<Triple<LocalDate, String, Boolean>>()
        val taken = mutableListOf<IntRange>()
        fun free(r: IntRange) = taken.none { it.first <= r.last && r.first <= it.last }
        fun add(r: IntRange, on: LocalDate?, month: Boolean = false) {
            if (on == null || !free(r)) return
            taken += r; out += Triple(on, low.substring(r).trim(), month)
        }
        for (m in DAY_MONTH.findAll(low)) {
            val day = m.groupValues[2].toIntOrNull() ?: ORDINALS[m.groupValues[3]] ?: continue
            add(m.range, dayMonth(day, MONTHS[m.groupValues[4]] ?: continue, m.groupValues[5].toIntOrNull(), written))
        }
        for (m in MONTH_DAY.findAll(low)) add(m.range, dayMonth(m.groupValues[2].toInt(), MONTHS[m.groupValues[1]] ?: continue, m.groupValues[3].toIntOrNull(), written))
        for (m in MONTH_END.findAll(low)) MONTHS[m.groupValues[1]]?.let { mo -> add(m.range, dayMonth(1, mo, null, written)?.with(TemporalAdjusters.lastDayOfMonth())) }
        for (m in DAY_ALONE.findAll(low)) {
            val day = m.groupValues[2].toIntOrNull() ?: ORDINALS[m.groupValues[3]] ?: m.groupValues[5].toIntOrNull() ?: continue
            add(m.range, dayAlone(day, PAST.containsMatchIn(low.substring(0, m.range.first)), written))
        }
        for (m in ON_WEEKDAY.findAll(low)) {
            val wd = WEEKDAYS[m.groupValues[2]] ?: continue
            val on = when (m.groupValues[1].trim()) {
                "last" -> written.with(TemporalAdjusters.previous(wd))
                "next" -> written.with(TemporalAdjusters.next(wd)).let { if (it.minusDays(7) > written) it else it.plusWeeks(1).takeIf { _ -> written.dayOfWeek >= wd } ?: it }
                // "Sunday lunch at Pri's" written on a Sunday is that day.
                else -> if (wd == written.dayOfWeek) written else written.with(TemporalAdjusters.next(wd))
            }
            add(m.range, on)
        }
        // A week ends on its Sunday; said on a Sunday, "this week" is the week ahead.
        val sunday = if (written.dayOfWeek == DayOfWeek.SUNDAY) written.plusWeeks(1) else written.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        for (m in WEEK.findAll(low)) add(m.range, if (m.groupValues[1] == "this") sunday else sunday.plusWeeks(1))
        for (m in IN_MONTH.findAll(low)) MONTHS[m.groupValues[1]]?.let { mo -> add(m.range, dayMonth(1, mo, null, written), month = true) }
        for (m in NEAR.findAll(low)) add(m.range, when (m.groupValues[1]) {
            "tomorrow" -> written.plusDays(1); "yesterday", "last night" -> written.minusDays(1); else -> written
        })
        return out.sortedBy { low.indexOf(it.second) }
    }

    // A day of a month without a year: the one nearest the note (a month or more before the note is next year's).
    private fun dayMonth(day: Int, month: Month, year: Int?, written: LocalDate): LocalDate? {
        if (year != null) return runCatching { LocalDate.of(year, month, day) }.getOrNull()
        val same = runCatching { LocalDate.of(written.year, month, day) }.getOrNull() ?: return null
        return if (same < written.minusMonths(1)) same.plusYears(1) else same
    }

    // A day of the month alone ("the 29th"): the next one from the note, or the last one before it after past words.
    private fun dayAlone(day: Int, past: Boolean, written: LocalDate): LocalDate? {
        if (day !in 1..31) return null
        var ym = YearMonth.from(written)
        repeat(3) {
            val d = if (day <= ym.lengthOfMonth()) ym.atDay(day) else null
            if (d != null && (if (past) d <= written else d >= written)) return d
            ym = if (past) ym.minusMonths(1) else ym.plusMonths(1)
        }
        return null
    }

    // The time of day near [said] in [low]: "at 11", "2:40pm", "10:40", "at seven", "10.30"; "Sunday night" gives none.
    private fun time(said: String, low0: String): LocalTime? {
        val low = SpokenTime.digits(low0)   // a day phrase has no time in it, so [said] is still there
        val near = low.substring(maxOf(0, low.indexOf(said)), minOf(low.length, low.indexOf(said) + said.length + 14))
        val m = TIME.find(near) ?: return null
        val (h, min) = when {
            m.groupValues[1].isNotEmpty() -> m.groupValues[1].toInt().let { hh ->
                val pm = m.groupValues[3] == "pm"
                (if (pm && hh < 12) hh + 12 else if (!pm && hh == 12) 0 else hh) to (m.groupValues[2].toIntOrNull() ?: 0)
            }
            m.groupValues[4].isNotEmpty() -> m.groupValues[4].toInt() to m.groupValues[5].toInt()
            // "at 6" without am or pm: 1 to 7 is the evening, as people say it.
            else -> m.groupValues[6].toInt().let { hh -> (if (hh in 1..7) hh + 12 else hh) to 0 }
        }
        return runCatching { LocalTime.of(h, min) }.getOrNull()
    }
}
