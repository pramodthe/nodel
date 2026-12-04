package app.brain2.core.ai

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.geniex.sdk.GenieXSdk
import com.geniex.sdk.LlmWrapper
import com.geniex.sdk.bean.ChatMessage
import com.geniex.sdk.bean.GenerationConfig
import com.geniex.sdk.bean.LlmCreateInput
import com.geniex.sdk.bean.LlmStreamResult
import com.geniex.sdk.bean.ModelConfig
import com.geniex.sdk.bean.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * The on-device language model: Qwen3.5-4B (GGUF, Q4_0) on the Snapdragon NPU through Qualcomm GenieX (Nexa SDK),
 * falling back to the GPU, then the CPU. One generation at a time (the model and its KV cache are shared).
 * Structured calls pass a GBNF grammar from [Schema], so the output is always JSON of the requested shape.
 */
class LocalLlm(private val context: Context) {
    val modelFile = File(context.filesDir, "models/$MODEL_FILE")
    private val lock = Mutex()
    @Volatile private var llm: LlmWrapper? = null
    @Volatile private var sdkReady = false
    /** The compute unit the model was loaded on ("npu", "gpu" or "cpu"); empty until loaded. */
    @Volatile var unit: String = ""
        private set

    data class Generation(val text: String, val ms: Long, val decodeTps: Double, val promptTokens: Long, val generatedTokens: Long)

    fun isInstalled() = modelFile.length() > MIN_BYTES

    /** Loads the model if needed and returns how long that took (0 when already loaded). */
    suspend fun warmUp(): Long = lock.withLock { val t0 = SystemClock.elapsedRealtime(); ensure(); SystemClock.elapsedRealtime() - t0 }

    /**
     * One chat turn. [grammar] (GBNF) constrains the output; [maxTokens] caps it. Thinking is off: the answer is the
     * output. Throws [AiException] with MODEL_UNAVAILABLE when the model file is missing or fails to load, and with
     * OTHER when the generation runs past [timeLimitMs] (GenieX occasionally stalls for many minutes; the caller retries).
     */
    suspend fun generate(system: String, user: String, grammar: String? = null, maxTokens: Int = 768): Generation = lock.withLock {
        withContext(Dispatchers.Default) {
            val m = ensure()
            m.reset()
            val templated = m.applyChatTemplate(arrayOf(ChatMessage("system", system), ChatMessage("user", user)), null, false, true, false)
                .getOrElse { throw AiException(AiFailure.OTHER, it) }
            val cfg = GenerationConfig(maxTokens = maxTokens,
                samplerConfig = SamplerConfig(temperature = 0f, grammarString = grammar))
            val out = StringBuilder()
            var tps = 0.0; var pIn = 0L; var pOut = 0L
            val t0 = SystemClock.elapsedRealtime()
            val limit = timeLimitMs(maxTokens)
            val timedOut = AtomicBoolean(false)
            coroutineScope {
                // stopStream runs on GenieX's IO dispatcher, not behind the stalled generate call.
                val watchdog = launch {
                    delay(limit)
                    timedOut.set(true)
                    Log.w(TAG, "generation passed ${limit / 1000} s (${out.length} chars so far): stopping it")
                    m.stopStream()
                }
                try {
                    m.generateStreamFlow(templated.formattedText, config = cfg).collect { r ->
                        when (r) {
                            is LlmStreamResult.Token -> out.append(r.text)
                            is LlmStreamResult.Completed -> r.profile.let { tps = it.decodingSpeed; pIn = it.promptTokens; pOut = it.generatedTokens }
                            is LlmStreamResult.Error -> if (!timedOut.get()) throw AiException(AiFailure.OTHER, r.throwable)
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // The caller went away mid-generation (e.g. the foreground drainer when the app is left): stop the
                    // native generation before the lock is released, so the next call doesn't start on a busy model.
                    withContext(kotlinx.coroutines.NonCancellable) { runCatching { m.stopStream() } }
                    Log.i(TAG, "generation cancelled after ${out.length} chars: stopped")
                    throw e
                } finally { watchdog.cancel() }
            }
            if (timedOut.get()) throw AiException(AiFailure.OTHER, TimeoutException("generation stopped after ${limit / 1000} s"))
            Generation(out.toString().trim(), SystemClock.elapsedRealtime() - t0, tps, pIn, pOut)
        }
    }

    fun close() { runCatching { llm?.close() }; llm = null; unit = "" }

    private suspend fun ensure(): LlmWrapper {
        llm?.let { return it }
        if (!isInstalled()) throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MODEL_FILE is not downloaded"))
        if (!sdkReady) {
            suspendCancellableCoroutine { k ->
                GenieXSdk.getInstance().init(context, object : GenieXSdk.InitCallback {
                    override fun onSuccess() { k.resume(Unit) }
                    override fun onFailure(reason: String) { Log.w(TAG, "GenieX init: $reason"); k.resume(Unit) }
                })
            }
            sdkReady = true
        }
        var last: Throwable? = null
        for (u in UNITS) {
            val t0 = SystemClock.elapsedRealtime()
            val built = LlmWrapper.builder().llmCreateInput(
                LlmCreateInput(model_path = modelFile.absolutePath, config = ModelConfig(nCtx = CONTEXT),
                    runtime_id = GenieXSdk.PLUGIN_ID_LLAMA_CPP, compute_unit = u)
            ).build()
            built.onSuccess { w ->
                Log.i(TAG, "$MODEL_FILE loaded on ${u.uppercase()} in ${SystemClock.elapsedRealtime() - t0} ms")
                llm = w; unit = u; return w
            }.onFailure { last = it; Log.w(TAG, "load on $u failed", it) }
        }
        throw AiException(AiFailure.MODEL_UNAVAILABLE, last ?: IllegalStateException("model failed to load"))
    }

    companion object {
        const val TAG = "Brain2Llm"
        const val MODEL_FILE = "Qwen3.5-4B-Q4_0.gguf"
        /** Hugging Face source, pulled through GenieX's model manager (resumable). */
        const val MODEL_REPO = "unsloth/Qwen3.5-4B-GGUF"
        const val MODEL_PRECISION = "Q4_0"
        private const val MIN_BYTES = 2_000_000_000L
        /**
         * Prompt plus answer, in tokens. relate-memory's extraction prompt with a long note and up to 1,500 tokens of
         * answer ran past 4,096 ("Context length exceeded", notes that could never be learned), so it is 8,192.
         */
        private const val CONTEXT = 8192
        private val UNITS = listOf("npu", "gpu", "cpu")

        /**
         * How long one generation may run: about 2× its worst case at the measured ~14.5 tokens/s on the NPU
         * (1,500 tokens → 255 s). The longest healthy extraction took 74 s; the stall this guards against took 27 min.
         */
        fun timeLimitMs(maxTokens: Int): Long = 30_000L + 150L * maxTokens
    }
}
