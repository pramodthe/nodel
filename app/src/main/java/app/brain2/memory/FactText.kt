package app.brain2.memory

/**
 * How a fact's summary reads to the user. Older extractions wrote "the writer" for the user, and a note with nothing
 * in it sometimes produced a fact like "No specific event mentioned." Pure, so it is unit-tested.
 */
object FactText {
    private val EMPTY = Regex("\\b(?:no specific \\w+(?: \\w+)? mentioned|nothing (?:specific|notable|in particular)|not specified|" +
        "does not know something|no (?:details|information) (?:given|provided))\\b", RegexOption.IGNORE_CASE)

    /** A fact that says nothing about anyone's life; not shown and not sent. */
    fun isEmpty(summary: String) = summary.isBlank() || EMPTY.containsMatchIn(summary)

    /** "the writer" / "the user" → "you", at the start → "You"; "writer's" → "your". */
    fun clean(summary: String): String = summary.trim()
        .replace(Regex("^(?:the )?(?:writer|user|author|narrator)'s\\b", RegexOption.IGNORE_CASE), "Your")
        .replace(Regex("\\b(?:the )?(?:writer|user|author|narrator)'s\\b", RegexOption.IGNORE_CASE), "your")
        .replace(Regex("^(?:the )?(?:writer|user|author|narrator)\\b", RegexOption.IGNORE_CASE), "You")
        .replace(Regex("\\bthe (?:writer|user|author|narrator)\\b", RegexOption.IGNORE_CASE), "you")
        .replace(Regex("\\bYou (does|has|is|was|wants|needs|knows|feels|thinks|plans|says)\\b")) { m ->
            "You " + when (m.groupValues[1]) { "does" -> "do"; "has" -> "have"; "is" -> "are"; "was" -> "were"; else -> m.groupValues[1].removeSuffix("s") }
        }

    private val CAPS = Regex("\\b[A-Z][A-Z&'’]{3,}\\b")
    private val PROMISE_LEAD = Regex("^(?:promise(?:d)? to|commitment to|task to|reminder to|needs? to|have to|has to|must|will)\\s+", RegexOption.IGNORE_CASE)
    private val ITEM_LEAD = Regex("^(?:purchase(?:d)? of|purchased|bought|transaction for|payment for)\\s+(?:a |an |the )?", RegexOption.IGNORE_CASE)
    private val RECEIPT_TOTAL = Regex("^(?:the )?(?:total|sub-?total)\\b|\\btotal cost\\b|\\bcost of (?:the )?purchases?\\b", RegexOption.IGNORE_CASE)

    /** Shop names copied as printed ("WAITROSE & PARTNERS") in title case; short capitals (NHS, UK) stay. */
    fun tidyCaps(s: String): String = CAPS.replace(s) { m -> m.value.lowercase().replaceFirstChar { it.uppercase() } }

    private val KIND_LEAD = Regex("^(?:promise(?:d)? to|commitment to|instruction to|intention to|plan to|reminder to)\\s+", RegexOption.IGNORE_CASE)
    private val UK_DAY = Regex("\\b(\\d{1,2})/(\\d{1,2})/(20\\d\\d)\\b")

    /**
     * A fact as a line to read: "you" for the writer, shop names tidied, no full stop at the end, no label for what
     * kind of fact it is ("Promise to send the deck" → "Send the deck"), and numeric dates as words ("18/12/2026" → "18 Dec").
     */
    fun display(summary: String, thisYear: Int = java.time.LocalDate.now().year): String {
        val s = tidyCaps(clean(summary)).trim().trimEnd('.').replace(KIND_LEAD, "").replaceFirstChar { it.uppercase() }
        return UK_DAY.replace(s) { m ->
            val (d, mo, y) = m.destructured
            val month = MONTHS.getOrNull(mo.toInt() - 1) ?: return@replace m.value
            if (d.toInt() !in 1..31) m.value else "${d.toInt()} $month" + if (y.toInt() != thisYear) " $y" else ""
        }
    }

    /** A promise as a to-do: "Promise to send the deck" → "Send the deck". */
    fun promise(summary: String): String = display(summary).replace(PROMISE_LEAD, "").replaceFirstChar { it.uppercase() }

    /** A purchase as the thing bought: "Purchase of a desk lamp" → "Desk lamp". */
    fun item(summary: String): String = display(summary).replace(ITEM_LEAD, "").replaceFirstChar { it.uppercase() }

    /** A receipt's total line ("Total cost of purchases at … was £28.49"): the same money as the items on it. */
    fun isReceiptTotal(summary: String) = RECEIPT_TOTAL.containsMatchIn(summary)

    private val ISO_DAY = Regex("\\b(20\\d\\d)-(\\d\\d)-(\\d\\d)\\b")
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** A model's answer, made readable: "on 2026-10-17" → "on 17 Oct"; shop names as printed → title case. */
    fun answer(s: String, thisYear: Int = java.time.LocalDate.now().year): String = tidyCaps(ISO_DAY.replace(s) { m ->
        val (y, mo, d) = m.destructured
        val month = MONTHS.getOrNull(mo.toInt() - 1) ?: return@replace m.value
        "${d.toInt()} $month" + if (y.toInt() != thisYear) " $y" else ""
    })

    private val SMALL = setOf("a", "an", "the", "and", "or", "of", "to", "do", "for", "in", "on", "at", "with", "this", "that", "week", "month",
        "year", "things", "open", "what", "you", "your", "people", "spending", "money", "memories", "notes", "promises", "changed", "happened", "said")

    /** A generated card title in sentence case ("Things To Do This Week" → "Things to do this week"); names keep their capital. */
    fun sentence(title: String): String = title.split(' ').mapIndexed { i, w ->
        if (i > 0 && w.lowercase() in SMALL) w.lowercase() else w
    }.joinToString(" ")

    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.toSet()

    /** True when the quote says what the summary already says (most of its words are in the summary): show one, not both. */
    fun quoteAddsNothing(summary: String, quote: String): Boolean {
        val q = words(quote); if (q.isEmpty()) return true
        return q.count { it in words(summary) } >= (q.size * 0.6)
    }
}
