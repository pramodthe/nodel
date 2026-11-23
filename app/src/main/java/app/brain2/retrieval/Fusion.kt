package app.brain2.retrieval

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.exp

/** A retrievable item: an accepted fact or a raw note chunk. */
data class SourceRef(val kind: Kind, val id: Long) {
    enum class Kind { FACT, CHUNK }
    override fun toString() = "${kind.name.lowercase()}:$id"
}

/**
 * Day-3 B2 tuning: recency is gentle (floor 0.5, τ = 1 year) — a memory app must not bury March decisions —
 * and the vector list is short so a weak signal (names) cannot swamp the others.
 */
data class RankerWeights(
    val vector: Double = 1.0, val lexical: Double = 1.0, val graph: Double = 1.2,
    val tauDays: Double = 365.0, val recencyFloor: Double = 0.5, val k: Int = 60, val vectorTopK: Int = 15,
)

/**
 * Reciprocal Rank Fusion with per-signal weights and recency decay (design.md §7.2).
 * Pure functions — unit-tested in FusionTest.
 */
object Fusion {
    const val VECTOR = "vector"; const val LEXICAL = "lexical"; const val GRAPH = "graph"

    /** One signal's ranked list; [boost] multiplies an item's contribution (graph depth weighting). */
    data class Ranked(val ref: SourceRef, val boost: Double = 1.0)

    data class Scored(val ref: SourceRef, val score: Double, val ranks: Map<String, Int>)

    fun rrf(signals: Map<String, List<Ranked>>, w: RankerWeights): List<Scored> {
        val score = HashMap<SourceRef, Double>(); val ranks = HashMap<SourceRef, MutableMap<String, Int>>()
        for ((name, list) in signals) {
            val weight = when (name) { VECTOR -> w.vector; LEXICAL -> w.lexical; GRAPH -> w.graph; else -> 1.0 }
            list.forEachIndexed { i, r ->
                val rank = i + 1
                score.merge(r.ref, weight * r.boost / (w.k + rank), Double::plus)
                ranks.getOrPut(r.ref) { mutableMapOf() }.putIfAbsent(name, rank)
            }
        }
        return score.map { (ref, s) -> Scored(ref, s, ranks[ref].orEmpty()) }.sortedByDescending { it.score }
    }

    /** floor + (1 − floor)·exp(−Δdays/τ); 1.0 for future or missing dates. */
    fun recency(date: LocalDate?, today: LocalDate, tauDays: Double, floor: Double = 0.0): Double {
        if (date == null) return 1.0
        val days = ChronoUnit.DAYS.between(date, today).coerceAtLeast(0)
        return floor + (1 - floor) * exp(-days / tauDays)
    }

    /** Graph boost by hop depth: 0 and 1 → 1.0, 2 → 0.5. */
    fun depthBoost(depth: Int) = if (depth >= 2) 0.5 else 1.0

    fun inRange(date: LocalDate?, start: LocalDate?, end: LocalDate?): Boolean {
        if (start == null && end == null) return true
        if (date == null) return false
        return (start == null || !date.isBefore(start)) && (end == null || !date.isAfter(end))
    }

    /** Applies the time filter (when present) or recency decay (otherwise) and re-sorts. */
    fun finalize(
        fused: List<Scored>, dateOf: (SourceRef) -> LocalDate?, today: LocalDate, w: RankerWeights,
        start: LocalDate? = null, end: LocalDate? = null,
    ): List<Scored> {
        val filtered = start != null || end != null
        return fused.filter { !filtered || inRange(dateOf(it.ref), start, end) }
            .map { if (filtered) it else it.copy(score = it.score * recency(dateOf(it.ref), today, w.tauDays, w.recencyFloor)) }
            .sortedByDescending { it.score }
    }
}

/** Keyword extraction and scoring for the lexical signal. */
object Lexical {
    private val STOP = setOf(
        "the", "a", "an", "and", "or", "of", "to", "in", "on", "at", "for", "with", "about", "from", "by", "is", "are", "was",
        "were", "be", "been", "did", "do", "does", "i", "me", "my", "mine", "we", "our", "you", "your", "he", "she", "it", "they",
        "them", "his", "her", "their", "what", "when", "where", "who", "whom", "why", "how", "which", "that", "this", "these",
        "those", "have", "has", "had", "any", "anything", "something", "tell", "remind", "last", "ever", "there", "can", "could",
        "should", "would", "will", "need", "much", "many", "s", "t", "don", "not", "so", "if", "than", "then", "up", "out",
    )

    fun keywords(text: String): List<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}£]+")).filter { it.length >= 2 && it !in STOP }.distinct()

    fun isStop(word: String) = word.lowercase() in STOP

    /** FTS4 MATCH expression: prefix terms OR-ed; FTS4 has no ranking, so items are scored in Kotlin. */
    fun ftsMatch(keywords: List<String>): String? =
        keywords.map { it.replace(Regex("[^\\p{L}\\p{N}]"), "") }.filter { it.length >= 2 }.takeIf { it.isNotEmpty() }
            ?.joinToString(" OR ") { "$it*" }

    /** FTS4 phrase query for an alias ("Kemp Town" → "\"kemp town\""). */
    fun ftsPhrase(alias: String): String? =
        alias.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim().replace(Regex("\\s+"), " ")
            .takeIf { it.length >= 2 }?.let { "\"$it\"" }

    /** Distinct keyword hits (prefix match on tokens) + bonus for an exact multi-word phrase. */
    fun score(text: String, keywords: List<String>, phrase: String?): Double {
        val tokens = text.lowercase().split(Regex("[^\\p{L}\\p{N}£]+")).filter { it.isNotEmpty() }
        val hits = keywords.count { k -> tokens.any { it.startsWith(k) } }
        val bonus = if (phrase != null && phrase.length > 4 && text.lowercase().contains(phrase.lowercase())) 2.0 else 0.0
        return hits + bonus
    }
}
