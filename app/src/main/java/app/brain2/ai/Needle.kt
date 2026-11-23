package app.brain2.ai

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.brain2.agent.device.DeviceTool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Cactus Needle 3 on the device (Apache-2.0, ~35 MB, CPU): fast single-intent tool calling for the router, phone
 * actions and note/to-do actions. Every answer carries Cactus's calibrated confidence; callers act on it when it is
 * high and escalate to the on-device LLM ([LocalLlm]) when it is not (Cactus's confidence-gated routing).
 */
class Needle(context: Context) {
    val modelFile = File(context.filesDir, "models/$MODEL_FILE")
    private val lock = Mutex()
    @Volatile private var loaded = false
    private var session: String? = null

    /** One proposed call. [sure] is false when Cactus withheld it (suppressed) — treat it as a hint, not an answer. */
    data class Call(val name: String?, val args: Map<String, String>, val confidence: Double?, val sure: Boolean, val ms: Long) {
        fun confident(threshold: Double = CONFIDENT) = name != null && sure && (confidence ?: 0.0) >= threshold
    }

    enum class Toolset { ROUTER, DEVICE, ACTIONS }

    fun isInstalled() = modelFile.length() > MIN_BYTES

    suspend fun call(toolset: Toolset, input: String, today: LocalDate = LocalDate.now()): Call = lock.withLock {
        withContext(Dispatchers.Default) {
            if (!isInstalled()) throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MODEL_FILE is not downloaded"))
            if (!loaded) {
                val rc = nativeLoad(modelFile.absolutePath)
                if (rc != 0) throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("cactus_load=$rc ${nativeLastError()}"))
                loaded = true
            }
            val facts = "date: ${today.format(DateTimeFormatter.ofPattern("yyyy-MM-dd EEE", Locale.UK))}; locale: en-GB; device: phone"
            val key = "$toolset|$facts"
            if (session != key) {
                val rc = nativeInit(facts, toolsJson(toolset))
                if (rc < 0) throw AiException(AiFailure.OTHER, IllegalStateException("cactus_init=$rc ${nativeLastError()}"))
                session = key
            }
            val t0 = SystemClock.elapsedRealtime()
            val raw = nativeComplete(input, MAX_TOKENS)
                ?: throw AiException(AiFailure.OTHER, IllegalStateException("cactus_complete failed: ${nativeLastError()}"))
            parse(raw, SystemClock.elapsedRealtime() - t0).also { Log.i(TAG, "$toolset \"${input.take(60)}\" → ${it.name} ${it.args} conf=${it.confidence} sure=${it.sure} ${it.ms} ms") }
        }
    }

    private fun parse(raw: String, ms: Long): Call {
        val o = runCatching { Schema.json.parseToJsonElement(raw.substring(raw.indexOf('{'))).jsonObject }.getOrNull()
            ?: return Call(null, emptyMap(), null, false, ms)
        fun first(key: String) = (o[key] as? JsonArray)?.firstOrNull()?.jsonObject
        val calls = first("function_calls"); val held = first("suppressed_calls")
        val c = calls ?: held
        val args = (c?.get("arguments") as? JsonObject)?.mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull ?: v.toString() }.orEmpty()
        return Call(c?.get("name")?.jsonPrimitive?.contentOrNull, args, o["confidence"]?.jsonPrimitive?.doubleOrNull, calls != null, ms)
    }

    companion object {
        const val TAG = "Brain2Needle"
        const val MODEL_FILE = "needle3.cact"
        /** Published weights: https://huggingface.co/Cactus-Compute/needle3 (Apache-2.0). */
        const val MODEL_URL = "https://huggingface.co/Cactus-Compute/needle3/resolve/main/needle3.cact"
        /** Cactus's documented starting point for "act locally"; below it, escalate. */
        const val CONFIDENT = 0.7
        private const val MIN_BYTES = 30_000_000L
        private const val MAX_TOKENS = 256

        init { System.loadLibrary("brain2_cactus") }
        @JvmStatic private external fun nativeLoad(path: String): Int
        @JvmStatic private external fun nativeInit(system: String, tools: String): Int
        @JvmStatic private external fun nativeComplete(input: String, maxTokens: Int): String?
        @JvmStatic private external fun nativeLastError(): String
        @JvmStatic external fun nativeSetThreads(n: Int)

        /** Router labels (Router maps them to device / memory / general and the notes-and-to-dos agent). */
        const val PHONE = "phone_action"; const val MEMORY = "recall_memory"; const val NOTES = "notes_and_todos"; const val GENERAL = "general_question"

        private fun tool(name: String, description: String, params: List<Triple<String, String, Boolean>>) = buildJsonObject {
            put("name", name); put("description", description)
            putJsonObject("parameters") {
                put("type", "object")
                putJsonObject("properties") { params.forEach { (n, d, _) -> putJsonObject(n) { put("type", "string"); put("description", d) } } }
                putJsonArray("required") { params.filter { it.third }.forEach { add(JsonPrimitive(it.first)) } }
            }
        }

        private val toolsets = mutableMapOf<Toolset, String>()
        fun toolsJson(t: Toolset): String = toolsets.getOrPut(t) {
            when (t) {
                Toolset.ROUTER -> buildJsonArray {
                    add(tool(PHONE, "Do something on the phone now: flashlight, timer, alarm, calendar event, call, text, email, map, directions, settings, music, volume, open an app, take a photo, add a contact.",
                        listOf(Triple("request", "The request as said", true))))
                    add(tool(MEMORY, "Answer a question about the user's own life, past notes, people, money, promises or decisions.",
                        listOf(Triple("question", "The question as said", true))))
                    add(tool(NOTES, "Save a note, add a reminder or to-do, or mark something as done in the user's notes.",
                        listOf(Triple("text", "What to note or remind", true))))
                    add(tool(GENERAL, "A general knowledge question, chit-chat, a joke, a poem or thanks; nothing about the user's own life.",
                        listOf(Triple("question", "The message as said", true))))
                }
                Toolset.DEVICE -> buildJsonArray {
                    DeviceTool.entries.forEach { d -> add(tool(d.id, d.description, d.params.map { Triple(it.name, it.description, it.required) })) }
                }
                Toolset.ACTIONS -> buildJsonArray {
                    val text = Triple("text", "Text to write: the note text, the text to append, or the to-do itself (e.g. 'Call Daniel')", true)
                    val target = Triple("target", "Words identifying the existing note or to-do (e.g. 'the Leeds note', 'call Daniel')", true)
                    val time = Triple("time", "When, copied exactly as the user said it (e.g. 'Thursday at 6')", false)
                    add(tool("create_note", "Save a new note with the given text.", listOf(text)))
                    add(tool("append_to_note", "Add text to an existing note.", listOf(target, text)))
                    add(tool("add_action", "Add a reminder or to-do, with when if said.", listOf(text, time)))
                    add(tool("complete_action", "Mark an existing to-do or promise as done.", listOf(target)))
                    add(tool("set_due_date", "Change when an existing to-do is due.", listOf(target, time.copy(third = true))))
                }
            }.toString()
        }
    }
}
