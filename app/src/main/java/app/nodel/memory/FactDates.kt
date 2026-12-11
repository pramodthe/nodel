package app.nodel.memory

import java.time.LocalDate

/**
 * The day a fact's own sentence says it starts, by rule: "From 9 January my address will be Flat 2, 14 Marlow Terrace"
 * is true from 9 January, not from the day it was written. relate-memory keeps it as the fact's start (`valid_from`), and
 * a fact that hasn't started isn't current.
 */
object FactDates {
    /**
     * Returns the start [sentence] gives ("from 9 January", "starting 3 March 2027", "as of January", "since 12 May"),
     * read against the day it was [written]: without a year, "since" is the latest such day not after it, the others the
     * first such day not before it ("From 9 January", written 20 November 2026, is 9 January 2027). Null when the sentence
     * gives no start, or gives the day it was written.
     */
    fun start(sentence: String, written: LocalDate): LocalDate? {
        val t = sentence.lowercase().replace('’', '\'')
        val months = MONTHS.joinToString("|")
        val m = Regex("\\b(from|starting|as of|beginning|since) (?:the )?(?:(?:mon|tues|wednes|thurs|fri|satur|sun)day,? )?(\\d{1,2})(?:st|nd|rd|th)?(?: of)? ($months)(?:,? (\\d{4}))?\\b").find(t)
            ?.let { Triple(it.groupValues[1], LocalDateParts(it.groupValues[3], it.groupValues[2].toInt()), it.groupValues[4]) }
            ?: Regex("\\b(from|starting|as of|beginning|since) ($months) (\\d{1,2})(?:st|nd|rd|th)?(?:,? (\\d{4}))?\\b").find(t)
                ?.let { Triple(it.groupValues[1], LocalDateParts(it.groupValues[2], it.groupValues[3].toInt()), it.groupValues[4]) }
            ?: Regex("\\b(from|starting|as of|beginning|since) ($months)(?: (\\d{4}))?\\b").find(t)
                ?.let { Triple(it.groupValues[1], LocalDateParts(it.groupValues[2], 1), it.groupValues[3]) }
            ?: return null
        val (word, parts, year) = m
        val month = MONTHS.indexOf(parts.month) + 1
        val day = runCatching {
            year.toIntOrNull()?.let { LocalDate.of(it, month, parts.day) } ?: LocalDate.of(written.year, month, parts.day).let { d ->
                if (word == "since") { if (d.isAfter(written)) d.minusYears(1) else d } else { if (d.isBefore(written)) d.plusYears(1) else d }
            }
        }.getOrNull() ?: return null
        return day.takeIf { it != written }
    }

    private data class LocalDateParts(val month: String, val day: Int)

    private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october",
        "november", "december")
}
