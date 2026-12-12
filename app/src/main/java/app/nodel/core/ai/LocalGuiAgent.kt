package app.nodel.core.ai

import android.content.Context
import android.graphics.Bitmap
import app.nodel.core.ai.engine.Engine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * GUI-Owl 1.5 2B Instruct (Alibaba's Mobile-Agent team, MIT licence), a model trained to operate a phone: given a
 * screenshot, the task and the steps so far, it answers with one action ("Action: tap the search box" and a
 * `<tool_call>` with `click` at a point on a 1000 x 1000 grid, `type`, `swipe`, `system_button`, `open`, `terminate`…).
 * Its engine is [Engine.GUI] (see [MediaModel]); the screenshot never leaves the phone.
 *
 * The prompt is the one its own runner uses (`Mobile-Agent-v3.5/mobile_use`): the same system message, the instruction
 * before the screenshot, earlier steps summarised as text. Unlike that runner, only the current screenshot is sent, not
 * the last four, to keep each step small on the phone. Weights: the community GGUF conversion
 * `mradermacher/GUI-Owl-1.5-2B-Instruct-GGUF` (Q4_K_M and its Q8_0 image part), copied into `files/models/`; this is the
 * first model in Nodel that isn't Liquid's, here to be measured (`agent/screen/ScreenAgent`).
 */
class LocalGuiAgent(context: Context) : MediaModel(context, Engine.GUI, MODEL_FILE, MMPROJ_FILE, 900_000_000L, 400_000_000L, 8192, TAG) {
    /**
     * The next action for [instruction] on the screen in [screen].
     *
     * @param screen The phone's screen now, any size: sent with its longest side at [maxSide] pixels.
     * @param instruction The task, e.g. "Add the cheapest kettle under £40 to the basket".
     * @param previous What was done so far, one short sentence a step ("Tap the Tower kettle"); empty at the start.
     * @return The model's whole answer ("Action: …" then a `<tool_call>` block) and how long it took, in ms.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't on the phone or won't load; OTHER if the request fails.
     */
    suspend fun next(screen: Bitmap, instruction: String, previous: List<String>, maxSide: Int = SCREEN_SIDE): Pair<String, Long> {
        val today = LocalDate.now()
        val date = "Today's date is: $today ${today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}."
        val steps = if (previous.isEmpty()) "None" else previous.mapIndexed { i, s -> "Step ${i + 1}: $s" }.joinToString("\n")
        val prompt = "Please generate the next move according to the UI screenshot, instruction and previous actions.\n\n" +
            "Instruction: $date$instruction\n\nPrevious actions:\n$steps"
        val image = buildJsonObject {
            put("type", "image_url")
            put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64," + jpegBase64(screen, maxSide)) })
        }
        return request(image, prompt, grammar = null, maxTokens = 160, system = SYSTEM, textFirst = true)
    }

    // Debug: where to run it while it's measured ("cpu" or "npu"); null keeps the usual order.
    override fun units(): List<Pair<String, List<String>>> = unit?.let { u -> LocalLlm.UNITS.filter { it.first == u } } ?: super.units()

    companion object {
        /** Debug: "cpu" or "npu" to measure one; null for the NPU, then the CPU. */
        @Volatile var unit: String? = null
        const val TAG = "NodelGui"
        const val MODEL_FILE = "GUI-Owl-1.5-2B-Instruct.Q4_K_M.gguf"
        const val MMPROJ_FILE = "GUI-Owl-1.5-2B-Instruct.mmproj-Q8_0.gguf"
        /** The longest side a screenshot is sent at: small text still readable, about 700 image tokens. */
        const val SCREEN_SIDE = 1280

        // GUI-Owl's own mobile system prompt (Mobile-Agent-v3.5/mobile_use/utils.py), word for word.
        private val SYSTEM = """# Tools

You may call one or more functions to assist with the user query.

You are provided with function signatures within <tools></tools> XML tags:
<tools>
{"type": "function", "function": {"name_for_human": "mobile_use", "name": "mobile_use", "description": "Use a touchscreen to interact with a mobile device, and take screenshots.
* This is an interface to a mobile device with touchscreen. You can perform actions like clicking, typing, swiping, etc.
* Some applications may take time to start or process actions, so you may need to wait and take successive screenshots to see the results of your actions.
* The screen's resolution is 1000x1000.
* Make sure to click any buttons, links, icons, etc with the cursor tip in the center of the element. Don't click boxes on their edges unless asked.", "parameters": {"properties": {"action": {"description": "The action to perform. The available actions are:
* `key`: Perform a key event on the mobile device.
    - This supports adb's `keyevent` syntax.
    - Examples: \"volume_up\", \"volume_down\", \"power\", \"camera\", \"clear\".
* `click`: Click the point on the screen with coordinate (x, y).
* `long_press`: Press the point on the screen with coordinate (x, y) for specified seconds.
* `swipe`: Swipe from the starting point with coordinate (x, y) to the end point with coordinates2 (x2, y2).
* `type`: Input the specified text into the activated input box.
* `system_button`: Press the system button.
* `open`: Open an app on the device.
* `wait`: Wait specified seconds for the change to happen.
* `answer`: Terminate the current task and output the answer.
* `interact`: Resolve the blocking window by interacting with the user.
* `terminate`: Terminate the current task and report its completion status.", "enum": ["key", "click", "long_press", "swipe", "type", "system_button", "open", "wait", "answer", "interact", "terminate"], "type": "string"}, "coordinate": {"description": "(x, y): The x (pixels from the left edge) and y (pixels from the top edge) coordinates to move the mouse to. Required only by `action=click`, `action=long_press`, and `action=swipe`.", "type": "array"}, "coordinate2": {"description": "(x, y): The x (pixels from the left edge) and y (pixels from the top edge) coordinates to move the mouse to. Required only by `action=swipe`.", "type": "array"}, "text": {"description": "Required only by `action=key`, `action=type`, `action=open`, `action=answer`,and `action=interact`.", "type": "string"}, "time": {"description": "The seconds to wait. Required only by `action=long_press` and `action=wait`.", "type": "number"}, "button": {"description": "Back means returning to the previous interface, Home means returning to the desktop, Menu means opening the application background menu, and Enter means pressing the enter. Required only by `action=system_button`", "enum": ["Back", "Home", "Menu", "Enter"], "type": "string"}, "status": {"description": "The status of the task. Required only by `action=terminate`.", "type": "string", "enum": ["success", "failure"]}}, "required": ["action"], "type": "object"}, "args_format": "Format the arguments as a JSON object."}}
</tools>

For each function call, return a json object with function name and arguments within <tool_call></tool_call> XML tags:
<tool_call>
{"name": <function-name>, "arguments": <args-json-object>}
</tool_call>

# Response format

Response format for every step:
1) Action: a short imperative describing what to do in the UI.
2) A single <tool_call>...</tool_call> block containing only the JSON: {"name": <function-name>, "arguments": <args-json-object>}.

Rules:
- Output exactly in the order: Action, <tool_call>.
- Be brief: one sentence for Action.
- Do not output anything else outside those two parts.
- If finishing, use action=terminate in the tool call."""
    }
}
