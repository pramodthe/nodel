package app.brain2.core.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import app.brain2.core.ai.engine.Engine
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
 * LFM3-VL-2B (Liquid AI) on the phone: reads a photo and answers about it, in llama.cpp's server in an engine process of
 * its own ([Engine.VL]); the language model's part on the NPU, the image part on the CPU.
 *
 * Photos are occasional, so the engine starts on the first one and stops after [IDLE_MS] without another, instead of
 * keeping 2 GB loaded next to the other models. One photo at a time. The photo is sent to the engine on the phone's
 * own 127.0.0.1, downscaled to [MAX_SIDE] pixels and re-encoded (no location or camera data).
 */
class LocalVlm(private val context: Context) {
    val modelFile = File(context.filesDir, "models/$MODEL_FILE")
    val mmprojFile = File(context.filesDir, "models/$MMPROJ_FILE")
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var ready = false
    @Volatile private var idle: Job? = null

    fun isInstalled() = modelFile.length() > MIN_BYTES && mmprojFile.length() > MIN_MMPROJ_BYTES

    /**
     * Answers [prompt] about [photo], following [grammar] when given (e.g. JSON of one shape).
     *
     * @param photo The photo, any size: it is downscaled to [MAX_SIDE] pixels first.
     * @param prompt What to do with it, e.g. the meal-estimate prompt.
     * @param grammar A GBNF grammar for the answer, or null for free text.
     * @return The answer text and how long it took, in ms.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't downloaded or won't load; OTHER if the request fails.
     */
    suspend fun ask(photo: Bitmap, prompt: String, grammar: String? = null, maxTokens: Int = 600): Pair<String, Long> = lock.withLock {
        withContext(Dispatchers.IO) {
            idle?.cancel()
            ensure()
            val t0 = System.currentTimeMillis()
            val body = buildJsonObject {
                put("messages", buildJsonArray {
                    add(buildJsonObject { put("role", "system"); put("content", AiClient.SYSTEM) })
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            add(buildJsonObject {
                                put("type", "image_url")
                                put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64," + jpegBase64(photo)) })
                            })
                            add(buildJsonObject { put("type", "text"); put("text", prompt) })
                        })
                    })
                })
                put("temperature", 0); put("max_tokens", maxTokens)
                if (grammar != null) put("grammar", grammar)
            }.toString()
            val (code, text) = try {
                Engine.VL.request("POST", "/v1/chat/completions", body, TIME_LIMIT_MS)
            } catch (e: IOException) {
                ready = false
                throw AiException(AiFailure.OTHER, e)
            } finally {
                stopWhenIdle()
            }
            if (code == 401) ready = false
            if (code !in 200..299) throw AiException(AiFailure.OTHER, IOException("vision engine answered HTTP $code: ${text.take(200)}"))
            val content = Json.parseToJsonElement(text).jsonObject["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            LocalLlm.answerOnly(content) to (System.currentTimeMillis() - t0)
        }
    }

    // Stops the engine after IDLE_MS without another photo, freeing its memory.
    private fun stopWhenIdle() {
        idle?.cancel()
        idle = scope.launch {
            delay(IDLE_MS)
            lock.withLock { Engine.VL.stop(context); ready = false }
            Log.i(TAG, "vision engine stopped after ${IDLE_MS / 1000} s idle")
        }
    }

    private suspend fun ensure() {
        if (ready) return
        if (!isInstalled()) throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MODEL_FILE is not downloaded"))
        Engine.VL.load(context, listOf("-m", modelFile.path, "--mmproj", mmprojFile.path, "--mmproj-device", "none",
            "-c", "$CONTEXT", "-np", "1", "--reasoning", "off"), LocalLlm.UNITS, LOAD_TIMEOUT_MS, TAG)
            ?: throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MODEL_FILE failed to load"))
        ready = true
    }

    private fun jpegBase64(photo: Bitmap): String {
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(photo.width, photo.height))
        val small = if (scale < 1f) Bitmap.createScaledBitmap(photo, (photo.width * scale).toInt(), (photo.height * scale).toInt(), true) else photo
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    companion object {
        const val TAG = "Brain2Vision"
        const val MODEL_FILE = "LFM3-VL-2B-Q8_0.gguf"
        const val MMPROJ_FILE = "mmproj-LFM3-VL-2B-Q8_0.gguf"
        /** Hugging Face source of [MODEL_FILE] and [MMPROJ_FILE]. */
        const val MODEL_REPO = "LiquidAI/LFM3-VL-2B-GGUF"
        private const val MIN_BYTES = 1_500_000_000L
        private const val MIN_MMPROJ_BYTES = 150_000_000L
        private const val CONTEXT = 4096
        private const val MAX_SIDE = 768
        private const val IDLE_MS = 90_000L
        private const val LOAD_TIMEOUT_MS = 90_000L
        private const val TIME_LIMIT_MS = 120_000
    }
}
