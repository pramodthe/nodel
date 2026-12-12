package app.nodel.core.ai.engine

import android.app.ActivityManager
import android.app.ServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import app.nodel.core.ai.AiException
import app.nodel.core.ai.AiFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

/**
 * One of Nodel's model engines: a llama.cpp server in its own process ([EngineService]), reached over the phone's own
 * 127.0.0.1 with a key only Nodel knows.
 *
 * The key matters because any app on the phone can open 127.0.0.1: each start gets a fresh random key (llama-server's
 * `--api-key`), and the endpoints that could show recent prompts (`/slots`) or a chat page are turned off. The key
 * travels inside Nodel (the server is started in-process, so it is on no process list).
 *
 * @property process The process name after the app's, e.g. "llm" for "app.nodel:llm".
 * @property port The local port, e.g. 9951.
 */
enum class Engine(val process: String, val port: Int, private val service: Class<out EngineService>) {
    LLM("llm", 9951, LlmEngineService::class.java),
    D1("d1", 9952, D1EngineService::class.java),
    EMBED("embed", 9953, EmbedEngineService::class.java),
    OMNI("omni", 9954, OmniEngineService::class.java),
    VL("vl", 9955, VlEngineService::class.java),
    GUI("gui", 9956, GuiEngineService::class.java);

    @Volatile private var key: String = ""

    /** True if this engine's process is running (it may still be loading its model). */
    fun isRunning(context: Context): Boolean = context.getSystemService(ActivityManager::class.java)
        .runningAppProcesses.orEmpty().any { it.processName == "${context.packageName}:$process" }

    /**
     * Starts the engine with [args] (the server's command line without host, port or key, e.g. the model and device)
     * and a fresh key. Returns at once; wait with [awaitReady]. An engine already running is left as it is: [stop] it
     * first to change its arguments.
     *
     * @throws AiException BACKGROUND_BLOCKED if Android won't start it now: with Nodel in the background (the phone
     *     locked, Nodel closed), it refuses to start a foreground service.
     */
    fun start(context: Context, args: List<String>) {
        key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val all = args + listOf("--api-key", key, "--no-slots", "--no-webui")
        try {
            context.startForegroundService(Intent(context, service).setAction(EngineService.ACTION_START)
                .putStringArrayListExtra(EngineService.EXTRA_ARGS, ArrayList(all)))
        } catch (e: ServiceStartNotAllowedException) {
            // Not a fault of the model or the request: callers wait for Nodel to be opened (see AiFailure).
            throw AiException(AiFailure.BACKGROUND_BLOCKED, e)
        }
    }

    /**
     * Stops the engine if it runs, and waits (up to 10 s) for its process to end, so its memory is free. If Android
     * won't let Nodel ask now (Nodel in the background), the engine is left running.
     */
    suspend fun stop(context: Context) {
        if (!isRunning(context)) return
        try {
            context.startService(Intent(context, service).setAction(EngineService.ACTION_STOP))
        } catch (e: ServiceStartNotAllowedException) {
            android.util.Log.w("NodelEngine", "$name: can't be stopped with Nodel in the background")
            return
        }
        val t0 = System.currentTimeMillis()
        while (isRunning(context) && System.currentTimeMillis() - t0 < 10_000) delay(100)
    }

    /**
     * Waits until the engine has loaded its model and answers.
     *
     * @return True when ready; false if its process ended first (the model failed to load) or after [timeoutMs].
     */
    suspend fun awaitReady(context: Context, timeoutMs: Long): Boolean = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        delay(200)
        while (System.currentTimeMillis() - t0 < timeoutMs) {
            // Only "can't connect yet" means not ready; any other error is a bug and is thrown.
            val up = try { request("GET", "/health", null, 1_000).first == 200 } catch (e: IOException) { false }
            if (up) return@withContext true
            if (!isRunning(context) && System.currentTimeMillis() - t0 > 2_000) return@withContext false
            delay(250)
        }
        false
    }

    /**
     * Sends one request to the engine and returns the HTTP status and body. It blocks: call it off the main thread.
     *
     * @param body JSON text for a POST, or null for a GET.
     * @param timeoutMs How long the answer may take, e.g. a generation's time limit.
     * @param onConnection Called with the open connection, so a caller can disconnect it to cancel (the server then
     *     stops generating).
     * @throws IOException If the engine can't be reached or the connection breaks.
     */
    fun request(method: String, path: String, body: String?, timeoutMs: Int,
                onConnection: (HttpURLConnection) -> Unit = {}): Pair<Int, String> {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        onConnection(c)
        c.requestMethod = method
        c.connectTimeout = 2_000
        c.readTimeout = timeoutMs
        if (key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $key")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        return code to text
    }

    /**
     * Like [request], but for an answer that is bytes, not text (e.g. speech audio): posts [body] to [path] and hands
     * each piece of the answer to [onBytes] as it arrives, so it can be played while the rest is still being made.
     *
     * @param onBytes Called with a buffer and how many of its bytes are new; it may throw to stop reading.
     * @return The HTTP status code; when it isn't 2xx nothing is passed to [onBytes].
     */
    fun stream(path: String, body: String, timeoutMs: Int, onBytes: (ByteArray, Int) -> Unit): Int {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 2_000
        c.readTimeout = timeoutMs
        if (key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $key")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        if (code !in 200..299) { c.errorStream?.close(); return code }
        c.inputStream.use { input ->
            val buf = ByteArray(4_800)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) onBytes(buf, n)
            }
        }
        return code
    }

    /**
     * Starts the engine with [args] on the first unit of [units] that loads it, e.g. the NPU, then the CPU. An engine
     * left from an earlier run of Nodel has a key this process doesn't know, so it is stopped first.
     *
     * @param units Where the model may run, best first, as (name, the server's arguments for it), e.g.
     *     ("npu", ["--device", "HTP0", "-ngl", "99"]).
     * @param tag The log tag for what happened, e.g. "NodelLlm".
     * @return The unit it loaded on, e.g. "npu"; null if it loaded on none.
     * @throws AiException BACKGROUND_BLOCKED if Android won't start the engine now (see [start]); no other unit is tried.
     */
    suspend fun load(context: Context, args: List<String>, units: List<Pair<String, List<String>>>, timeoutMs: Long, tag: String): String? {
        stop(context)
        for ((unit, unitArgs) in units) {
            val t0 = System.currentTimeMillis()
            start(context, args + unitArgs)
            if (awaitReady(context, timeoutMs)) {
                android.util.Log.i(tag, "$name loaded on ${unit.uppercase()} in ${System.currentTimeMillis() - t0} ms")
                return unit
            }
            android.util.Log.w(tag, "$name: load on $unit failed; log: ${logFile(context).takeIf { it.exists() }?.readLines()?.takeLast(3)}")
            stop(context)
        }
        return null
    }

    /** The server's own log for this engine, in Nodel's private storage. */
    fun logFile(context: Context) = File(context.filesDir, "engine-$process.log")
}
