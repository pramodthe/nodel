package app.nodel.places

import app.nodel.agent.loop.Loop
import app.nodel.agent.loop.LoopRules
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What's worth saying when the user arrives at a place, by rule: a prescription repeat due from that pharmacy, an
 * appointment there, open to-dos that name it. Nothing otherwise: never just "You're at Boots".
 *
 * A record names a place by its distinctive words ("Boots" of "Boots Pharmacy", "Seafront" of "Seafront Dental
 * Practice"), whatever its case, so a pharmacy printed "BOOTS PHARMACY | North Street" is Boots Pharmacy.
 */
object PlaceRules {
    /** A repeat due this many days ahead, or overdue, is worth saying at its pharmacy. */
    const val REPEAT_DAYS = 14L
    /** An appointment this many days ahead is worth saying at its place. */
    const val APPOINTMENT_DAYS = 30L

    /**
     * Returns the message for arriving at [place] (its id and name) now, or null when nothing is due there.
     *
     * @param todos The open to-dos' words, e.g. "buy bulbs at Lighthouse".
     * @return A message keyed "place:<id>:<day>", so a place is said once a day at most.
     */
    fun message(placeId: Long, place: String, items: LoopRules.Items, todos: List<String>, now: LocalDateTime): LoopRules.Message? {
        val today = now.toLocalDate()
        val lines = mutableListOf<String>()
        items.repeats.filter { r -> !r.ordered && r.pharmacy != null && names(place, r.pharmacy) && !r.due.isAfter(today.plusDays(REPEAT_DAYS)) }
            .sortedBy { it.due }.forEach { r ->
                lines += if (r.due.isBefore(today)) "Your ${r.name} repeat was due ${day(r.due, today)}." else "Your ${r.name} repeat is due ${day(r.due, today)}."
            }
        items.appointments.filter { a -> a.at.isAfter(now) && !a.at.isAfter(now.plusDays(APPOINTMENT_DAYS)) &&
            (names(place, a.title.orEmpty()) || names(place, a.what)) }.sortedBy { it.at }.take(1).forEach { a ->
            lines += "Your next appointment here: ${a.what.trim().trimEnd('.')}, ${day(a.at.toLocalDate(), today)} at ${clock(a.at)}."
        }
        todos.filter { names(place, it) }.take(2).forEach { lines += "To do here: ${it.trim().trimEnd('.')}." }
        if (lines.isEmpty()) return null
        return LoopRules.Message("place:$placeId:$today", Loop.PLACE, "You're near $place", lines.joinToString(" "),
            actLabel = "", act = "", actTitle = "", why = "You arrived at $place, which your records name.")
    }

    /**
     * Returns whether [text] names [place]: every distinctive word of it (not "pharmacy", "practice", "store"…), whole and in
     * any case; the whole name when none is distinctive.
     */
    fun names(place: String, text: String): Boolean {
        val words = place.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.length > 1 && it !in GENERIC }
        val wanted = words.ifEmpty { listOf(place.lowercase().trim()) }
        val t = text.lowercase()
        return wanted.all { w -> Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(w) + "(?![\\p{L}\\p{N}])").containsMatchIn(t) }
    }

    private fun day(d: java.time.LocalDate, today: java.time.LocalDate) = when (d) {
        today -> "today"; today.plusDays(1) -> "tomorrow"; today.minusDays(1) -> "yesterday"
        else -> "on " + d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", Locale.UK))
    }

    private fun clock(t: LocalDateTime) = t.format(DateTimeFormatter.ofPattern(if (t.minute == 0) "h a" else "h:mm a", Locale.UK)).lowercase()

    // Words many places share, so they don't tell one from another.
    private val GENERIC = setOf("the", "and", "of", "pharmacy", "chemist", "chemists", "store", "shop", "home", "practice", "dental",
        "surgery", "clinic", "hospital", "centre", "center", "partners", "ltd", "limited", "plc", "co", "company", "group", "station",
        "house", "street", "road", "brighton", "hove")
}
