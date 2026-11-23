package app.brain2.retrieval

import android.content.Context
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder.EmbeddingType
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder.TextFormatContext
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder.TextRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

interface Embedder {
    val modelId: String
    val dims: Int
    fun isAvailable(): Boolean
    suspend fun embedDocument(text: String): FloatArray
    suspend fun embedQuery(text: String): FloatArray
}

/**
 * EmbeddingGemma 300M via MediaPipe TextEmbedder (decision: bench/results/day1/summary.md §5.3).
 * 768-d output is Matryoshka-truncated to 256 dims and L2-normalised. The model file lives in
 * filesDir/models (downloaded at onboarding, never bundled in the APK).
 */
class GemmaEmbedder(private val context: Context) : Embedder {
    override val modelId = "embeddinggemma-300m@256"
    override val dims = 256

    private val lock = Mutex()
    private var embedder: TextEmbedder? = null

    fun modelFile(): File? = File(context.filesDir, "models").listFiles()
        ?.firstOrNull { it.name.startsWith("embedding_gemma") && it.name.endsWith(".task") }

    override fun isAvailable() = modelFile() != null

    private val docCtx = TextFormatContext.builder().setTaskType(EmbeddingType.RETRIEVAL_DOCUMENT)
        .setRole(TextRole.DOCUMENT).setTitle("none").build()
    private val queryCtx = TextFormatContext.builder().setTaskType(EmbeddingType.RETRIEVAL_QUERY)
        .setRole(TextRole.QUERY).build()

    override suspend fun embedDocument(text: String) = embed(text, docCtx)
    override suspend fun embedQuery(text: String) = embed(text, queryCtx)

    private suspend fun embed(text: String, ctx: TextFormatContext): FloatArray = withContext(Dispatchers.Default) {
        lock.withLock {
            val e = embedder ?: TextEmbedder.createFromFile(context, modelFile() ?: error("embedding model missing")).also { embedder = it }
            val full = e.embed(text, ctx).embeddingResult().embeddings().first().floatEmbedding()
            normalize(full.copyOf(dims))
        }
    }

    fun close() { embedder?.close(); embedder = null }

    companion object {
        fun normalize(v: FloatArray): FloatArray {
            var s = 0f; for (x in v) s += x * x
            val n = sqrt(s); if (n == 0f) return v
            return FloatArray(v.size) { v[it] / n }
        }
        fun toBytes(v: FloatArray): ByteArray =
            ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { asFloatBuffer().put(v) }.array()
        fun fromBytes(b: ByteArray): FloatArray =
            FloatArray(b.size / 4).also { ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
    }
}
