package app.brain2.agent

import app.brain2.core.data.ActionItem
import app.brain2.core.data.DocRow
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What's coming up, answered on the phone from Brain2's own records: open to-dos with a time (overdue first), then
 * appointments found in documents (a clinic letter's blood test), then to-dos without a time. The same things Home's
 * "Coming up" shows; no model and no network, so it works offline.
 *
 * Questions like "show my reminders", "upcoming medical reminder" or "when do I see the doctor next" come here rather
 * than to the phone-control agent, which would try to create a reminder instead.
 */
object Agenda {
    // Asking to see what is planned: a seeing word, then a planned-thing word. Not a request to create one.
    private val SEE = Regex("\\b(?:see|show|view|list|check|read|open|what(?:'s| is| are)?|whats|any|my|upcoming|next|coming)\\b" +
        ".*\\b(?:reminders?|to-?dos?|tasks|appointments?|agenda|plans)\\b")
    private val COMING_UP = Regex("\\b(?:what(?:'s| is)?|whats|anything|is there anything)\\s+(?:coming\\s+up|on\\s+(?:today|tomorrow|this week))\\b|^\\s*(?:coming\\s+up|upcoming)\\b")
    // "When is my next doctor's appointment", "when to visit doctor next", "when's the blood test".
    private val WHEN_VISIT = Regex("\\bwhen\\b.*\\b(?:doctor|dentist|gp|clinic|hospital|appointment|blood test|check-?up|visit)\\b")
    private val CREATE = Regex("^\\s*(?:please\\s+)?(?:remind me|set|add|create|make|new|schedule|book|put|cancel|delete|remove|move|change|mark)\\b")

    /**
     * Returns true if [text] asks to see what is coming up, e.g. "show my reminders" or "upcoming medical reminder";
     * false for a request to make or change one ("remind me to call Mum at 6", "set a reminder for 9").
     */
    fun asks(text: String): Boolean {
        val t = text.lowercase().replace('’', '\'').trim()
        if (CREATE.containsMatchIn(t)) return false
        return SEE.containsMatchIn(t) || COMING_UP.containsMatchIn(t) || WHEN_VISIT.containsMatchIn(t)
    }

    /** One thing coming up: [at] is null for a to-do without a time. */
    data class Item(val at: LocalDateTime?, val what: String, val fromDocument: Boolean)

    /**
     * The names an agenda question asks about, in lower case: "When is my next appointment with Dr Okafor?" gives
     * ["okafor"] (a title such as "Dr" is dropped). Empty for a general question ("What's coming up?").
     */
    fun namedIn(text: String): List<String> =
        Regex("\\b(?:with|at|for|see|seeing)\\s+((?:(?i:dr|mr|mrs|ms|miss|prof)\\.?\\s+)?\\p{Lu}[\\p{L}'-]+(?:\\s+\\p{Lu}[\\p{L}'-]+)*)")
            .findAll(text.replace('’', '\'')).flatMap { m -> m.groupValues[1].split(Regex("\\s+")) }
            .map { it.trimEnd('.').removeSuffix("'s").lowercase() }.filter { it.length > 2 && it !in setOf("the", "my", "dr", "mrs", "prof", "miss") }
            .distinct().toList()

    /**
     * Returns what is coming up, in order: overdue and timed to-dos, appointments found in documents (from now on), then
     * to-dos without a time.
     *
     * @param todos The open to-dos, e.g. from ActionDao.open().
     * @param docs Stored documents, e.g. from DocDao.stored(); only those with a future appointment count.
     * @param now The current time on the phone.
     * @return The items; empty if there is nothing.
     */
    fun items(todos: List<ActionItem>, docs: List<DocRow>, now: LocalDateTime): List<Item> {
        fun time(s: String?) = s?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        val timed = todos.filter { it.status == "open" }.mapNotNull { a -> time(a.dueAt)?.let { Item(it, a.text, false) } }
        val appointments = docs.mapNotNull { d -> time(d.appointmentAt)?.takeIf { it.isAfter(now) }
            ?.let { Item(it, d.appointmentWhat ?: d.title ?: "Appointment", true) } }
        val untimed = todos.filter { it.status == "open" && time(it.dueAt) == null }.map { Item(null, it.text, false) }
        return (timed + appointments).sortedBy { it.at } + untimed
    }

    /**
     * Returns the answer in words, one line per item, e.g. "• Thu 4 Dec, 9:15am · Blood test (from a document)".
     *
     * @param items From [items].
     * @param now The current time, for "Today", "Tomorrow" and "overdue".
     * @return The answer; "Nothing coming up …" if [items] is empty.
     */
    fun answer(items: List<Item>, now: LocalDateTime): String {
        if (items.isEmpty()) return "Nothing coming up: no open to-dos, and no appointments in your documents."
        val shown = items.take(MAX)
        val lines = shown.joinToString("\n") { i ->
            val whenText = i.at?.let { at -> if (at.isBefore(now)) "Overdue (${day(at.toLocalDate(), now.toLocalDate())})" else "${day(at.toLocalDate(), now.toLocalDate())}, ${clock(at)}" }
            "• " + listOfNotNull(whenText, i.what.trim() + if (i.fromDocument) " (from a document)" else "").joinToString(" · ")
        }
        val more = if (items.size > MAX) "\n…and ${items.size - MAX} more on the To-dos page." else ""
        return "Coming up:\n$lines$more"
    }

    private const val MAX = 6
    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

    private fun day(d: LocalDate, today: LocalDate) = when (d) {
        today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> d.format(DAY)
    }

    private fun clock(t: LocalDateTime) =
        t.format(DateTimeFormatter.ofPattern(if (t.minute == 0) "ha" else "h:mma", Locale.UK)).lowercase()
}
