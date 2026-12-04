package app.brain2.genui

import app.brain2.health.MedParser
import app.brain2.health.Medicines
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The MedicineList screen: each medicine as printed on its prescription (name, strength, directions), how much supply
 * is left (worked out in code), and the repeat date. Built on the phone; never laid out by the cloud. Only what the
 * prescription says: no advice about what a medicine is for or how to take it differently.
 */
object MedSurface {
    private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
    private val REMIND = DateTimeFormatter.ofPattern("d MMMM", Locale.UK)

    private fun times(perDay: Double?) = when (perDay) {
        null -> null; 1.0 -> "Once a day"; 2.0 -> "Twice a day"; 3.0 -> "Three times a day"; 4.0 -> "Four times a day"
        else -> if (perDay < 1) "Once a week" else "${perDay.toInt()} doses a day"
    }

    /** "soon" within a week of reordering, "over" past it, else "ok"; "unknown" when no date can be worked out. */
    fun status(days: Long?) = when { days == null -> "unknown"; days < 0 -> "over"; days <= 7 -> "soon"; else -> "ok" }

    fun messages(meds: List<Medicines.Current>, today: LocalDate = LocalDate.now()): List<String>? {
        if (meds.isEmpty()) return null
        val record = buildJsonObject {
            put("kind", "meds"); put("about", "${meds.size} ${if (meds.size == 1) "medicine" else "medicines"}")
            put("items", JsonArray(meds.map { c ->
                val m = c.med; val days = Medicines.daysLeft(m, today)
                val supply = if (m.quantity != null && m.perDay != null && m.perDay > 0) (m.quantity / m.perDay).toLong() else null
                buildJsonObject {
                    put("key", m.key); put("name", m.name); put("strength", m.strength); m.form?.let { put("form", it) }
                    m.directions?.let { put("directions", it) }; times(m.perDay)?.let { put("times", it) }
                    m.quantity?.let { put("quantity", it) }; m.dispensed?.let { put("dispensed", it.format(DAY)) }
                    m.repeatDue?.let { put("repeat", it.format(DAY)); put("repeatIso", it.toString()) }
                    m.runsOut?.let { put("runsOut", it.format(DAY)) }
                    // When to be reminded to order: a week before it's due, but never in the past.
                    (m.repeatDue ?: m.runsOut)?.let { due -> put("remindOn", maxOf(due.minusDays(7), today.plusDays(1)).format(REMIND)) }
                    days?.let { put("days", it) }; supply?.let { put("supply", it) }; put("status", status(days))
                    c.pharmacy?.let { put("pharmacy", it) }; put("note", c.noteId)
                }
            }))
        }
        return GenUiEngine.compile(listOf(Part("p0", "MedicineList", "d.meds", null)), Dataset(buildJsonObject { put("meds", record) }))
    }

    /** One line for Ask: about the medicine named in [question], or the next repeat. Facts from the prescription only. */
    fun answer(meds: List<Medicines.Current>, question: String, today: LocalDate = LocalDate.now()): String {
        val named = meds.firstOrNull { question.lowercase().contains(it.med.name.lowercase()) }
        fun line(m: MedParser.Med): String {
            val days = Medicines.daysLeft(m, today)
            return buildString {
                append("${m.name} ${m.strength}")
                m.directions?.let { append(": \"$it\"") }
                append(".")
                if (m.quantity != null && m.dispensed != null) append(" ${m.quantity} dispensed on ${m.dispensed.format(DAY)}")
                m.runsOut?.let { append(", which lasts until about ${it.format(DAY)}") }
                if (m.quantity != null && m.dispensed != null) append(".")
                m.repeatDue?.let { append(" The repeat is due ${it.format(DAY)}") }
                if (m.repeatDue != null) days?.let { append(when { it < 0 -> ", ${-it} days ago."; it == 0L -> ", today."; else -> ", in $it days." }) } ?: append(".")
                else days?.let { append(when { it < 0 -> " That was ${-it} days ago."; it == 0L -> " That's today."; else -> " That's in $it days." }) }
            }.replace("..", ".")
        }
        return if (named != null) line(named.med)
        else "You have ${meds.size} ${if (meds.size == 1) "medicine" else "medicines"} on your prescriptions. " + line(meds.first().med)
    }
}
