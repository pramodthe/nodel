package app.nodel.core.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import app.nodel.core.ai.engine.Engine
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * A Liquid model on the phone that takes a photo or a recording with its instruction ([LocalVlm] for meal photos,
 * [LocalOmni] for the text in photos and for voice). Each runs in llama.cpp's server in an engine process of its own:
 * the language model on the NPU, the image and audio part (the "mmproj" file) on the CPU.
 *
 * Photos and recordings come now and then, so the engine starts on the first request and stops after [IDLE_MS]
 * without another, instead of keeping the model loaded next to the others. One request at a time. Everything is sent to
 * the engine on the phone's own 127.0.0.1; a photo is downscaled and re-encoded first (no location or camera data).
 *
 * @param engine The engine process this model runs in, e.g. [Engine.OMNI].
 * @param modelFileName The model's file in `files/models/`, e.g. "LFM3-Omni-2B-Q4_0.gguf".
 * @param mmprojFileName Its image and audio part, e.g. "mmproj-LFM3-Omni-2B-Q8_0.gguf".
 * @param minBytes, minMmprojBytes Below these sizes a file counts as not (fully) on the phone.
 * @param contextSize The engine's context in tokens, e.g. 8192.
 * @param tag The log tag, e.g. "NodelOmni".
 */
abstract class MediaModel(
    protected val context: Context,
    private val engine: Engine,
    modelFileName: String,
    mmprojFileName: String,
    private val minBytes: Long,
    private val minMmprojBytes: Long,
    private val contextSize: Int,
    protected val tag: String,
) {
    val modelFile = File(context.filesDir, "models/$modelFileName")
    val mmprojFile = File(context.filesDir, "models/$mmprojFileName")
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var ready = false
    @Volatile private var idle: Job? = null

    fun isInstalled() = modelFile.length() > minBytes && mmprojFile.length() > minMmprojBytes

    /**
     * Answers [prompt] about [photo], following [grammar] when given (e.g. JSON of one shape).
     *
     * @param photo The photo, any size: it is downscaled to [maxSide] pixels first.
     * @param prompt What to do with it, e.g. the meal-estimate prompt.
     * @param grammar A GBNF grammar for the answer, or null for free text.
     * @param maxSide The longest side the photo is sent at, e.g. 768 for a meal, 1024 for a page of text.
     * @return The answer text and how long it took, in ms.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't on the phone or won't load; OTHER if the request fails.
     */
    suspend fun ask(photo: Bitmap, prompt: String, grammar: String? = null, maxTokens: Int = 600, maxSide: Int = PHOTO_SIDE): Pair<String, Long> =
        request(buildJsonObject {
            put("type", "image_url")
            put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64," + jpegBase64(photo, maxSide)) })
        }, prompt, grammar, maxTokens)

    /**
     * Starts the engine now, if it isn't running, so a request soon after doesn't wait for it to load (2–4 s), e.g.
     * while the user is still speaking. It stops again after [IDLE_MS] without a request.
     *
     * @throws AiException MODEL_UNAVAILABLE if the model isn't on the phone or won't load.
     */
    suspend fun warmUp() = lock.withLock { withContext(Dispatchers.IO) { idle?.cancel(); ensure(); stopWhenIdle() } }

    /**
     * One request to the engine: [media] (an `image_url` or `input_audio` part) and then the instruction.
     *
     * @param prompt The instruction after the media; null sends the media alone.
     * @param system The system message; null sends none.
     * @return The answer text and how long it took, in ms.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't on the phone or won't load; OTHER if the request fails.
     */
    protected suspend fun request(
        media: JsonObject, prompt: String?, grammar: String?, maxTokens: Int, system: String? = AiClient.SYSTEM, textFirst: Boolean = false,
    ): Pair<String, Long> = lock.withLock {
        withContext(Dispatchers.IO) {
            idle?.cancel()
            ensure()
            val t0 = System.currentTimeMillis()
            val body = buildJsonObject {
                put("messages", buildJsonArray {
                    if (system != null) add(buildJsonObject { put("role", "system"); put("content", system) })
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            // Most models take the media first; a model trained the other way round (GUI-Owl) asks for [textFirst].
                            if (textFirst && prompt != null) add(buildJsonObject { put("type", "text"); put("text", prompt) })
                            add(media)
                            if (!textFirst && prompt != null) add(buildJsonObject { put("type", "text"); put("text", prompt) })
                        })
                    })
                })
                put("temperature", 0); put("max_tokens", maxTokens)
                if (grammar != null) put("grammar", grammar)
            }.toString()
            val (code, text) = try {
                engine.request("POST", "/v1/chat/completions", body, TIME_LIMIT_MS)
            } catch (e: IOException) {
                ready = false
                throw AiException(AiFailure.OTHER, e)
            } finally {
                stopWhenIdle()
            }
            if (code == 401) ready = false
            if (code !in 200..299) throw AiException(AiFailure.OTHER, IOException("${engine.name} engine answered HTTP $code: ${text.take(200)}"))
            val content = Json.parseToJsonElement(text).jsonObject["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            LocalLlm.answerOnly(content) to (System.currentTimeMillis() - t0)
        }
    }

    /**
     * Runs [block] with the engine started, one request at a time like [request]: for calls that aren't a chat
     * completion, such as speech.
     *
     * @throws AiException MODEL_UNAVAILABLE if the model isn't on the phone or won't load; OTHER if the engine can't be reached.
     */
    protected suspend fun <T> withEngine(block: suspend (Engine) -> T): T = lock.withLock {
        withContext(Dispatchers.IO) {
            idle?.cancel()
            ensure()
            try {
                block(engine)
            } catch (e: IOException) {
                ready = false
                throw AiException(AiFailure.OTHER, e)
            } finally {
                stopWhenIdle()
            }
        }
    }

    // Stops the engine after IDLE_MS without another request, freeing its memory.
    private fun stopWhenIdle() {
        idle?.cancel()
        idle = scope.launch {
            delay(IDLE_MS)
            lock.withLock { engine.stop(context); ready = false }
            Log.i(tag, "${engine.name} engine stopped after ${IDLE_MS / 1000} s idle")
        }
    }

    private suspend fun ensure() {
        if (ready) return
        if (!isInstalled()) throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("${modelFile.name} is not on the phone"))
        // The image and audio part runs on the CPU (speech is made there), with fewer threads than the phone has cores:
        // llama.cpp's threads wait for each other at every step, so with one per core, a single core busy elsewhere
        // (the Live screen) stalled them all, and 4.3 s of speech took 110 s to make, in chunks.
        val threads = speechThreads()
        engine.load(context, listOf("-m", modelFile.path, "--mmproj", mmprojFile.path, "--mmproj-device", "none",
            "-c", "$contextSize", "-np", "1", "--reasoning", "off", "-t", "$threads", "-tb", "$threads"), units(), LOAD_TIMEOUT_MS, tag)
            ?: throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("${modelFile.name} failed to load"))
        ready = true
    }

    /** Where the model may run, in order of preference: the NPU, then the CPU ([LocalLlm.UNITS]). */
    protected open fun units(): List<Pair<String, List<String>>> = LocalLlm.UNITS

    protected fun jpegBase64(photo: Bitmap, maxSide: Int): String {
        val scale = minOf(1f, maxSide.toFloat() / maxOf(photo.width, photo.height))
        val small = if (scale < 1f) Bitmap.createScaledBitmap(photo, (photo.width * scale).toInt(), (photo.height * scale).toInt(), true) else photo
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    companion object {
        /** The longest side a photo is sent at unless the caller asks for more. */
        const val PHOTO_SIDE = 768
        /** An engine with no request for this long is stopped. */
        const val IDLE_MS = 90_000L
        private const val LOAD_TIMEOUT_MS = 90_000L
        /** Cores left free for the screen, the microphone and the sound while a model works on the CPU. */
        private const val CORES_LEFT = 2

        /** The CPU threads a media model's engine runs: the phone's cores less [CORES_LEFT], at least two. */
        internal fun speechThreads(cores: Int = Runtime.getRuntime().availableProcessors()) = maxOf(2, cores - CORES_LEFT)
        private const val TIME_LIMIT_MS = 120_000
    }
}
