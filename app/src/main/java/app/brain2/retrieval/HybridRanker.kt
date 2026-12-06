package app.brain2.retrieval

import app.brain2.core.ai.Vectors
import app.brain2.core.ai.Embedder
import app.brain2.core.data.ChunkSource
import app.brain2.core.data.Embedding
import app.brain2.core.data.Brain2Database
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Exact brute-force vector index over one contiguous FloatArray (design.md §7.5; 10k×256 ≈ 2 ms on device, so about 8 ms at 1,024).
 * Reloads lazily when the embedding count for the model changes.
 */
class VectorIndex(private val db: Brain2Database, private val modelId: String, private val dims: Int) {
    private val lock = Mutex()
    private var data = FloatArray(0)
    private var refs = emptyArray<SourceRef>()
    private var loadedCount = -1

    data class Hit(val ref: SourceRef, val score: Float)

    private suspend fun ensureLoaded() {
        val count = db.retrieval().embeddingCount(modelId)
        if (count == loadedCount) return
        val rows = db.embeddings().all(modelId).filter { it.dims == dims && it.ownerKind == Embedding.Owner.CHUNK }
        val d = FloatArray(rows.size * dims)
        rows.forEachIndexed { i, e -> Vectors.fromBytes(e.vector).copyInto(d, i * dims) }
        data = d
        refs = rows.map { SourceRef(SourceRef.Kind.CHUNK, it.ownerId) }.toTypedArray()
        loadedCount = count
    }

    suspend fun topK(q: FloatArray, k: Int): List<Hit> = withContext(Dispatchers.Default) {
        lock.withLock {
            ensureLoaded()
            val n = refs.size
            val scores = FloatArray(n)
            for (i in 0 until n) { var s = 0f; val off = i * dims; for (j in 0 until dims) s += data[off + j] * q[j]; scores[i] = s }
            scores.indices.sortedByDescending { scores[it] }.take(k).map { Hit(refs[it], scores[it]) }
        }
    }

    val size get() = refs.size
}

/** How a result was found: its rank in each signal ("vector", "lexical") and its fused score. */
data class RetrievalTrace(
    val ranks: Map<String, Int>,
    val score: Double,
)

/** One piece of a note that matches a question: where it is from, its date and its text. */
data class RankedResult(
    val ref: SourceRef,
    val noteId: Long,
    val date: LocalDate?,
    val chunk: ChunkSource,
    val trace: RetrievalTrace,
)

data class Query(
    val text: String,
    val entities: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    val start: LocalDate? = null,
    val end: LocalDate? = null,
    val intent: String? = null,
)

/**
 * Finds the pieces of the user's notes that bear on a question: by meaning (vectors) and by words (FTS4), fused with
 * weighted reciprocal-rank fusion, then filtered by the question's dates or decayed by age. Entities, facts and what
 * changed come from long-term memory, not from here.
 */
class HybridRanker(
    private val db: Brain2Database,
    private val embedder: Embedder,
    private val index: VectorIndex,
    var weights: RankerWeights = RankerWeights(),
) {
    data class Signals(val vector: Boolean = true, val lexical: Boolean = true)

    /**
     * Returns the best pieces of notes for [q], best first.
     *
     * @param k The most results, e.g. 12.
     * @param signals Switch a signal off to measure the other alone.
     * @return At most [k] pieces from notes that are not in the trash. Empty if nothing matches.
     */
    suspend fun rank(q: Query, k: Int = 12, signals: Signals = Signals(), today: LocalDate = LocalDate.now()): List<RankedResult> {
        val lists = LinkedHashMap<String, List<Fusion.Ranked>>()

        // ---- lexical: FTS4 candidate notes, pieces scored by keyword hits + phrase bonus ----
        if (signals.lexical) {
            val kws = (q.entities.flatMap { Lexical.keywords(it) } + q.keywords.flatMap { Lexical.keywords(it) } + Lexical.keywords(q.text))
                .filterNot { Lexical.isStop(it) }.distinct()
            Lexical.ftsMatch(kws)?.let { match ->
                val noteIds = db.retrieval().ftsNoteIds(match)
                if (noteIds.isNotEmpty()) {
                    val phrase = q.keywords.takeIf { it.size >= 2 }?.joinToString(" ")
                    val items = db.retrieval().chunksForNotes(noteIds).map { SourceRef(SourceRef.Kind.CHUNK, it.id) to Lexical.score(it.text, kws, phrase) }
                    lists[Fusion.LEXICAL] = items.filter { it.second > 0 }.sortedByDescending { it.second }.take(50).map { Fusion.Ranked(it.first) }
                }
            }
        }

        // ---- vector ----
        if (signals.vector && embedder.isAvailable()) {
            val hits = index.topK(embedder.embedQuery(q.text), weights.vectorTopK)
            lists[Fusion.VECTOR] = hits.map { Fusion.Ranked(it.ref) }
        }

        val fused = Fusion.rrf(lists, weights)
        // Hydrate (also enforces exclusions: only pieces of live notes come back).
        val chunks = db.retrieval().chunks(fused.map { it.ref.id }).associateBy { it.id }
        fun dateOf(r: SourceRef): LocalDate? = chunks[r.id]?.let { parse(it.noteDate) }
        val live = fused.filter { it.ref.id in chunks }
        val final = Fusion.finalize(live, ::dateOf, today, weights, q.start, q.end).take(k)
        return final.map { s -> chunks.getValue(s.ref.id).let { c -> RankedResult(s.ref, c.noteId, dateOf(s.ref), c, RetrievalTrace(s.ranks, s.score)) } }
    }

    private fun parse(s: String?) = s?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
}
