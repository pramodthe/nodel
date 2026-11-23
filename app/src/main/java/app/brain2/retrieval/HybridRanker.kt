package app.brain2.retrieval

import app.brain2.data.ChunkSource
import app.brain2.data.Embedding
import app.brain2.data.FactSource
import app.brain2.data.Brain2Database
import app.brain2.extract.EntityResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Exact brute-force vector index over one contiguous FloatArray (design.md §7.5; 10k×256 ≈ 2 ms on device).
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
        val rows = db.embeddings().all(modelId).filter { it.dims == dims }
        val d = FloatArray(rows.size * dims)
        rows.forEachIndexed { i, e -> app.brain2.retrieval.GemmaEmbedder.fromBytes(e.vector).copyInto(d, i * dims) }
        data = d
        refs = rows.map { SourceRef(if (it.ownerKind == Embedding.Owner.FACT) SourceRef.Kind.FACT else SourceRef.Kind.CHUNK, it.ownerId) }.toTypedArray()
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

data class RetrievalTrace(
    val ranks: Map<String, Int>,
    val graphDepth: Int?,
    val entityPath: List<String>,
    val score: Double,
)

data class RankedResult(
    val ref: SourceRef,
    val noteId: Long,
    val date: LocalDate?,
    val fact: FactSource?,
    val chunk: ChunkSource?,
    val trace: RetrievalTrace,
)

data class Query(
    val text: String,
    val entities: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    val start: LocalDate? = null,
    val end: LocalDate? = null,
    val intent: String? = null,
) {
    /** "Who is X?" — the note that introduces someone is usually the oldest mention. */
    val isPeople get() = intent == "people" || Regex("^\\s*(who is|who's|who was)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
}

/**
 * Hybrid retrieval (design.md §7): vector + lexical (FTS4) + graph (two-hop CTE), fused with weighted RRF,
 * then time-filtered or recency-decayed. Each signal can be switched off for the B2 baselines.
 */
class HybridRanker(
    private val db: Brain2Database,
    private val embedder: Embedder,
    private val index: VectorIndex,
    var weights: RankerWeights = RankerWeights(),
    /** Graph signal source: Cypher on the context graph; Room's recursive CTE is only a fallback. */
    private val contextGraph: app.brain2.graph.ContextGraph? = null,
) {
    data class Signals(val vector: Boolean = true, val lexical: Boolean = true, val graph: Boolean = true)

    suspend fun rank(q: Query, k: Int = 12, signals: Signals = Signals(), today: LocalDate = LocalDate.now()): List<RankedResult> {
        val lists = LinkedHashMap<String, List<Fusion.Ranked>>()
        val depthOf = HashMap<Long, Int>()
        val seedNames = HashMap<Long, String>()

        // ---- graph: seed entities named in the question (parser output + alias scan of the raw question) ----
        if (signals.graph) {
            val aliases = db.retrieval().aliases()
            val qNorm = " " + EntityResolver.normalize(q.text) + " "
            val wanted = q.entities.map { EntityResolver.normalize(it) }.toSet()
            aliases.filter { a ->
                val n = a.normalizedAlias.removePrefix("rel:")
                n.length >= 2 && (n in wanted || qNorm.contains(" $n "))
            }.forEach { seedNames[it.entityId] = it.canonicalName }
            if (seedNames.isNotEmpty()) {
                val hops = contextGraph?.let { cg -> runCatching { cg.twoHopFacts(seedNames.keys.toList()) }.getOrNull() }
                    ?: db.graph().twoHopFacts(seedNames.keys.toList())
                hops.forEach { depthOf[it.id] = it.depth }
                val facts = db.retrieval().facts(hops.map { it.id }).associateBy { it.id }
                // Mentions: chunks of notes whose text names a seed entity are depth-0 graph hits too
                // (an introduction like "my contact there is Gemma" may never become a fact).
                // Entities one hop away ("Daniel" → his sister "Rosa") contribute their mentions at depth 1.
                val entityDepth = HashMap<Long, Int>()
                seedNames.keys.forEach { entityDepth[it] = 0 }
                db.graph().oneHopEntities(seedNames.keys.toList()).forEach { entityDepth.putIfAbsent(it.id, it.depth) }
                val noteDepth = HashMap<Long, Int>()
                aliases.filter { it.entityId in entityDepth && !it.normalizedAlias.startsWith("rel:") }.forEach { a ->
                    val d = entityDepth.getValue(a.entityId)
                    Lexical.ftsPhrase(a.alias)?.let { db.retrieval().ftsNoteIds(it) }.orEmpty()
                        .forEach { n -> noteDepth.merge(n, d, ::minOf) }
                }
                val mentionChunks = if (noteDepth.isEmpty()) emptyList() else db.retrieval().chunksForNotes(noteDepth.keys.toList())
                data class G(val ref: SourceRef, val depth: Int, val date: String)
                val items = hops.filter { it.id in facts }.map { G(SourceRef(SourceRef.Kind.FACT, it.id), it.depth, facts.getValue(it.id).let { f -> f.factDate ?: f.noteDate }) } +
                    mentionChunks.map { G(SourceRef(SourceRef.Kind.CHUNK, it.id), noteDepth.getValue(it.noteId), it.noteDate) }
                val byDate = if (q.isPeople) compareBy<G> { it.date } else compareByDescending<G> { it.date }
                lists[Fusion.GRAPH] = items.sortedWith(compareBy<G> { it.depth }.then(byDate))
                    .map { Fusion.Ranked(it.ref, Fusion.depthBoost(it.depth)) }
            }
        }

        // ---- lexical: FTS4 candidate notes, items scored by keyword hits + phrase bonus ----
        if (signals.lexical) {
            val kws = (q.keywords.flatMap { Lexical.keywords(it) } + Lexical.keywords(q.text)).filterNot { Lexical.isStop(it) }.distinct()
            Lexical.ftsMatch(kws)?.let { match ->
                val noteIds = db.retrieval().ftsNoteIds(match)
                if (noteIds.isNotEmpty()) {
                    val phrase = q.keywords.takeIf { it.size >= 2 }?.joinToString(" ")
                    val items = db.retrieval().factsForNotes(noteIds).map { SourceRef(SourceRef.Kind.FACT, it.id) to Lexical.score(it.summary + " " + it.quote, kws, phrase) } +
                        db.retrieval().chunksForNotes(noteIds).map { SourceRef(SourceRef.Kind.CHUNK, it.id) to Lexical.score(it.text, kws, phrase) }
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
        // Hydrate (also enforces exclusions: only accepted facts from live notes come back).
        val facts = db.retrieval().facts(fused.filter { it.ref.kind == SourceRef.Kind.FACT }.map { it.ref.id }).associateBy { it.id }
        val chunks = db.retrieval().chunks(fused.filter { it.ref.kind == SourceRef.Kind.CHUNK }.map { it.ref.id }).associateBy { it.id }
        fun dateOf(r: SourceRef): LocalDate? = when (r.kind) {
            SourceRef.Kind.FACT -> facts[r.id]?.let { parse(it.factDate) ?: parse(it.noteDate) }
            SourceRef.Kind.CHUNK -> chunks[r.id]?.let { parse(it.noteDate) }
        }
        val live = fused.filter { (it.ref.kind == SourceRef.Kind.FACT && it.ref.id in facts) || (it.ref.kind == SourceRef.Kind.CHUNK && it.ref.id in chunks) }
        val final = Fusion.finalize(live, ::dateOf, today, weights, q.start, q.end).take(k)

        val entitiesByFact = db.retrieval().entitiesForFacts(final.filter { it.ref.kind == SourceRef.Kind.FACT }.map { it.ref.id }).groupBy { it.factId }
        return final.map { s ->
            val f = if (s.ref.kind == SourceRef.Kind.FACT) facts[s.ref.id] else null
            val c = if (s.ref.kind == SourceRef.Kind.CHUNK) chunks[s.ref.id] else null
            val depth = if (f != null) depthOf[f.id] else null
            val names = f?.let { entitiesByFact[it.id]?.map { e -> e.name } }.orEmpty()
            val path = buildList {
                if (depth != null) {
                    addAll(seedNames.values.filter { it in names }.ifEmpty { seedNames.values.take(1) })
                    if (depth > 0) addAll(names.filter { it !in seedNames.values }.take(2))
                }
                if (f != null) add("${f.type}: ${f.summary}")
            }
            RankedResult(s.ref, f?.noteId ?: c!!.noteId, dateOf(s.ref), f, c, RetrievalTrace(s.ranks, depth, path, s.score))
        }
    }

    private fun parse(s: String?) = s?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
}
