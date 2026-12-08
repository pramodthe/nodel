package app.nodel.finance

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * The money in a note's words, found by rule: each amount ("£1,800", "£12.99", or said in words as a voice note writes
 * it: "fifty pounds") with the sentence it is in, an invoice's number ("invoice #017"), a regular payment's period ("a
 * month"), a cancellation, and when something is due ("payment within 14 days", "by 6 November", "on payday, the 28th").
 * What each amount *is* (bought, lent, owed…) is d1's choice ([FinanceGraph]); this only finds and reads. Pure, so it is
 * unit-tested. Limit: an amount in words counts only with "pounds" or "quid" after it ("five hundred and seventy five
 * each" isn't read).
 */
object MoneyText {
    /** One amount in a note: its value, as written, the sentence it is in, and the sentences before and after. */
    data class Amount(val value: Double, val written: String, val sentence: String, val before: String?, val after: String? = null)

    private val AMOUNT = Regex("£\\s?(\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.(\\d{2}))?")
    // An amount said in words, as a voice note writes it: "fifty pounds", "five hundred and seventy five quid".
    private val NUMBER_WORDS = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
        "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
        "seventeen" to 17, "eighteen" to 18, "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60,
        "seventy" to 70, "eighty" to 80, "ninety" to 90)
    private val SAID = Regex("(?i)\\b((?:(?:a|${NUMBER_WORDS.keys.joinToString("|")}|hundred|thousand)(?:[\\s-]+(?:and[\\s-]+)?|$))+?)\\s*(?:pounds?|quid)\\b")

    /** True when [text] has an amount, written ("£50") or said ("fifty pounds"). */
    fun hasAmount(text: String): Boolean = AMOUNT.containsMatchIn(text) || SAID.findAll(text).any { said(it.groupValues[1]) != null }

    // "five hundred and seventy five" → 575; null when the words aren't a number ("a" alone).
    internal fun said(words: String): Int? {
        var total = 0; var part = 0; var any = false
        for (w in words.lowercase().split(Regex("[\\s-]+")).filter { it.isNotEmpty() && it != "and" }) {
            when (w) {
                "a" -> part = maxOf(part, 1)
                "hundred" -> { part = maxOf(part, 1) * 100; any = true }
                "thousand" -> { total += maxOf(part, 1) * 1000; part = 0; any = true }
                else -> { part += NUMBER_WORDS[w] ?: return null; any = true }
            }
        }
        return (total + part).takeIf { any && it > 0 }
    }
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
            }.toList() + SAID.findAll(s).mapNotNull { m ->
                said(m.groupValues[1])?.let { Amount(it.toDouble(), m.value.trim(), s, sentences.getOrNull(i - 1), sentences.getOrNull(i + 1)) }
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

    /**
     * What [amount] was for, in the note's own words, or null: "the concert tickets" for "Paid Priya back the £40 for the
     * concert tickets", "holding deposit" for "a £300 holding deposit", "a thank-you book" for "Bought Priya a thank-you
     * book at Fernhill Books, £12.99", "the gym" for "£34 a month…" after "Cancelled the gym.". Rules on the words around
     * the amount: LFM3 asked the same picked the wrong words for most of Maya's amounts, even held to the note's words.
     */
    fun purpose(amount: Amount): String? {
        val s = amount.sentence
        val at = s.indexOf(amount.written).takeIf { it >= 0 } ?: return null
        val pre = s.substring(0, at)
        val after = s.substring(at + amount.written.length).replace(PERIOD_WORDS, "").replace(PERIOD_WORDS, "")
        // "£40 for the concert tickets", "£60 last Tuesday for his train back to Leeds", "£45 on a new kettle" (but not "£1,150 a
        // month on my own is more than half my pay").
        Regex("^[^,.;—–]{0,25}?\\b(?:for|on(?=\\s+(?:a|an|the|some)\\b))\\s+(.+)", RegexOption.IGNORE_CASE).find(after)?.let { m -> clip(m.groupValues[1])?.let { return it } }
        // "a £300 holding deposit", "£1,800 fixed fee", "£400 into savings".
        Regex("^\\s*((?:into\\s+)?[a-z][a-z'-]*(?:\\s+[a-z][a-z'-]*){0,3})").find(after)?.let { m ->
            if (!Regex("^\\s*(?:is|was|are|and|or|a|an|the|to|on|in|by|from|due|payment|each|it|i|me|you|he|she|they|we|so)\\b").containsMatchIn(m.groupValues[1]))
                clip(m.groupValues[1], 4)?.let { return it }
        }
        // "for the brand guidelines — £1,800", "tickets for the concert in August — £40 each".
        Regex("\\bfor\\s+([^—–,.;£]+?)\\s*[—–,]\\s*$", RegexOption.IGNORE_CASE).find(pre)?.let { m -> clip(m.groupValues[1])?.let { return it } }
        val clause = pre.split(Regex("\\s[—–]\\s|[.;:!?]\\s")).last().trim()
        // "Bought Priya a thank-you book at Fernhill Books, £12.99", "Paid Rosa my half of the holding deposit, £150".
        VERB.find(clause)?.let { m ->
            val rest = clause.substring(m.range.last + 1).replace(Regex("^[A-Z][a-z]+\\s+(?=[a-z])"), "")
            clip(rest.split(Regex("\\s(?:at|from|for)(?:\\s|$)")).first())?.let { return it }
        }
        // A receipt line: "Desk lamp, sage green   £24.00".
        if (clause.isNotEmpty() && clause == pre.trim() && clause.split(Regex("\\s+")).size <= 6 && after.isBlank() &&
            !Regex("(?i)\\b(?:is|was|are|total|paid|agreed|sent)\\b").containsMatchIn(clause)) return clip(clause.replace(",", ""), 5)
        // "The Kemp Town flat is £1,150", "Rent is £800".
        Regex("([A-Z][\\w' -]{2,40}?)\\s+(?:is|was|costs?)\\s*$").find(clause)?.let { m -> clip(m.groupValues[1])?.let { return it } }
        // The sentence before, a short act without an amount: "Cancelled the gym." for "£34 a month and I've been twice".
        amount.before?.trim()?.takeIf { it.split(Regex("\\s+")).size <= 6 && '£' !in it }?.let { b ->
            VERB.find(b)?.let { m -> return clip(b.substring(m.range.last + 1)) }
        }
        return null
    }

    // At most [most] words, up to the first stop: punctuation, or a word that starts a date, a place or a new clause.
    private fun clip(text: String, most: Int = 7): String? {
        val t = text.trim(' ', ',', ';', ':', '—', '–')
        val cut = Regex("\\s*(?:[,;—–.!?]|\\bby\\b|\\bon\\b|\\bdue\\b|\\bwithin\\b|\\bfrom\\b|\\bin\\b|\\band\\b|\\bat\\b|\\bto give\\b|\\bwhile\\b|$)")
            .find(t)?.range?.first ?: t.length
        return t.substring(0, cut).split(Regex("\\s+")).filter { it.isNotEmpty() }.take(most).joinToString(" ").trim(' ', '\'', '"').ifEmpty { null }
    }

    private val PERIOD_WORDS = Regex("^\\s*(?:each|a month|a week|a year|per month|per week|per year|monthly|weekly|last \\w+|this \\w+|yesterday|today)\\b\\s*", RegexOption.IGNORE_CASE)
    private val VERB = Regex("^(?:Bought|Paid|Sent|Lent|Gave|Ordered|Booked|Renewed|Agreed|Signed up for|Cancelled|Canceled|Got|Picked up|Owe|Spent)\\b\\s+", RegexOption.IGNORE_CASE)

    /** How many years a warranty runs, from "2-YEAR WARRANTY" or "a 3 year guarantee"; null if it doesn't say. */
    fun warrantyYears(text: String): Int? =
        Regex("(?i)\\b(\\d{1,2})[- ]?year\\b|\\b(one|two|three|five)[- ]year\\b").find(text)?.let { m ->
            m.groupValues[1].toIntOrNull() ?: mapOf("one" to 1, "two" to 2, "three" to 3, "five" to 5)[m.groupValues[2].lowercase()]
        }
}
