package app.nodel.health

import app.nodel.core.data.NodelDatabase
import app.nodel.health.MedParser
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The user's medicines, read on the phone from the prescriptions and repeat slips in Documents. Like lab reports,
 * nothing is stored apart from the documents: each prescription is read again when needed ([MedParser]).
 */
class Medicines(private val db: NodelDatabase) {
    /** One medicine at its latest prescription, with the document it came from and where it was dispensed. */
    data class Current(val med: MedParser.Med, val noteId: Long, val pharmacy: String?)

    /**
     * Every medicine on the phone's prescriptions, each at its latest prescription, the one running out soonest first.
     * Empty if none. A line is only taken as a medicine on a document Nodel recognised as a prescription, and only with a
     * form ("tablets") or directions, so "Bread 800 g" on a receipt never becomes a medicine.
     */
    suspend fun current(): List<Current> =
        dispensings().groupBy { it.med.key }.map { (_, list) -> list.maxBy { it.med.dispensed ?: LocalDate.MIN } }
            .sortedWith(compareBy(nullsLast()) { it.med.repeatDue ?: it.med.runsOut })

    /**
     * Every medicine on every prescription, one per document it is on (for Health's part of the memory graph, which
     * keeps each dispensing). Empty if none.
     */
    suspend fun dispensings(): List<Current> = withContext(Dispatchers.IO) {
        db.docs().stored().filter { it.type == "prescription" }.flatMap { r ->
            val rows = r.mediaPath?.let { File("$it.rows.txt") }?.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
            val date = (r.docDate ?: r.noteDate).let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
            MedParser.parse(rows ?: r.text, date).filter { it.form != null || it.directions != null }.map { Current(it, r.noteId, r.merchant) }
        }
    }

    companion object {
        /** Days from [today] to when [m] needs reordering: the printed repeat date, else when the supply runs out. */
        fun daysLeft(m: MedParser.Med, today: LocalDate = LocalDate.now()): Long? =
            (m.repeatDue ?: m.runsOut)?.let { java.time.temporal.ChronoUnit.DAYS.between(today, it) }
    }
}

/** Questions about medicines: "what medicines am I on?", "when is my repeat due?", "how many levetiracetam left?". Pure. */
object MedRules {
    private val ASK = Regex("(?i)\\b(medicines?|medications?|meds|tablets|pills|prescriptions?|repeat prescription|my repeats?|repeat (?:is )?due|refills?|run(?:s|ning)? out)\\b")
    private val NOT = Regex("(?i)\\b(remind me|reminder|set a|add to|buy|order online|eat|ate)\\b")

    /** True for a question about the user's medicines; [names] are the medicines on their prescriptions ("Levetiracetam"). */
    fun asks(message: String, names: List<String>): Boolean {
        if (NOT.containsMatchIn(message)) return false
        val m = message.lowercase()
        return ASK.containsMatchIn(message) || names.any { n -> n.length >= 4 && m.contains(n.lowercase()) }
    }
}
