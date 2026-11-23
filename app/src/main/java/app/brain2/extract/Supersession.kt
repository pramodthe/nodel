package app.brain2.extract

import android.util.Log
import androidx.room.withTransaction
import app.brain2.data.FactLink
import app.brain2.data.Brain2Database
import app.brain2.graph.Ontology

/**
 * Time and supersession (R25.3–25.4, task 40). When a newer fact updates, reverses or replaces an earlier one about
 * the same thing, the earlier one is marked superseded (a `supersedes` FactLink newer → older; in the graph its
 * `valid_to` is set and a LINK edge drawn). Both are retained: "what is true now" reads non-superseded facts, history
 * stays explainable ("you declined it on 19 Oct, then took it with Priya on 27 Oct").
 *
 * Deterministic and cheap (no model call), so it is recomputed over the whole memory after every note write.
 */
object Supersession {
    const val VERSION = "supersedes.v1"
    const val LINK = "supersedes"

    /** [text] = summary + quote; [summary] = the model's normalised summary (topic words); [noteText] = the whole note. */
    data class F(val id: Long, val type: String, val text: String, val date: String, val entities: Set<Long>, val noteId: Long,
                 val summary: String = text, val noteText: String = "")

    /** Types where a later statement can replace an earlier one. Events and purchases happened; they are not replaced. */
    private val REPLACEABLE = setOf("Decision", "Commitment", "Observation", "Instruction")

    private val CHANGE = Regex("\\b(changed my mind|change of plan|instead|after all|no longer|not any ?more|anymore|reconsider(ed)?|" +
        "turns? out|in the end|ended up|decided to take|going to take|cancel(led|ed)?|postponed?|moved (it|to)|pushed (it|back)|rescheduled?|" +
        "now (it'?s|we'?re|i'?m)|switch(ed)?)\\b", RegexOption.IGNORE_CASE)
    private val TENTATIVE = Regex("\\b(consider(ing)?|thinking (about|of)|might|maybe|perhaps|not sure|asked if|wondering|could)\\b", RegexOption.IGNORE_CASE)
    private val NEGATION = Regex("\\b(not|no|never|don'?t|won'?t|didn'?t|decline[sd]?|turn(ed|ing)? down|against|refuse[sd]?)\\b", RegexOption.IGNORE_CASE)
    private val TIMEWORD = Regex("\\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday|tomorrow|tonight|today|\\d{1,2}(st|nd|rd|th)|" +
        "january|february|march|april|may|june|july|august|september|october|november|december|\\d{1,2}(:\\d{2})?\\s?(am|pm))\\b", RegexOption.IGNORE_CASE)
    private val STOP = setOf("the", "and", "for", "with", "that", "this", "was", "were", "are", "has", "have", "had", "will", "would", "about",
        "from", "into", "her", "his", "their", "they", "them", "she", "him", "you", "your", "writer", "due", "because", "after", "before",
        "again", "also", "just", "very", "really", "not", "but", "its", "it's", "our", "out", "who", "what", "when", "then", "than", "being",
        "decided", "deciding", "decide", "decision", "promise", "promised", "send", "night", "related", "reasons", "together",
        "feeling", "felt", "feel", "work", "another", "extra", "first", "next", "week", "needs", "need", "will")

    fun words(s: String): Set<String> = Regex("[a-z][a-z']{2,}").findAll(s.lowercase()).map { it.value.trimEnd('\'') }
        .filter { it !in STOP && !TIMEWORD.matches(it) }.toSet()

    private fun jaccard(a: Set<String>, b: Set<String>) = if (a.isEmpty() || b.isEmpty()) 0.0 else (a intersect b).size.toDouble() / (a union b).size

    /** Why [newer] replaces [older], or null. Pure, so it is unit-tested. */
    fun reason(older: F, newer: F, selfId: Long? = null): String? {
        if (older.type != newer.type || older.type !in REPLACEABLE) return null
        if (older.noteId == newer.noteId || newer.date <= older.date) return null
        // Same topic: a shared entity (not the user), or ≥ 2 shared content words in the normalised summaries
        // ("Kemp Town flat", "Leeds deck") — extraction does not always link every entity.
        val shared = (older.entities intersect newer.entities) - setOfNotNull(selfId)
        val topic = words(older.summary) intersect words(newer.summary)
        // A shared person alone is not the same topic ("design invitations for Mum's lunch" ≠ "visit Mum on the 29th").
        if (!(topic.size >= 2 || (topic.isNotEmpty() && shared.isNotEmpty()))) return null
        // Change cues count in the fact, or in the newer note's sentences about this topic ("Changed my mind about the Kemp Town flat.").
        val topicSentences = newer.noteText.split(Regex("(?<=[.!?])\\s+|\\n+")).filter { sent -> topic.count { sent.lowercase().contains(it) } >= minOf(2, topic.size) }
        val cue = CHANGE.containsMatchIn(newer.text) || topicSentences.any { CHANGE.containsMatchIn(it) }
        if (TENTATIVE.containsMatchIn(newer.text) && !cue) return null      // musing doesn't replace a decision
        val sim = jaccard(words(older.summary), words(newer.summary))
        return when {
            cue -> "change cue"
            // A polarity flip only counts on the same specific thing (two different work requests can be accepted and declined).
            topic.size >= 2 && NEGATION.containsMatchIn(older.text) != NEGATION.containsMatchIn(newer.text) -> "reversal"
            TENTATIVE.containsMatchIn(older.text) && older.type == "Decision" -> "resolves a tentative decision"
            older.type == "Commitment" && TIMEWORD.findAll(older.text).map { it.value.lowercase() }.toSet() !=
                TIMEWORD.findAll(newer.text).map { it.value.lowercase() }.toSet() && sim >= 0.4 -> "rescheduled"
            else -> null
        }
    }

    /** All supersession pairs (newer, older, reason) over [facts]; each older fact is replaced by its earliest replacer. */
    fun pairs(facts: List<F>, selfId: Long? = null): List<Triple<F, F, String>> {
        val sorted = facts.sortedBy { it.date }
        val out = mutableListOf<Triple<F, F, String>>()
        for ((i, older) in sorted.withIndex()) {
            for (newer in sorted.subList(i + 1, sorted.size)) {
                val why = reason(older, newer, selfId) ?: continue
                out += Triple(newer, older, why); break
            }
        }
        return out
    }

    /**
     * Recomputes fact supersession and closes superseded single-valued relationships (functional predicates).
     * Returns the ids of notes whose facts or relationships changed state (to resync the graph).
     */
    suspend fun run(db: Brain2Database): Set<Long> {
        val facts = db.retrieval().factsInRange("0000-01-01", "9999-12-31")
        val ents = if (facts.isEmpty()) emptyList() else db.retrieval().entitiesForFacts(facts.map { it.id })
        val byFact = ents.groupBy({ it.factId }, { it.entityId })
        val selfId = db.graph().selfEntity()?.id
        val noteText = db.retrieval().liveNotes().associate { it.id to it.text }
        val fs = facts.map { F(it.id, it.type, "${it.summary} ${it.quote}", (it.factDate ?: it.noteDate).take(10), byFact[it.id].orEmpty().toSet(),
            it.noteId, summary = it.summary, noteText = noteText[it.noteId].orEmpty()) }
        val found = pairs(fs, selfId)
        val changedNotes = HashSet<Long>()
        db.withTransaction {
            val g = db.graph()
            val before = g.linksOfKind(LINK).map { it.fromFactId to it.toFactId }.toSet()
            val after = found.map { it.first.id to it.second.id }.toSet()
            if (before != after) {
                g.deleteLinksOfKind(LINK)
                found.forEach { (n, o, _) -> g.insertLink(FactLink(n.id, o.id, LINK)) }
                val noteOf = fs.associate { it.id to it.noteId }
                (before + after - (before intersect after)).forEach { (a, b) -> noteOf[a]?.let(changedNotes::add); noteOf[b]?.let(changedNotes::add) }
            }
            // Single-valued relationships: a newer value closes the older one (valid_to = the newer edge's valid_from).
            val functional = Ontology.relations.filter { it.functional }.map { it.id }.toSet()
            g.allRelations().filter { it.predicate in functional }.groupBy { it.subjectId to it.predicate }.values.forEach { rs ->
                val chain = rs.sortedBy { it.validFrom }
                chain.forEachIndexed { i, r ->
                    val next = chain.drop(i + 1).firstOrNull { it.objectId != r.objectId && it.validFrom > r.validFrom }
                    val vt = next?.validFrom
                    if (r.validTo != vt) { g.setRelationValidTo(r.id, vt); changedNotes += r.noteId }
                }
            }
        }
        if (found.isNotEmpty()) Log.i("Brain2Graph", "supersession: ${found.joinToString { "${it.second.id}→${it.first.id} (${it.third})" }}")
        return changedNotes
    }
}
