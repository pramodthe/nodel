package app.brain2.core.ai

import android.content.Context
import app.brain2.core.ai.engine.Engine
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

interface Embedder {
    val modelId: String
    val dims: Int
    fun isAvailable(): Boolean
    suspend fun embedDocument(text: String): FloatArray
    suspend fun embedQuery(text: String): FloatArray
    /** The vectors of several documents, in order; one request where the model allows it. */
    suspend fun embedDocuments(texts: List<String>): List<FloatArray> = texts.map { embedDocument(it) }
}

/**
 * LFM2.5-Embedding-350M (Liquid AI) on the phone: 1,024 numbers per text, normalised by the model, through llama.cpp's
 * server in an engine process of its own ([Engine.EMBED]), on the NPU, else the CPU.
 *
 * Measured on the phone (2026-12-06): a 380-token note in 41 ms on the NPU (462 ms on the CPU), a question in 23 ms.
 * "where does my brother live?" scored 0.43 (cosine) against "My brother Tom lives in Manchester." and at most 0.06
 * against unrelated notes and "Got it." Texts are prefixed "document: " or "query: ", as the model was trained. The model
 * file lives in filesDir/models (downloaded at onboarding, never in the APK). Very long texts are cut to
 * [MAX_CHARS] characters.
 */
class LfmEmbedder(private val context: Context) : Embedder {
    override val modelId = "lfm2.5-embedding-350m@1024"
    override val dims = 1024
    val modelFile = File(context.filesDir, "models/$MODEL_FILE")
    private val lock = Mutex()
    @Volatile private var ready = false

    override fun isAvailable() = modelFile.length() > MIN_BYTES

    override suspend fun embedDocument(text: String) = embed(listOf("document: " + text.take(MAX_CHARS))).first()
    override suspend fun embedQuery(text: String) = embed(listOf("query: " + text.take(MAX_CHARS))).first()
    override suspend fun embedDocuments(texts: List<String>) =
        if (texts.isEmpty()) emptyList() else texts.chunked(BATCH).flatMap { c -> embed(c.map { "document: " + it.take(MAX_CHARS) }) }

    /** Stops the engine and frees the model's memory. */
    suspend fun close() { Engine.EMBED.stop(context); ready = false }

    private suspend fun embed(inputs: List<String>): List<FloatArray> = lock.withLock {
        withContext(Dispatchers.IO) {
            ensure()
            val body = buildJsonObject { put("input", JsonArray(inputs.map { JsonPrimitive(it) })) }.toString()
            val (code, text) = try {
                Engine.EMBED.request("POST", "/v1/embeddings", body, TIME_LIMIT_MS)
            } catch (e: IOException) {
                ready = false   // the engine went away (crash or low memory): load again next time
                throw AiException(AiFailure.OTHER, e)
            }
            if (code == 401) ready = false
            if (code !in 200..299) throw AiException(AiFailure.OTHER, IOException("embedder answered HTTP $code: ${text.take(200)}"))
            val data = Json.parseToJsonElement(text).jsonObject["data"]?.jsonArray ?: throw AiException(AiFailure.OTHER, IOException("no data"))
            data.sortedBy { it.jsonObject["index"]?.jsonPrimitive?.intOrNull ?: 0 }.map { d ->
                val v = d.jsonObject["embedding"]!!.jsonArray
                Vectors.normalize(FloatArray(v.size) { v[it].jsonPrimitive.float })
            }
        }
    }

    private suspend fun ensure() {
        if (ready) return
        if (!isAvailable()) throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MODEL_FILE is not downloaded"))
        Engine.EMBED.load(context, listOf("-m", modelFile.path, "--embedding", "--pooling", "cls", "-c", "$CONTEXT", "-b", "$CONTEXT",
            "-ub", "$CONTEXT", "-np", "1"), LocalLlm.UNITS, LOAD_TIMEOUT_MS, TAG)
            ?: throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MODEL_FILE failed to load"))
        ready = true
    }

    companion object {
        const val TAG = "Brain2Embed"
        const val MODEL_FILE = "LFM2.5-Embedding-350M-Q8_0.gguf"
        /** Hugging Face source of [MODEL_FILE]. */
        const val MODEL_REPO = "LiquidAI/LFM2.5-Embedding-350M-GGUF"
        private const val MIN_BYTES = 300_000_000L
        // One request holds the whole input in one batch, so the batch is the context.
        private const val CONTEXT = 8192
        // About 5,000 tokens of English: inside the batch with room to spare.
        private const val MAX_CHARS = 20_000
        private const val BATCH = 16
        private const val LOAD_TIMEOUT_MS = 60_000L
        private const val TIME_LIMIT_MS = 60_000
    }
}

/** Vector helpers: normalising, and storing a vector as bytes (little-endian floats). */
object Vectors {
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
