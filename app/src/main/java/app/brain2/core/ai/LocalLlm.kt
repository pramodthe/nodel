package app.brain2.core.ai

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.brain2.core.ai.engine.Engine
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference

/**
 * The on-device language model: LFM3-1.7B (GGUF, Q8_0) in llama.cpp's server on the Snapdragon NPU, falling back to
 * the CPU. The server runs in Nodel's own engine process ([Engine.LLM]), started on the first call and kept loaded.
 * One generation at a time. Structured calls pass a GBNF grammar from [Schema], so the output is always JSON of the
 * requested shape.
 */
class LocalLlm(private val context: Context) {
    val modelFile = File(context.filesDir, "models/$MODEL_FILE")
    private val lock = Mutex()
    @Volatile private var ready = false
    /** The compute unit the model was loaded on ("npu" or "cpu"); empty until loaded. */
    @Volatile var unit: String = ""
        private set

    data class Generation(val text: String, val ms: Long, val decodeTps: Double, val promptTokens: Long, val generatedTokens: Long)

    fun isInstalled() = modelFile.length() > MIN_BYTES

    /** Loads the model if needed and returns how long that took (0 when already loaded). */
    suspend fun warmUp(): Long = lock.withLock {
        withContext(Dispatchers.IO) { val t0 = SystemClock.elapsedRealtime(); ensure(); SystemClock.elapsedRealtime() - t0 }
    }

    /**
     * One chat turn. [grammar] (GBNF) constrains the output; [maxTokens] caps it. Thinking is off: the answer is the
     * output. Throws [AiException] with MODEL_UNAVAILABLE when the model file is missing or fails to load, and with
     * OTHER when the generation runs past [timeLimitMs] or the engine stops answering.
     */
    suspend fun generate(system: String, user: String, grammar: String? = null, maxTokens: Int = 768): Generation = lock.withLock {
        withContext(Dispatchers.IO) {
            ensure()
            val body = buildJsonObject {
                put("messages", buildJsonArray {
                    add(buildJsonObject { put("role", "system"); put("content", system) })
                    add(buildJsonObject { put("role", "user"); put("content", user) })
                })
                put("temperature", 0)
                put("max_tokens", maxTokens)
                if (grammar != null) put("grammar", grammar)
            }.toString()
            val limit = timeLimitMs(maxTokens)
            val t0 = SystemClock.elapsedRealtime()
            val (code, text) = coroutineScope {
                // A cancelled caller (e.g. the drainer when the app is left) closes the connection, and the server then
                // stops generating. The request blocks this thread, so a second coroutine waits for the cancellation.
                val conn = AtomicReference<HttpURLConnection?>()
                val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                    try { awaitCancellation() } finally { conn.get()?.disconnect() }
                }
                try {
                    Engine.LLM.request("POST", "/v1/chat/completions", body, limit.toInt()) { conn.set(it) }
                } catch (e: java.net.SocketTimeoutException) {
                    Log.w(TAG, "generation passed ${limit / 1000} s: stopped")
                    throw AiException(AiFailure.OTHER, TimeoutException("generation stopped after ${limit / 1000} s"))
                } catch (e: IOException) {
                    ensureActive()   // cancelled: the closed connection is ours
                    ready = false    // the engine went away (crash or low memory): load again next time
                    throw AiException(AiFailure.OTHER, e)
                } finally {
                    watcher.cancel()   // on timeout this also closes the connection
                }
            }
            if (code == 401) ready = false   // the engine outlived the process that knew its key: restart it next time
            if (code !in 200..299) throw AiException(AiFailure.OTHER, IOException("engine answered HTTP $code: ${text.take(200)}"))
            val reply = Json.parseToJsonElement(text).jsonObject
            val content = reply["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            val timings = reply["timings"] as? JsonObject
            Generation(answerOnly(content), SystemClock.elapsedRealtime() - t0,
                timings?.get("predicted_per_second")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                timings?.get("prompt_n")?.jsonPrimitive?.longOrNull ?: 0,
                timings?.get("predicted_n")?.jsonPrimitive?.longOrNull ?: 0)
                .also { Log.i(TAG, "${it.promptTokens} prompt tokens, ${it.generatedTokens} written at %.1f tok/s, ${it.ms} ms".format(it.decodeTps)) }
        }
    }

    /** Stops the engine and frees the model's memory. */
    suspend fun close() {
        Engine.LLM.stop(context)
        ready = false; unit = ""
    }

    // Starts the engine if needed: NPU first, then CPU. An engine left from an earlier run of Nodel has a key this
    // process doesn't know, so it is restarted.
    private suspend fun ensure() {
        if (ready) return
        if (!isInstalled()) throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MODEL_FILE is not downloaded"))
        Engine.LLM.stop(context)
        for ((u, args) in UNITS) {
            val t0 = SystemClock.elapsedRealtime()
            Engine.LLM.start(context, listOf("-m", modelFile.path, "-c", "$CONTEXT", "-np", "1", "--reasoning", "off") + args)
            if (Engine.LLM.awaitReady(context, LOAD_TIMEOUT_MS)) {
                ready = true; unit = u
                Log.i(TAG, "$MODEL_FILE loaded on ${u.uppercase()} in ${SystemClock.elapsedRealtime() - t0} ms")
                return
            }
            Log.w(TAG, "load on $u failed; log: ${Engine.LLM.logFile(context).takeIf { it.exists() }?.readLines()?.takeLast(3)}")
            Engine.LLM.stop(context)
        }
        throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MODEL_FILE failed to load"))
    }

    companion object {
        const val TAG = "Brain2Llm"
        const val MODEL_FILE = "LFM3-1.7B-Q8_0.gguf"
        /** Hugging Face source of [MODEL_FILE]. */
        const val MODEL_REPO = "LiquidAI/LFM3-1.7B-GGUF"
        const val MODEL_PRECISION = "Q8_0"
        private const val MIN_BYTES = 1_500_000_000L
        /**
         * Prompt plus answer, in tokens. relate-memory's extraction prompt with a long note and up to 1,500 tokens of
         * answer ran past 4,096 ("Context length exceeded", notes that could never be learned), so it is 8,192.
         */
        private const val CONTEXT = 8192
        private const val LOAD_TIMEOUT_MS = 90_000L
        // Where the model may run, best first. The NPU (Hexagon) is the phone's AI processor.
        private val UNITS = listOf(
            "npu" to listOf("--device", "HTP0", "-ngl", "99"),
            "cpu" to listOf("--device", "none", "-ngl", "0"),
        )

        /**
         * How long one generation may run: about 2.5× its worst case at the 24.5 tokens/s LFM3-1.7B (Q8_0) wrote on
         * the NPU in Nodel's fact learning (1,500 tokens → 61 s, plus a few seconds to read the prompt), at least 30 s.
         */
        fun timeLimitMs(maxTokens: Int): Long = 30_000L + 100L * maxTokens

        /**
         * The answer without any thinking before it. With thinking off, LFM3 can still write a short thought and an
         * empty end-of-thought mark first ("Mercury</think>Mercury"); only what follows the last one is the answer.
         */
        fun answerOnly(text: String): String = text.substringAfterLast("</think>").removePrefix("<think>").trim()
    }
}
