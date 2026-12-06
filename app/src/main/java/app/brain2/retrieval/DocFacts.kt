package app.brain2.retrieval

import app.brain2.core.data.NoteDoc.Type
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A question about one detail of a stored document, answered from its fields on the phone, with no model: "How much
 * was the energy bill?" from the bill's total, "When is my train?" from the ticket's departure. Before this, such
 * questions went to the router, which sent them to the general agent, which knows nothing of the user's documents.
 *
 * Only an amount or a time is answered, and only when the question names a kind of document ("bill", "receipt",
 * "ticket"…, or "my train", "the flight"); anything else goes on to the usual agents.
 */
object DocFacts {
    /** Which detail is asked for. */
    enum class Detail { AMOUNT, WHEN }

    /** A detail question: the document to find, and the detail. */
    data class Ask(val query: DocQuery, val detail: Detail)

    private val AMOUNT = Regex("\\b(?:how much|total|cost|costs|cost me|price|amount|pay|paid|spend|spent)\\b")
    private val WHEN = Regex("\\b(?:when|what time|which day|what day|what date|due|valid|expire|expires|expiry|depart|departs|departure|leave|leaves)\\b")
    // "my train", "the flight": a trip whose ticket is kept, though the question doesn't say "ticket".
    private val TRAVEL = Regex("\\b(?:my|the|next) (?:train|flight|coach|bus)\\b")
    private val DETAIL_WORDS = setOf("how", "much", "total", "cost", "costs", "price", "amount", "pay", "paid", "spend", "spent", "when",
        "time", "which", "day", "date", "due", "valid", "expire", "expires", "expiry", "depart", "departs", "departure", "leave", "leaves",
        "next", "train", "flight", "coach", "bus", "does", "will")
    private val DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)
    private val DAY_TIME = DateTimeFormatter.ofPattern("EEEE d MMMM 'at' HH:mm", Locale.UK)

    /**
     * The detail [question] asks about a kind of document, e.g. AMOUNT of a bill for "How much was the energy bill?".
     *
     * @return The question, with the words that name the detail taken out of what the document must mention; null if it
     *   asks no amount or time, or names no kind of document.
     */
    fun asks(question: String, today: LocalDate = LocalDate.now()): Ask? {
        val q = question.lowercase().replace('’', '\'')
        val detail = when {
            AMOUNT.containsMatchIn(q) -> Detail.AMOUNT
            WHEN.containsMatchIn(q) -> Detail.WHEN
            else -> return null
        }
        val parsed = DocQuery.parse(question, today)?.takeIf { it.types.isNotEmpty() }
            ?: DocQuery(types = setOf(Type.TICKET), label = "ticket", primary = Type.TICKET).takeIf { TRAVEL.containsMatchIn(q) }
            ?: return null
        return Ask(parsed.copy(about = parsed.about.filter { it !in DETAIL_WORDS }), detail)
    }

    /**
     * The answer to [ask] from [d]'s fields, in a sentence.
     *
     * @param time When the document's event is or was: its appointment, or for a past one the time printed on it
     *   (a ticket's departure); null if it has none.
     * @param now For saying whether that time has passed.
     * @return E.g. "Your Octopus Energy bill from 10 November 2026 came to £84.20."; null when the document doesn't hold
     *   the detail (no total printed, no date), so the question goes on to the usual agents.
     */
    fun answer(ask: Ask, d: FoundDoc, time: LocalDateTime?, now: LocalDateTime = LocalDateTime.now()): String? {
        val from = d.merchant?.trim()?.takeIf { it.isNotEmpty() }?.let(::name)?.let { "$it " }.orEmpty()
        val what = "$from${ask.query.label}"
        val dated = runCatching { LocalDate.parse(d.date.take(10)) }.getOrNull()
        return when (ask.detail) {
            Detail.AMOUNT -> d.total?.let { total -> "Your $what${dated?.let { " from ${it.format(DAY)}" }.orEmpty()} came to $total." }
            Detail.WHEN -> when {
                time != null && time.isAfter(now) -> "Your $what is for ${time.format(DAY_TIME)}."
                time != null -> "Your $what was for ${time.format(DAY_TIME)}, which has passed."
                dated != null -> "Your $what is dated ${dated.format(DAY)}."
                else -> null
            }
        }
    }

    // "OCTOPUS ENERGY" → "Octopus Energy"; a name printed in mixed case stays as it is.
    private fun name(s: String) = if (s.any(Char::isLowerCase)) s
        else s.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.UK) } }
}
