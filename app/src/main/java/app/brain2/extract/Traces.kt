package app.brain2.extract

import android.util.Log
import androidx.room.withTransaction
import app.brain2.data.FactLink
import app.brain2.data.Brain2Database

/**
 * Decision traces (R25.5–25.6, task 41) — deterministic, recomputed with supersession after every note write:
 *  - `fulfils` (event → commitment): a later fact on the same topic whose verb is the completed form of the promise's
 *    verb ("owe Priya £40" → "paid Priya back £40"; "finish The Overstory" → "finished The Overstory").
 *  - `led_to` (decision → consequence): a fact in the same note on the same topic ("walk to work instead of the gym" →
 *    "cancelled gym membership"), or a later event within 21 days whose note refers back to the decision.
 *  - `because` (decision → reason fact): a fact in the same note whose words match the decision's stated reason.
 * The decision's own `reason` text (extracted by the model with its quote) is always shown too.
 */
object Traces {
    const val FULFILS = "fulfils"; const val LED_TO = "led_to"; const val BECAUSE = "because"
    val KINDS = listOf(FULFILS, LED_TO, BECAUSE)

    data class F(val id: Long, val type: String, val summary: String, val text: String, val date: String, val noteId: Long,
                 val entities: Set<Long>, val reason: String? = null, val noteText: String = "")

    /** Promise verb → words that show it was done. */
    private val DONE: Map<String, Regex> = mapOf(
        "owe" to Regex("\\b(paid|repaid|pay(ing)? (her|him|them)? ?back|settled)\\b"), "pay" to Regex("\\b(paid|repaid|settled)\\b"),
        "finish" to Regex("\\bfinished\\b"), "call" to Regex("\\b(called|rang|phoned|spoke to)\\b"), "ring" to Regex("\\b(rang|called)\\b"),
        "send" to Regex("\\bsent\\b"), "return" to Regex("\\b(returned|gave (it )?back)\\b"), "give" to Regex("\\b(gave|given)\\b"),
        "visit" to Regex("\\bvisited\\b"), "book" to Regex("\\bbooked\\b"), "buy" to Regex("\\b(bought|got)\\b"), "write" to Regex("\\b(wrote|written)\\b"),
        "text" to Regex("\\btexted\\b"), "email" to Regex("\\bemailed\\b"), "design" to Regex("\\bdesigned\\b"), "read" to Regex("\\b(read|finished)\\b"),
        "fix" to Regex("\\bfixed\\b"), "split" to Regex("\\bpaid( [a-z]+)? (my|our|her|his) (half|share)\\b"), "submit" to Regex("\\bsubmitted\\b"), "cancel" to Regex("\\bcancell?ed\\b"),
    )
    private val BACKREF = Regex("\\b(answer|decision|turned (it )?down|said no|said yes|took it|instead|as a result|because of (that|it)|since i|after i)\\b", RegexOption.IGNORE_CASE)
    private val CONSEQUENCE = Regex("\\b(cancell?ed|booked|sent|emailed|told|signed|paid|bought|moved|quit|resigned|as a result|so i|then i)\\b", RegexOption.IGNORE_CASE)
    private val CONSEQUENCE_TYPES = setOf("Event", "Purchase", "Commitment", "Decision")

    private fun topic(a: F, b: F, selfId: Long?): Boolean {
        val shared = (a.entities intersect b.entities) - setOfNotNull(selfId)
        val words = Supersession.words(a.summary) intersect Supersession.words(b.summary)
        return words.size >= 2 || (words.isNotEmpty() && shared.isNotEmpty())
    }

    /** The later fact that fulfilled [promise], if any. */
    fun fulfils(promise: F, later: F, selfId: Long? = null): Boolean {
        if (promise.type != "Commitment" || later.type !in setOf("Event", "Purchase", "Observation")) return false
        if (later.date < promise.date || later.noteId == promise.noteId) return false
        if (!topic(promise, later, selfId)) return false
        val verbs = Regex("[a-z]+").findAll(promise.summary.lowercase()).map { it.value }.filter { it in DONE }.toList()
        val done = later.text.lowercase()
        // The promise's own verb must appear completed ("as promised" alone is not evidence: "cried at the end, as promised").
        return verbs.any { DONE.getValue(it).containsMatchIn(done) }
    }

    fun ledTo(decision: F, other: F, selfId: Long? = null): Boolean {
        if (decision.type != "Decision" || other.type !in CONSEQUENCE_TYPES || other.id == decision.id) return false
        if (other.date < decision.date) return false
        if (other.noteId == decision.noteId) {
            // In the same note: a different kind of fact on the same topic (a decision's own restatement is not a consequence).
            if (other.type == "Decision") return false
            // Same-note events are usually the context that *caused* the decision; only an event with a consequence verb counts.
            if (other.type == "Event" && !CONSEQUENCE.containsMatchIn(other.text)) return false
            val words = Supersession.words(decision.summary) intersect Supersession.words(other.summary)
            return words.isNotEmpty()
        }
        val days = runCatching { java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(decision.date), java.time.LocalDate.parse(other.date)) }.getOrDefault(999)
        return other.type == "Event" && days in 0..21 && topic(decision, other, selfId) && BACKREF.containsMatchIn(other.noteText.ifBlank { other.text })
    }

    fun because(decision: F, other: F): Boolean {
        if (decision.type != "Decision" || other.noteId != decision.noteId || other.id == decision.id) return false
        if (other.type !in setOf("Observation", "Feeling", "Instruction", "Event")) return false
        val r = decision.reason ?: return false
        if (Regex("\\b(despite|although|even though|in spite of)\\b", RegexOption.IGNORE_CASE).containsMatchIn(decision.summary)) return false
        return (Supersession.words(r) intersect Supersession.words(other.text)).size >= 2
    }

    /** All links as (from, to, kind). Each promise is fulfilled by its earliest fulfilling fact. */
    fun links(facts: List<F>, selfId: Long? = null): List<Triple<Long, Long, String>> {
        val out = mutableListOf<Triple<Long, Long, String>>()
        val sorted = facts.sortedBy { it.date }
        for (p in sorted.filter { it.type == "Commitment" }) {
            sorted.firstOrNull { fulfils(p, it, selfId) }?.let { out += Triple(it.id, p.id, FULFILS) }
        }
        for (d in sorted.filter { it.type == "Decision" }) {
            sorted.filter { ledTo(d, it, selfId) }.take(3).forEach { out += Triple(d.id, it.id, LED_TO) }
            sorted.filter { because(d, it) }.take(3).forEach { out += Triple(d.id, it.id, BECAUSE) }
        }
        return out
    }

    /** Recomputes trace links. Returns (notes whose links changed, newly fulfilled commitment ids). */
    suspend fun run(db: Brain2Database): Pair<Set<Long>, Set<Long>> {
        val facts = db.retrieval().factsInRange("0000-01-01", "9999-12-31")
        if (facts.isEmpty()) return emptySet<Long>() to emptySet()
        val ents = db.retrieval().entitiesForFacts(facts.map { it.id }).groupBy({ it.factId }, { it.entityId })
        val reasons = facts.associate { it.id to db.graph().factReason(it.id) }
        val notes = db.retrieval().liveNotes().associate { it.id to it.text }
        val selfId = db.graph().selfEntity()?.id
        val fs = facts.map { F(it.id, it.type, it.summary, "${it.summary} ${it.quote}", (it.factDate ?: it.noteDate).take(10), it.noteId,
            ents[it.id].orEmpty().toSet(), reasons[it.id], notes[it.noteId].orEmpty()) }
        val found = links(fs, selfId)
        val noteOf = fs.associate { it.id to it.noteId }
        val changed = HashSet<Long>(); val newlyFulfilled = HashSet<Long>()
        db.withTransaction {
            val g = db.graph()
            for (kind in KINDS) {
                val before = g.linksOfKind(kind).map { it.fromFactId to it.toFactId }.toSet()
                val after = found.filter { it.third == kind }.map { it.first to it.second }.toSet()
                if (before == after) continue
                g.deleteLinksOfKind(kind)
                after.forEach { (a, b) -> g.insertLink(FactLink(a, b, kind)) }
                (before + after - (before intersect after)).forEach { (a, b) -> noteOf[a]?.let(changed::add); noteOf[b]?.let(changed::add) }
                if (kind == FULFILS) newlyFulfilled += (after - before).map { it.second }
            }
        }
        if (found.isNotEmpty()) Log.i("Brain2Graph", "traces: " + found.joinToString { "${it.first}-${it.third}->${it.second}" })
        return changed to newlyFulfilled
    }
}
