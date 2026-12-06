package app.brain2.agent.device

import android.content.Context
import android.net.Uri
import android.util.Log
import app.brain2.agent.device.DeviceCall
import app.brain2.agent.device.DeviceTool
import app.brain2.agent.device.Engine
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.tool
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * FunctionGemma 270M (Google's "Mobile Actions" fine-tune) on LiteRT-LM: real on-device function calling for the seven
 * phone tools it was trained on. Optional: the model file is gated on Hugging Face (Gemma terms), so the user adds it
 * (Settings → Import model, or adb push). Without it, Nodel uses rules and the phone's model.
 *
 * The fine-tune always calls a tool (its training set has no "no action" examples), so it is only asked about requests
 * the router already classified as phone actions in its domain. Tool calls are never executed automatically
 * (automaticToolCalling = false): Brain2's validator and tiers decide.
 */
class FunctionGemma(private val context: Context) {
    private val lock = Mutex()
    private var engine: com.google.ai.edge.litertlm.Engine? = null

    val dir: File get() = File(context.getExternalFilesDir(null), "models").apply { mkdirs() }

    fun modelFile(): File? = dir.listFiles()?.filter { it.name.endsWith(".litertlm") }
        ?.firstOrNull { it.name.contains("mobile_actions", true) || it.name.contains("functiongemma", true) }

    fun isInstalled() = modelFile() != null

    /** Copies a .litertlm file the user picked into the app's model folder. */
    suspend fun import(uri: Uri, name: String = "mobile_actions_q8_ekv1024.litertlm"): File = withContext(Dispatchers.IO) {
        val out = File(dir, name)
        context.contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
        lock.withLock { engine?.close(); engine = null }
        out
    }

    /** The request → at most one tool call, or null (not installed, or the model called nothing usable). */
    suspend fun call(request: String, now: LocalDateTime = LocalDateTime.now()): DeviceCall? = lock.withLock {
        val file = modelFile() ?: return@withLock null
        withContext(Dispatchers.Default) {
            val t0 = System.currentTimeMillis()
            val e = engine ?: com.google.ai.edge.litertlm.Engine(EngineConfig(modelPath = file.absolutePath, backend = Backend.CPU(),
                maxNumTokens = 1024, cacheDir = context.cacheDir.absolutePath)).also { it.initialize(); engine = it }
            val config = ConversationConfig(
                systemInstruction = Contents.of(system(now)),
                tools = TOOLS.map { tool(it) },
                samplerConfig = SamplerConfig(1, 1.0, 1.0, 0),   // greedy: the same request gives the same call
                automaticToolCalling = false,
            )
            e.createConversation(config).use { conv ->
                val msg = conv.sendMessage(request)
                val tc = msg.toolCalls.firstOrNull()
                Log.i("Brain2FG", "\"$request\" → ${tc?.name} ${tc?.arguments} (${System.currentTimeMillis() - t0} ms)")
                val t = DeviceTool.of(tc?.name) ?: return@use null
                DeviceCall(t, tc!!.arguments.mapValues { (_, v) -> v?.toString().orEmpty() }, Engine.FUNCTION_GEMMA)
            }
        }
    }

    fun close() { engine?.close(); engine = null }

    /** The developer turn the fine-tune was trained with (google/mobile-actions dataset). */
    private fun system(now: LocalDateTime) =
        "Current date and time given in YYYY-MM-DDTHH:MM:SS format: ${now.withNano(0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)}\n" +
            "Day of week is ${now.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)}\n" +
            "You are a model that can do function calling with the following functions\n"

    private class JsonTool(private val json: String) : OpenApiTool {
        override fun getToolDescriptionJsonString() = json
        override fun execute(paramsJsonString: String) = "{}"   // never called: automaticToolCalling = false
    }

    companion object {
        /** Exactly the declarations in Google's Mobile Actions training data, so the model sees what it learned. */
        private val TOOLS = listOf(
            """{"name":"turn_on_flashlight","description":"Turns the flashlight on.","parameters":{"type":"OBJECT","properties":{}}}""",
            """{"name":"turn_off_flashlight","description":"Turns the flashlight off.","parameters":{"type":"OBJECT","properties":{}}}""",
            """{"name":"open_wifi_settings","description":"Opens the Wi-Fi settings.","parameters":{"type":"OBJECT","properties":{}}}""",
            """{"name":"create_calendar_event","description":"Creates a new calendar event.","parameters":{"type":"OBJECT","properties":{"title":{"type":"STRING","description":"The title of the event."},"datetime":{"type":"STRING","description":"The date and time of the event in the format YYYY-MM-DDTHH:MM:SS."}},"required":["title","datetime"]}}""",
            """{"name":"show_map","description":"Shows a location on the map.","parameters":{"type":"OBJECT","properties":{"query":{"type":"STRING","description":"The location to search for. May be the name of a place, a business, or an address."}},"required":["query"]}}""",
            """{"name":"send_email","description":"Sends an email.","parameters":{"type":"OBJECT","properties":{"subject":{"type":"STRING","description":"The subject of the email."},"body":{"type":"STRING","description":"The body of the email."},"to":{"type":"STRING","description":"The email address of the recipient."}},"required":["to","subject"]}}""",
            """{"name":"create_contact","description":"Creates a contact in the phone's contact list.","parameters":{"type":"OBJECT","properties":{"first_name":{"type":"STRING","description":"The first name of the contact."},"last_name":{"type":"STRING","description":"The last name of the contact."},"phone_number":{"type":"STRING","description":"The phone number of the contact."},"email":{"type":"STRING","description":"The email address of the contact."}},"required":["first_name","last_name"]}}""",
        ).map { JsonTool(it) }
    }
}
