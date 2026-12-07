package app.nodel.finance

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * The money in a note's words, found by rule: each amount ("£1,800", "£12.99") with the sentence it is in, an invoice's
 * number ("invoice #017"), a regular payment's period ("a month"), a cancellation, and when something is due ("payment
 * within 14 days", "by 6 November", "on payday, the 28th"). What each amount *is* (bought, lent, owed…) is d1's choice
 * ([FinanceGraph]); this only finds and reads. Pure, so it is unit-tested.
 */
object MoneyText {
    /** One amount in a note: its value, as written, the sentence it is in, and the sentences before and after. */
    data class Amount(val value: Double, val written: String, val sentence: String, val before: String?, val after: String? = null)

    private val AMOUNT = Regex("£\\s?(\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.(\\d{2}))?")
    private val SENTENCE = Regex("(?<=[.!?])\\s+|\\n+")
    private val MONTHS = (1..12).map { java.time.Month.of(it).getDisplayName(TextStyle.FULL, Locale.UK).lowercase() }

    /**
     * Every amount in [text], each once per sentence ("Desk lamp £24.00 … TOTAL £24.00" are two lines, so two amounts;
     * the same value twice in one note is kept once by [FinanceGraph]).
     */
    fun amounts(text: String): List<Amount> {
        val sentences = text.split(SENTENCE).map { it.trim() }.filter { it.isNotEmpty() }
        return sentences.flatMapIndexed { i, s ->
            AMOUNT.findAll(s).map { m ->
                val pounds = m.groupValues[1].replace(",", "").toDouble()
                val pence = m.groupValues[2].takeIf { it.isNotEmpty() }?.toDouble()?.div(100) ?: 0.0
                Amount(pounds + pence, m.value, s, sentences.getOrNull(i - 1), sentences.getOrNull(i + 1))
            }.toList()
        }
    }

    /** The invoice number in [sentence], e.g. "017" for "invoice #017"; null if none. */
    fun invoiceNumber(sentence: String): String? =
        Regex("(?i)\\binvoice\\s*(?:no\\.?|number)?\\s*#?\\s*(\\d{2,6})\\b|#(\\d{2,6})\\b").find(sentence)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

    /** The period of a regular payment in [sentence], e.g. "month" for "£34 a month"; null if it doesn't repeat. */
    fun period(sentence: String): String? =
        Regex("(?i)\\b(?:a|per|each|every|/)\\s*(month|week|year)\\b|\\b(monthly|weekly|yearly|annually)\\b").find(sentence)?.let { m ->
            m.groupValues[1].ifEmpty { m.groupValues[2].removeSuffix("ly").replace("annual", "year") }.lowercase()
        }

    /** True when [text] says something was cancelled ("Cancelled the gym", "I cancelled my subscription"). */
    fun cancelled(text: String): Boolean = Regex("(?i)\\bcancel(?:led|ed|ling)?\\b").containsMatchIn(text)

    /**
     * When something in [sentence] is due, read against the note's date [on]: "payment within 14 days" (14 days after),
     * "by 6 November", "due 31 October", "Due date: 1 December 2026", "due on the 14th", "on payday, the 28th" (the next
     * 28th). Null if it says none.
     */
    fun due(sentence: String, on: LocalDate): LocalDate? {
        val s = sentence.lowercase()
        Regex("within (\\d{1,3}) days").find(s)?.let { return on.plusDays(it.groupValues[1].toLong()) }
        val month = MONTHS.joinToString("|")
        Regex("(?:by|due|on|until)(?: date)?:?(?: on)?(?: the)? (\\d{1,2})(?:st|nd|rd|th)?(?: of)? ($month)").find(s)?.let { m ->
            val d = runCatching { LocalDate.of(on.year, MONTHS.indexOf(m.groupValues[2]) + 1, m.groupValues[1].toInt()) }.getOrNull() ?: return null
            return if (d.isBefore(on.minusMonths(6))) d.plusYears(1) else d
        }
        Regex("(?:by|due|on|until)(?: on)?(?: payday,)? the (\\d{1,2})(?:st|nd|rd|th)\\b").find(s)?.let { m ->
            val day = m.groupValues[1].toInt()
            val thisMonth = runCatching { on.withDayOfMonth(day) }.getOrNull()
            return if (thisMonth != null && !thisMonth.isBefore(on)) thisMonth else runCatching { on.plusMonths(1).withDayOfMonth(day) }.getOrNull()
        }
        return null
    }

    /** How many years a warranty runs, from "2-YEAR WARRANTY" or "a 3 year guarantee"; null if it doesn't say. */
    fun warrantyYears(text: String): Int? =
        Regex("(?i)\\b(\\d{1,2})[- ]?year\\b|\\b(one|two|three|five)[- ]year\\b").find(text)?.let { m ->
            m.groupValues[1].toIntOrNull() ?: mapOf("one" to 1, "two" to 2, "three" to 3, "five" to 5)[m.groupValues[2].lowercase()]
        }
}
