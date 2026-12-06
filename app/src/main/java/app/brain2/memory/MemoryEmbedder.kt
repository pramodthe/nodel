package app.brain2.memory

import io.github.pramodthe.relatememory.providers.Embedder
import io.github.pramodthe.relatememory.providers.LLMException

/**
 * Nodel's embedder (LFM2.5-Embedding on the phone, 1,024 numbers per text) as the memory library's embedder.
 *
 * A memory file is tied to this embedder's [name] and size (see Brain2Memory for a change of model). Texts are embedded
 * as documents; a search question is embedded as a query ([separateQueries]), as the model was trained.
 *
 * @param embedder Nodel's embedder; its model file must be on the phone (downloaded at onboarding).
 */
class MemoryEmbedder(private val embedder: app.brain2.core.ai.Embedder) : Embedder {
    /** e.g. "lfm2.5-embedding-350m@1024". */
    override val name: String = embedder.modelId

    /** e.g. 1024. */
    override suspend fun dimensions(): Int = embedder.dims

    /**
     * Returns the vectors of [texts], e.g. listOf("I live in Hove"), in the same order, each of length 1. Empty in,
     * empty out.
     *
     * @throws LLMException If the embedding model is not on the phone yet.
     */
    override suspend fun embedMany(texts: List<String>): List<List<Double>> {
        if (texts.isEmpty()) return emptyList()
        if (!embedder.isAvailable()) throw LLMException("The embedding model is not on this phone yet")
        return embedder.embedDocuments(texts.map { it.ifBlank { " " } }).map { v -> v.map { it.toDouble() } }
    }

    /** True: a search question is embedded with [embedQuery], not as a document. */
    override val separateQueries: Boolean get() = true

    /**
     * Returns the vector of a search question, e.g. "where is the spare key".
     *
     * @throws LLMException If the embedding model is not on the phone yet.
     */
    override suspend fun embedQuery(text: String): List<Double> {
        if (!embedder.isAvailable()) throw LLMException("The embedding model is not on this phone yet")
        return embedder.embedQuery(text.ifBlank { " " }).map { it.toDouble() }
    }
}
