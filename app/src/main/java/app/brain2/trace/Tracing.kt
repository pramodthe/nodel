package app.brain2.trace

import android.util.Log
import app.brain2.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * Debug-only traces of what the agents and models did, sent to a self-hosted Opik on the developer's laptop.
 *
 * Privacy: traces carry raw text (prompts, notes, answers), so they only ever go to `127.0.0.1` on the phone, which
 * reaches the laptop only through the USB cable (`adb reverse tcp:5173 tcp:5173`). Release builds never trace, and a
 * debug build traces only while that port answers. Nothing here talks to any other host.
 *
 * Usage: `Tracing.span("router", SpanType.GENERAL, mapOf("text" to text)) { s -> ...; s.output("intent" to i); i }`.
 * The outermost span of a coroutine becomes an Opik trace; nested ones become its spans. Model calls made outside any
 * span still get a trace of their own; graph queries ([SpanType.TOOL] with [onlyInTrace]) only appear inside one.
 */
object Tracing {
    private const val TAG = "Brain2Trace"
    const val PROJECT = "brain2"
    private const val BASE = "http://127.0.0.1:5173/api/v1/private"
    private const val PING = "http://127.0.0.1:5173/api/is-alive/ping"
    private const val PROBE_EVERY_MS = 30_000L

    enum class SpanType(val wire: String) { GENERAL("general"), LLM("llm"), TOOL("tool") }

    @Volatile private var reachable = false
    @Volatile private var probedAt = 0L
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Pair<String, JsonObject>>(capacity = 2_000, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    init { if (BuildConfig.DEBUG) io.launch { sendLoop() } }

    /** True when spans are being recorded (debug build and Opik answering on the laptop). */
    suspend fun active(): Boolean {
        if (!BuildConfig.DEBUG) return false
        val now = System.currentTimeMillis()
        if (now - probedAt > PROBE_EVERY_MS) {
            probedAt = now
            val was = reachable
            reachable = withContext(Dispatchers.IO) { runCatching { get(PING) in 200..299 }.getOrDefault(false) }
            if (reachable != was) Log.i(TAG, if (reachable) "Opik reachable: tracing on" else "Opik not reachable: tracing off")
        }
        return reachable
    }

    /** The span this coroutine is inside, if any (pass `Tracing.context()` to `launch` so child coroutines nest). */
    suspend fun current(): Span? = coroutineContext[Current]?.span
    suspend fun context(): CoroutineContext = coroutineContext[Current] ?: kotlin.coroutines.EmptyCoroutineContext

    /**
     * Runs [block] inside a span. With no span around it, this becomes a new trace (unless [onlyInTrace], then it is
     * not recorded). Exceptions are recorded on the span and rethrown. When tracing is off, [block] gets [Span.NOOP].
     */
    suspend fun <T> span(
        name: String,
        type: SpanType = SpanType.GENERAL,
        input: Map<String, Any?> = emptyMap(),
        tags: Set<String> = emptySet(),
        onlyInTrace: Boolean = false,
        newTrace: Boolean = false,
        block: suspend (Span) -> T,
    ): T {
        val parent = if (newTrace) null else current()
        if ((parent == null && onlyInTrace) || !active()) return block(Span.NOOP)
        val s = if (parent == null) Span(UUID7.next(), null, null, name, type, root = true)
                else Span(parent.traceId, UUID7.next(), parent.spanIdForChildren, name, type, root = false)
        s.input.putAll(input); s.tags += tags
        return try {
            withContext(Current(s)) { block(s) }
        } catch (e: Throwable) {
            s.error(e); throw e
        } finally {
            s.end()
        }
    }

    /**
     * Attaches a score to a trace (e.g. a bench case's `route_correct` = 1.0). Values are numbers; [reason] says why
     * (shown in Opik next to the score).
     */
    fun score(traceId: String, name: String, value: Double, reason: String? = null) {
        if (traceId.isEmpty() || !reachable) return
        queue.trySend("score" to obj("id" to traceId, "project_name" to PROJECT, "name" to name, "value" to value,
            "reason" to reason, "source" to "sdk"))
    }

    internal fun submit(kind: String, body: JsonObject) { queue.trySend(kind to body) }

    // ------------------------------------------------------------------------------------------------ sending

    private suspend fun sendLoop() {
        while (true) {
            val first = queue.receive()
            val batch = mutableListOf(first)
            // Gather what else arrives in the next half second, so a turn goes out in a few requests.
            withTimeoutOrNull(500) { while (batch.size < 200) batch += queue.receive() }
            batch.groupBy({ it.first }, { it.second }).forEach { (kind, items) ->
                val (path, key, method) = when (kind) {
                    "trace" -> Triple("/traces/batch", "traces", "POST")
                    "span" -> Triple("/spans/batch", "spans", "POST")
                    "exp_item" -> Triple("/experiments/items", "experiment_items", "POST")
                    else -> Triple("/traces/feedback-scores", "scores", "PUT")
                }
                runCatching { send(method, BASE + path, JsonObject(mapOf(key to JsonArray(items))).toString()) }
                    .onSuccess { code -> if (code !in 200..299) Log.w(TAG, "$kind batch → HTTP $code") }
                    .onFailure { reachable = false; Log.w(TAG, "$kind batch not sent: ${it.message}") }
            }
        }
    }

    private fun get(url: String): Int = (URL(url).openConnection() as HttpURLConnection).run {
        connectTimeout = 300; readTimeout = 1_000
        try { responseCode } finally { disconnect() }
    }

    /** A direct request to Opik's API (path under `/v1/private`), for the few calls that must finish before a run starts. */
    internal suspend fun call(method: String, path: String, body: JsonObject): Int =
        withContext(Dispatchers.IO) { runCatching { send(method, BASE + path, body.toString()) }.getOrDefault(-1) }

    private fun send(method: String, url: String, body: String): Int = (URL(url).openConnection() as HttpURLConnection).run {
        requestMethod = method; doOutput = true; connectTimeout = 1_000; readTimeout = 10_000
        setRequestProperty("Content-Type", "application/json")
        try {
            outputStream.use { it.write(body.toByteArray()) }
            val code = responseCode
            if (code !in 200..299 && code != 409) Log.w(TAG, (errorStream?.bufferedReader()?.readText() ?: "").take(300))   // 409: dataset exists
            code
        } finally { disconnect() }
    }

    private class Current(val span: Span) : AbstractCoroutineContextElement(Current) {
        companion object Key : CoroutineContext.Key<Current>
    }

    // ------------------------------------------------------------------------------------------------ JSON

    fun json(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is JsonElement -> v
        is String -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        is Enum<*> -> JsonPrimitive(v.name)
        is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to json(x) })
        is Iterable<*> -> JsonArray(v.map(::json))
        is Array<*> -> JsonArray(v.map(::json))
        is Pair<*, *> -> JsonArray(listOf(json(v.first), json(v.second)))
        else -> JsonPrimitive(v.toString())
    }

    internal fun obj(vararg kv: Pair<String, Any?>) = JsonObject(kv.filter { it.second != null }.associate { (k, v) -> k to json(v) })
}

/**
 * One step of a trace. Fill in [output], [meta], [model] etc. while the step runs; it is sent when it ends.
 * A root span is sent as the Opik trace itself; its children hang directly under that trace.
 */
class Span internal constructor(
    val traceId: String,
    private val id: String?,
    private val parentId: String?,
    private val name: String,
    private val type: Tracing.SpanType,
    private val root: Boolean,
) {
    private val start = Instant.now()
    internal val input = LinkedHashMap<String, Any?>()
    private val out = LinkedHashMap<String, Any?>()
    private val metadata = LinkedHashMap<String, Any?>()
    internal val tags = LinkedHashSet<String>()
    private var model: String? = null
    private var provider: String? = null
    private var usage: Map<String, Int>? = null
    private var error: Map<String, String>? = null
    private val noop get() = this === NOOP

    /** Children of a root hang directly under the trace (no parent span); others under this span. */
    internal val spanIdForChildren get() = if (root) null else id

    fun output(vararg kv: Pair<String, Any?>) = apply { if (!noop) out.putAll(kv) }
    fun meta(vararg kv: Pair<String, Any?>) = apply { if (!noop) metadata.putAll(kv) }
    fun tag(vararg t: String) = apply { if (!noop) tags += t }
    fun model(name: String, provider: String) = apply { if (!noop) { model = name; this.provider = provider } }
    fun usage(prompt: Long, completion: Long) = apply {
        if (!noop) usage = mapOf("prompt_tokens" to prompt.toInt(), "completion_tokens" to completion.toInt(), "total_tokens" to (prompt + completion).toInt())
    }
    fun score(name: String, value: Double, reason: String? = null) { if (!noop) Tracing.score(traceId, name, value, reason) }

    internal fun error(e: Throwable) {
        if (noop) return
        error = mapOf("exception_type" to e.javaClass.simpleName, "message" to (e.message ?: ""), "traceback" to e.stackTraceToString().take(4_000))
    }

    internal fun end() {
        if (noop) return
        val end = Instant.now()
        val common = arrayOf("project_name" to Tracing.PROJECT, "name" to name, "start_time" to start.toString(), "end_time" to end.toString(),
            "input" to input, "output" to out, "metadata" to metadata.ifEmpty { null }, "tags" to tags.ifEmpty { null }, "error_info" to error)
        if (root) Tracing.submit("trace", Tracing.obj("id" to traceId, *common))
        else Tracing.submit("span", Tracing.obj("id" to id, "trace_id" to traceId, "parent_span_id" to parentId, "type" to type.wire,
            "model" to model, "provider" to provider, "usage" to usage, *common))
    }

    companion object {
        /** Handed to blocks when tracing is off: every call on it does nothing. */
        val NOOP = Span("", null, null, "", Tracing.SpanType.GENERAL, root = false)
    }
}

/** RFC 9562 version-7 UUIDs (millisecond time + random), which Opik requires for trace and span ids. */
internal object UUID7 {
    private val rnd = SecureRandom()
    fun next(): String {
        val ms = System.currentTimeMillis()
        val b = ByteArray(16).also(rnd::nextBytes)
        for (i in 0..5) b[i] = (ms ushr (40 - 8 * i)).toByte()
        b[6] = ((b[6].toInt() and 0x0F) or 0x70).toByte()
        b[8] = ((b[8].toInt() and 0x3F) or 0x80).toByte()
        val hi = b.take(8).fold(0L) { a, x -> (a shl 8) or (x.toLong() and 0xFF) }
        val lo = b.drop(8).fold(0L) { a, x -> (a shl 8) or (x.toLong() and 0xFF) }
        return UUID(hi, lo).toString()
    }

    /**
     * A version-7 UUID that is always the same for [key] (fixed timestamp + SHA-256 of the key), so a dataset item
     * keeps its id across runs and every experiment lines up on the same rows.
     */
    fun stable(key: String): String {
        val b = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).copyOf(16)
        val ms = 1_764_000_000_000L
        for (i in 0..5) b[i] = (ms ushr (40 - 8 * i)).toByte()
        b[6] = ((b[6].toInt() and 0x0F) or 0x70).toByte()
        b[8] = ((b[8].toInt() and 0x3F) or 0x80).toByte()
        val hi = b.take(8).fold(0L) { a, x -> (a shl 8) or (x.toLong() and 0xFF) }
        val lo = b.drop(8).fold(0L) { a, x -> (a shl 8) or (x.toLong() and 0xFF) }
        return UUID(hi, lo).toString()
    }
}
