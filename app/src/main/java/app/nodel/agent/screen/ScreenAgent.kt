package app.nodel.agent.screen

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import app.nodel.core.ai.LocalGuiAgent
import app.nodel.form.FormService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The on-device screen agent, being measured (branch `evals/gui-agent`): GUI-Owl 1.5 2B ([LocalGuiAgent]) looks at a
 * screenshot and asks for one action at a time; Nodel's screen helper ([FormService]) takes the screenshot and does the
 * action like a finger (taps, swipes, typing, Back, Home, opening an app). Everything stays on the phone.
 *
 * Nodel's rules stand between the model and the screen ([ScreenActions.forbidden]): a tap on anything that buys, pays,
 * sends, deletes, calls, signs in or grants is refused and the task stops; nothing is typed into a password field; it
 * stops after [maxSteps] steps, when asked to stop, or when the model asks for the user (`interact`).
 *
 * The log ([TAG]) says per step the kind of action, the model's seconds and what happened; the model's "Action:" line
 * too, which names what is on the screen, so this runs only on test screens and system apps while being measured.
 * Limits: one screenshot per step (not the last four GUI-Owl's own runner sends); no card on the screen yet while it
 * works (a card would be in its own screenshots).
 */
object ScreenAgent {
    const val TAG = "NodelScreen"

    @Volatile private var stopping = false
    private var model: LocalGuiAgent? = null

    /** One step: what the model said and asked, how long it thought, and what happened. */
    data class Step(val n: Int, val said: String, val kind: String, val modelMs: Long, val outcome: String)

    /** How a task ended: "success"/"failure" (the model's own verdict), "blocked: …", "steps", "stopped", "error: …". */
    data class Run(val instruction: String, val steps: List<Step>, val end: String, val ms: Long)

    /** Asks a running task to stop after its current step. */
    fun stop() { stopping = true }

    /** Debug: runs the model on [unit] ("cpu", "npu", or null for the usual order) from the next step on. */
    suspend fun useUnit(context: Context, unit: String?) {
        LocalGuiAgent.unit = unit
        model = null
        app.nodel.core.ai.engine.Engine.GUI.stop(context.applicationContext)
    }

    /**
     * Runs [instruction] on whatever is on the screen now.
     *
     * @param maxSteps The most steps, e.g. 12.
     * @param side The screenshot's longest side sent to the model, e.g. 1280.
     * @return What happened, step by step; logged as it goes.
     */
    suspend fun run(context: Context, instruction: String, maxSteps: Int = 12, side: Int = LocalGuiAgent.SCREEN_SIDE): Run {
        val t0 = System.currentTimeMillis()
        val helper = FormService.instance ?: return Run(instruction, emptyList(), "error: the screen helper is off", 0)
        val agent = model ?: LocalGuiAgent(context.applicationContext).also { model = it }
        stopping = false
        val steps = mutableListOf<Step>()
        val previous = mutableListOf<String>()
        var end = "steps"
        Log.i(TAG, "task: $instruction")
        try {
            for (n in 1..maxSteps) {
                if (stopping) { end = "stopped"; break }
                val shot = withContext(Dispatchers.Main) { helper.screenshot() } ?: run { end = "error: no screenshot"; null } ?: break
                var (out, ms) = agent.next(shot, instruction, previous, side)
                var action = ScreenActions.parse(out)
                if (action == null) {
                    // As GUI-Owl's runner does: ask once more, reminding it of the format.
                    val (again, ms2) = agent.next(shot, "$instruction\n\n$FORMAT_HINT", previous, side)
                    out = again; ms += ms2
                    action = ScreenActions.parse(again)
                }
                if (action == null) { end = "error: unreadable answer"; Log.w(TAG, "step $n: unreadable: ${out.take(160)}"); break }
                val a = ScreenActions.onScreen(action, shot.width, shot.height)
                val outcome = withContext(Dispatchers.Main) { act(helper, context, a) }
                steps += Step(n, a.said, a.kind, ms, outcome)
                Log.i(TAG, "step $n: ${a.kind} (${ms} ms) → $outcome · ${a.said}")
                previous += a.said.ifBlank { a.kind }
                when {
                    outcome.startsWith("blocked") || outcome.startsWith("needs you") -> { end = outcome; break }
                    a.kind == "terminate" -> { end = a.status ?: "terminate"; break }
                    a.kind == "answer" -> { end = "success"; break }
                }
                delay(SETTLE_MS)
            }
        } catch (e: Exception) {
            end = "error: ${e.message?.take(120)}"
            Log.w(TAG, "task failed", e)
        }
        val run = Run(instruction, steps, end, System.currentTimeMillis() - t0)
        Log.i(TAG, "done: $end in ${steps.size} steps, ${run.ms / 1000.0} s; model ${steps.sumOf { it.modelMs } / 1000.0} s")
        return run
    }

    // Does one step on the screen. Returns what happened, e.g. "tapped", "blocked: Buy Now".
    private suspend fun act(h: FormService, context: Context, a: ScreenAction): String = when (a.kind) {
        "click", "long_press" -> {
            val x = a.x; val y = a.y
            if (x == null || y == null) "no point"
            else {
                val label = h.labelAt(x, y)
                if (ScreenActions.forbidden(label)) "blocked: ${label.take(60)}"
                else if (h.touch(listOf(x.toFloat() to y.toFloat()), if (a.kind == "click") 60 else ((a.seconds ?: 1.0) * 1000).toLong().coerceIn(500, 3000))) "tapped" else "touch failed"
            }
        }
        "swipe" -> if (a.x == null || a.y == null || a.x2 == null || a.y2 == null) "no points"
            else if (h.touch(listOf(a.x.toFloat() to a.y.toFloat(), a.x2.toFloat() to a.y2.toFloat()), 350)) "swiped" else "touch failed"
        "type" -> {
            val field = h.focusedField()
            when {
                field == null -> "no field"
                field.isPassword -> "blocked: a password field"
                else -> {
                    val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, a.text.orEmpty()) }
                    if (field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) "typed" else "type failed"
                }
            }
        }
        "system_button" -> when (a.button) {
            "Back" -> if (h.press(AccessibilityService.GLOBAL_ACTION_BACK)) "back" else "failed"
            "Home" -> if (h.press(AccessibilityService.GLOBAL_ACTION_HOME)) "home" else "failed"
            "Enter" -> if (h.focusedField()?.performAction(android.R.id.accessibilityActionImeEnter) == true) "enter" else "no field"
            else -> "unsupported button"
        }
        "open" -> if (open(context, a.text.orEmpty())) "opened" else "no such app"
        "wait" -> { delay(((a.seconds ?: 2.0) * 1000).toLong().coerceIn(500, 5000)); "waited" }
        "terminate", "answer" -> "done"
        "interact", "key" -> "needs you: ${a.text?.take(60).orEmpty()}"
        else -> "unsupported: ${a.kind}"
    }

    // Opens the installed app whose name is [name] (or starts with it).
    private fun open(context: Context, name: String): Boolean {
        if (name.isBlank()) return false
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val want = name.trim().lowercase()
        val hit = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == want }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().startsWith(want) } ?: return false
        return runCatching {
            context.startActivity(pm.getLaunchIntentForPackage(hit.activityInfo.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        }.getOrDefault(false)
    }

    /** Debug: opens [url] in Chrome, for a task that starts on a test page. */
    fun openPage(context: Context, url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.android.chrome").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private const val SETTLE_MS = 1_500L
    private const val FORMAT_HINT = "Your previous response could not be parsed. Reply again for the same screenshot and output exactly one " +
        "<tool_call>...</tool_call> block containing a single JSON object with the keys \"name\" and \"arguments\"."
}
