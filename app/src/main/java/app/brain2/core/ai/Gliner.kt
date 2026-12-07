package app.brain2.core.ai

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * GLiNER2.5 base on the phone's CPU: finds the people, organizations, places and other things a text names ("Rosa",
 * "Halcyon", "Kemp Town"), for the labels given with each call. Memory uses it to list what a note names before d1
 * decides the facts (`memory/LfmExtraction`). It marks spans of the text, so a name is always words of the text.
 *
 * The model (`fastino/gliner2.5-base-v1`, 194M parameters, Apache 2.0, 780 MB) runs through gliner-rs (Apache 2.0, on
 * candle) in Nodel's own native library (`native/nodel-gliner`, built by `scripts/build-gliner-android.sh`), in this
 * process, on [THREADS] CPU cores. It loads on the first request and is freed after [IDLE_MS] without another. One
 * request at a time. Without the model's files or the library it isn't [isInstalled], and LFM3 lists the things instead.
 *
 * Each sentence is read on its own, and a long run without punctuation (a voice note) in pieces of [PIECE_WORDS] words:
 * the model misses spans in long inputs.
 */
class Gliner(context: Context) {
    /** One span the model found: its words as written, its label (e.g. "PERSON") and the model's confidence, 0..1. */
    data class Span(val text: String, val label: String, val confidence: Double)

    /** The folder of the model's four files, in `files/models/`. */
    val dir = File(context.filesDir, "models/$DIR")
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var handle = 0L
    @Volatile private var idle: Job? = null

    /** True when the model's files are complete and the native library loads. */
    fun isInstalled(): Boolean = FILES.all { (name, bytes) -> File(dir, name).length() == bytes } && library

    /**
     * The spans of [text] for [labels], e.g. labels {"PERSON": "A person named in the message, e.g. Ana"}.
     *
     * @param labels Each label with a short description of what it covers (the model reads both).
     * @param threshold The lowest confidence kept, e.g. 0.5.
     * @return The spans, sentence by sentence; empty if it names nothing.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't on the phone or won't load; OTHER if a call fails.
     */
    suspend fun entities(text: String, labels: Map<String, String>, threshold: Float = 0.5f): List<Span> = lock.withLock {
        withContext(Dispatchers.Default) {
            idle?.cancel()
            try {
                if (handle == 0L) load()
                val labelJson = buildJsonObject { labels.forEach { (k, v) -> put(k, v) } }.toString()
                pieces(text).flatMap { piece ->
                    val out = try { nativeEntities(handle, piece, labelJson, threshold) } catch (e: IllegalStateException) {
                        throw AiException(AiFailure.OTHER, e)
                    }
                    parse(out)
                }
            } finally {
                stopWhenIdle()
            }
        }
    }

    private fun load() {
        if (!isInstalled()) throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$DIR is not on the phone"))
        // candle sizes its thread pool once, from this variable, on its first use.
        runCatching { android.system.Os.setenv("RAYON_NUM_THREADS", "$THREADS", false) }
        val t0 = SystemClock.elapsedRealtime()
        handle = try { nativeLoad(dir.path, false) } catch (e: IllegalStateException) {
            throw AiException(AiFailure.MODEL_UNAVAILABLE, e)
        }
        Log.i(TAG, "GLiNER2.5 loaded in ${SystemClock.elapsedRealtime() - t0} ms")
    }

    // The model is 780 MB in memory: freed when no note has needed it for a while.
    private fun stopWhenIdle() {
        idle = scope.launch {
            delay(IDLE_MS)
            lock.withLock { if (handle != 0L) { nativeFree(handle); handle = 0L; Log.i(TAG, "GLiNER2.5 freed") } }
        }
    }

    companion object {
        const val TAG = "Brain2Gliner"
        const val DIR = "gliner2.5-base-v1"
        const val REPO = "fastino/gliner2.5-base-v1"
        /** The revision tested in Nodel (bench/extraction/summary.md). */
        const val REVISION = "07d99c0ba5d15cb3b24e0a236fa99bdd4ef87a5c"
        /** The model's files, each with its exact size in bytes. */
        val FILES = listOf("config.json" to 4_103L, "encoder_config/config.json" to 857L, "tokenizer.json" to 8_341_713L,
            "model.safetensors" to 774_366_564L)
        const val IDLE_MS = 90_000L
        const val THREADS = 4
        const val PIECE_WORDS = 80

        private val library: Boolean by lazy {
            runCatching { System.loadLibrary("nodel_gliner") }.onFailure { Log.w(TAG, "no native GLiNER library: ${it.message}") }.isSuccess
        }

        /** [text] in the pieces the model reads: its sentences, a long one cut every [PIECE_WORDS] words. */
        fun pieces(text: String): List<String> =
            text.split(Regex("(?<=[.!?;])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }.flatMap { s ->
                val words = s.split(Regex("\\s+"))
                if (words.size <= PIECE_WORDS) listOf(s) else words.chunked(PIECE_WORDS).map { it.joinToString(" ") }
            }

        /** gliner-rs's answer, {"entities": {"PERSON": [{"text": "Rosa", "confidence": 0.99, …}]}}, as spans. */
        fun parse(json: String): List<Span> {
            val entities = (Json.parseToJsonElement(json) as? JsonObject)?.get("entities") as? JsonObject ?: return emptyList()
            return entities.flatMap { (label, found) ->
                (found as? JsonArray).orEmpty().mapNotNull { e ->
                    when (e) {
                        is JsonObject -> (e["text"] as? JsonPrimitive)?.contentOrNull?.let { t ->
                            Span(t, label, (e["confidence"] as? JsonPrimitive)?.doubleOrNull ?: 1.0)
                        }
                        is JsonPrimitive -> e.contentOrNull?.let { Span(it, label, 1.0) }
                        else -> null
                    }
                }
            }
        }

        @JvmStatic private external fun nativeLoad(dir: String, fp16: Boolean): Long
        @JvmStatic private external fun nativeEntities(handle: Long, text: String, labelsJson: String, threshold: Float): String
        @JvmStatic private external fun nativeFree(handle: Long)
    }
}
