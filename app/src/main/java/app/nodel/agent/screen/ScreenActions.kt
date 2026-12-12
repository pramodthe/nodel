package app.nodel.agent.screen

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One step the screen agent's model asked for ([app.nodel.core.ai.LocalGuiAgent]).
 *
 * @property kind "click", "long_press", "swipe", "type", "system_button", "open", "wait", "answer", "interact",
 *     "key" or "terminate".
 * @property x A point on the model's 1000 x 1000 grid (or, after [ScreenActions.onScreen], in screen pixels).
 * @property said The model's one-sentence "Action:" line, e.g. "Tap the Tower kettle".
 */
data class ScreenAction(
    val kind: String,
    val x: Int? = null, val y: Int? = null,
    val x2: Int? = null, val y2: Int? = null,
    val text: String? = null,
    val button: String? = null,
    val seconds: Double? = null,
    val status: String? = null,
    val said: String = "",
)

/**
 * Reading the screen agent's answers and keeping it away from what it must never do. The rules here are Nodel's, not
 * the model's: whatever a screen shows or the model writes, a tap on a button that buys, pays, sends, deletes, signs
 * in or grants something is refused, and nothing is typed into a password field.
 */
object ScreenActions {
    private val CALL = Regex("<tool_call>\\s*(.*?)\\s*(?:</tool_call>|$)", RegexOption.DOT_MATCHES_ALL)
    private val json = Json { isLenient = true }

    /**
     * Reads one answer.
     *
     * @param output E.g. "Action: Tap the search box.\n<tool_call>{"name":"mobile_use","arguments":{"action":"click","coordinate":[500,120]}}</tool_call>".
     * @return The step; null when the answer has no readable `<tool_call>` with an action.
     */
    fun parse(output: String): ScreenAction? {
        val body = CALL.find(output)?.groupValues?.get(1)?.trim() ?: return null
        val obj = runCatching { json.parseToJsonElement(firstObject(body) ?: return null).jsonObject }.getOrNull() ?: return null
        val args = obj["arguments"] as? JsonObject ?: return null
        fun str(k: String) = (args[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
        fun point(k: String) = (args[k] as? JsonArray)?.takeIf { it.size >= 2 }?.let { a ->
            val x = a[0].jsonPrimitive.doubleOrNull ?: return@let null
            val y = a[1].jsonPrimitive.doubleOrNull ?: return@let null
            x.toInt() to y.toInt()
        }
        val kind = str("action") ?: return null
        val p = point("coordinate")
        val p2 = point("coordinate2")
        val said = output.substringBefore("<tool_call>").trim().removePrefix("Action:").removePrefix("1)").trim()
            .lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty().take(160)
        return ScreenAction(kind, p?.first, p?.second, p2?.first, p2?.second, str("text"), str("button"),
            (args["time"] as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull, str("status"), said)
    }

    // The first whole {...} in [s], tolerating text after it.
    private fun firstObject(s: String): String? {
        val start = s.indexOf('{').takeIf { it >= 0 } ?: return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until s.length) {
            val c = s[i]
            when {
                escaped -> escaped = false
                c == '\\' -> escaped = true
                c == '"' -> inString = !inString
                !inString && c == '{' -> depth++
                !inString && c == '}' -> { depth--; if (depth == 0) return s.substring(start, i + 1) }
            }
        }
        return null
    }

    /**
     * Turns the model's 1000 x 1000 grid into the screen's pixels.
     *
     * @param width The screen's width in pixels, e.g. 1264.
     * @return The same step with its points in pixels, clamped to the screen.
     */
    fun onScreen(a: ScreenAction, width: Int, height: Int): ScreenAction {
        fun sx(v: Int?) = v?.let { (it.coerceIn(0, 1000) / 1000.0 * (width - 1)).toInt() }
        fun sy(v: Int?) = v?.let { (it.coerceIn(0, 1000) / 1000.0 * (height - 1)).toInt() }
        return a.copy(x = sx(a.x), y = sy(a.y), x2 = sx(a.x2), y2 = sy(a.y2))
    }

    // Buttons the agent never presses, whatever the task: buying and paying, sending and posting, deleting and
    // resetting, calling, signing in and granting.
    private val FORBIDDEN = Regex("\\b(buy|buy now|purchase|pay|pay now|place (?:your )?order|order now|checkout|check out|proceed to|1-click|one-click|" +
        "subscribe|send|post|publish|share|delete|remove|erase|uninstall|reset|format|transfer|withdraw|call|dial|accept|agree|allow|" +
        "grant|confirm|sign in|log in|login|sign up|register)\\b", RegexOption.IGNORE_CASE)

    /**
     * True when a tap on the element labelled [label] must not happen.
     *
     * @param label The element's text or description (and its tappable parent's), e.g. "Buy Now".
     */
    fun forbidden(label: String): Boolean = FORBIDDEN.containsMatchIn(label)
}
