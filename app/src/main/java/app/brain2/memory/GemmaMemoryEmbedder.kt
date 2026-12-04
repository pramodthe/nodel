package app.brain2.memory

import app.brain2.retrieval.GemmaEmbedder
import io.github.pramodthe.relatememory.providers.Embedder
import io.github.pramodthe.relatememory.providers.LLMException

/**
 * Brain2's EmbeddingGemma (on the phone, 256 numbers per text) as the memory library's embedder.
 *
 * A memory file is tied to this embedder's [name] and size. Texts are embedded as documents; a search question is
 * embedded with EmbeddingGemma's own question prompt ([separateQueries]). Measured on the phone (2026-11-30): with the
 * document prompt for questions, filler such as "Got it." scored close to every question (0.46 to 0.64) and outranked
 * the right message for "where is 3 little street"; with the question prompt the right message came first for every
 * test question, and filler fell to 0.28 to 0.42.
 *
 * @param gemma Brain2's embedder; its model file must be on the phone (downloaded at onboarding).
 */
class GemmaMemoryEmbedder(private val gemma: GemmaEmbedder) : Embedder {
    /** "embeddinggemma-300m@256". */
    override val name: String = gemma.modelId

    /** Returns 256. */
    override suspend fun dimensions(): Int = gemma.dims

    /**
     * Returns the vectors of [texts], e.g. listOf("I live in Hove"), in the same order, each of length 1. Empty in,
     * empty out.
     *
     * @throws LLMException If the embedding model is not on the phone yet.
     */
    /** True: a search question is embedded with [embedQuery], not as a document. */
    override val separateQueries: Boolean get() = true

    /**
     * Returns the vector of a search question, e.g. "where is the spare key", with EmbeddingGemma's question prompt.
     *
     * @throws LLMException If the embedding model is not on the phone yet.
     */
    override suspend fun embedQuery(text: String): List<Double> {
        if (!gemma.isAvailable()) throw LLMException("EmbeddingGemma is not on this phone yet")
        return gemma.embedQuery(text.ifBlank { " " }).map { it.toDouble() }
    }

    override suspend fun embedMany(texts: List<String>): List<List<Double>> {
        if (texts.isEmpty()) return emptyList()
        if (!gemma.isAvailable()) throw LLMException("EmbeddingGemma is not on this phone yet")
        return texts.map { t -> gemma.embedDocument(t.ifBlank { " " }).map { it.toDouble() } }
    }
}
