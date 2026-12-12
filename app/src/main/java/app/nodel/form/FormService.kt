package app.nodel.form

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.nodel.AppGraph
import app.nodel.core.ui.CardRadius
import app.nodel.core.ui.ChoicePill
import app.nodel.core.ui.InkPill
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.NodelTheme
import app.nodel.core.ui.softShadow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * "Fill this form": Nodel reads the text fields of the form on the screen, works out which of the user's details goes in
 * which ([FormRules], rules only), and shows a card over the form with what it would type. Nothing is typed until the
 * user taps Fill; ID numbers are masked and filled only when ticked; passwords, card and bank fields are never filled;
 * and Nodel never presses Send, Submit or Pay: the user checks the form and sends it.
 *
 * It's an accessibility service the user turns on in the phone's Settings → Accessibility → Nodel form filling. It
 * reads the screen only when asked: the accessibility button (or shortcut) while the form is open, or "fill the form on
 * my phone" said to the Nodel device ([app.nodel.link.LinkService]). The values come from the phone (Personal's records
 * and the user's name) and stay on it. Limits: only fields on screen are read (scroll and ask again for more), drop-downs
 * and date pickers are left, and apps that hide their fields from accessibility (many banking apps) can't be filled.
 */
class FormService : AccessibilityService() {
    /** The service's coroutines, on the main thread (overlays and the accessibility tree are used from it). */
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var overlay: View? = null
    private var owner: OverlayOwner? = null

    override fun onServiceConnected() {
        instance = this
        accessibilityButtonController.registerAccessibilityButtonCallback(object : AccessibilityButtonController.AccessibilityButtonCallback() {
            override fun onClicked(controller: AccessibilityButtonController) {
                scope.launch { Log.i(TAG, "button: ${offer().first}") }
            }
        })
        Log.i(TAG, "form filling on")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit   // reads only when asked
    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        hide()
        scope.cancel()
        return super.onUnbind(intent)
    }

    /**
     * Reads the form on the screen and shows what Nodel would fill. Call on the main thread.
     *
     * @return The state ("tap" when the card is up, else "failed") and a line to say, e.g. "It's on the phone: check the
     *     5 fields Nodel would fill and tap Fill."
     */
    suspend fun offer(): Pair<String, String> {
        var root = rootInActiveWindow ?: return "failed" to "Nodel can't see the phone's screen right now."
        if (root.packageName == packageName) return "failed" to "Open the form on the phone first: Nodel itself is on the screen."
        var found = FormReader.fields(root)
        // Chrome builds a page's part of the tree a moment after a service first asks: read again a few times.
        var tries = 1
        while (found.isEmpty() && tries < 4) {
            delay(700)
            root = rootInActiveWindow ?: break
            found = FormReader.fields(root)
            tries++
        }
        if (tries > 1) Log.i(TAG, "read $tries times")
        if (found.isEmpty()) {
            Log.i(TAG, "no fields in ${root.packageName}")
            if (app.nodel.BuildConfig.DEBUG) FormReader.outline(root).forEach { Log.i(TAG, it) }
            return "failed" to "There's no form with text fields on the phone's screen."
        }
        val profile = withContext(Dispatchers.IO) { FormProfiles.load(applicationContext) }
        val plan = FormRules.plan(found.map { it.first }, profile)
        val fills = plan.count { it is FieldPlan.Fill }
        // Which slots, never the values.
        Log.i(TAG, "form: ${found.size} fields, ${plan.joinToString { p -> if (p is FieldPlan.Fill) p.slot.name else (p as FieldPlan.Leave).why.name }}")
        if (fills == 0) return "failed" to "Nodel doesn't know what goes in this form's fields."
        show(plan, found.associate { it.first.id to it.second })
        return "tap" to "It's on the phone: check the $fills field${if (fills == 1) "" else "s"} Nodel would fill and tap Fill."
    }

    private fun show(plan: List<FieldPlan>, nodes: Map<String, AccessibilityNodeInfo>) {
        showOverlay {
            FormCard(plan, onFill = { chosen -> Log.i(TAG, "Fill tapped (${chosen.size})"); fill(chosen, nodes) },
                onCancel = { Log.i(TAG, "Cancel tapped"); hide() })
        }
        Log.i(TAG, "card shown")
    }

    /**
     * Shows [content] in a card window over whatever is on the screen, at the bottom, replacing any card shown before.
     * Only the card takes touches; the app under it keeps the rest. Call on the main thread.
     *
     * @param touchable False for a line that only informs (taps go through to the app).
     */
    internal fun showOverlay(touchable: Boolean = true, content: @Composable () -> Unit) {
        hide()
        val o = OverlayOwner().also { owner = it }
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent { NodelTheme { content() } }
        }
        o.start()
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM }
        getSystemService(WindowManager::class.java).addView(view, lp)
        overlay = view
    }

    /** Shows [text] as a short line over the screen for [ms], then takes it away. */
    internal fun note(text: String, ms: Long = 4_000) {
        showOverlay(touchable = false) { Note(text) }
        val shown = overlay
        scope.launch { delay(ms); if (overlay === shown) hide() }
    }

    /** Takes the card away. */
    internal fun hideOverlay() = hide()

    /** The window on the screen now, unless it is Nodel's own; null when there is none. */
    internal fun screen(): AccessibilityNodeInfo? = rootInActiveWindow?.takeIf { it.packageName != packageName }

    // ---- For the screen agent (agent/screen/ScreenAgent): seeing the screen and touching it like a finger.

    /** A screenshot of the whole screen (Android 11+, the service's own capture); null if the phone refused. */
    internal suspend fun screenshot(): android.graphics.Bitmap? = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val buffer = result.hardwareBuffer
                val bitmap = android.graphics.Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                buffer.close()
                if (cont.isActive) cont.resumeWith(Result.success(bitmap))
            }
            override fun onFailure(errorCode: Int) {
                Log.w(TAG, "screenshot refused: $errorCode")
                if (cont.isActive) cont.resumeWith(Result.success(null))
            }
        })
    }

    /** Touches the screen along [points] for [ms] (one point: a tap or a long press; two: a swipe). */
    internal suspend fun touch(points: List<Pair<Float, Float>>, ms: Long): Boolean = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val path = android.graphics.Path().apply {
            moveTo(points[0].first, points[0].second)
            points.drop(1).forEach { (x, y) -> lineTo(x, y) }
        }
        val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, ms)
        val ok = dispatchGesture(android.accessibilityservice.GestureDescription.Builder().addStroke(stroke).build(), object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) { if (cont.isActive) cont.resumeWith(Result.success(true)) }
            override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) { if (cont.isActive) cont.resumeWith(Result.success(false)) }
        }, null)
        if (!ok && cont.isActive) cont.resumeWith(Result.success(false))
    }

    /** Presses Back, Home or another system button ([AccessibilityService.GLOBAL_ACTION_BACK]…). */
    internal fun press(action: Int): Boolean = performGlobalAction(action)

    /** The text field that has the keyboard now; null when none has. */
    internal fun focusedField(): AccessibilityNodeInfo? = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)

    /**
     * What a touch at ([x], [y]) would land on: the smallest visible element there, with its tappable parent's words.
     *
     * @return Its words for the safety check (its own text and description, and its tappable parent's), e.g. "Buy Now";
     *     empty when nothing readable is there.
     */
    internal fun labelAt(x: Int, y: Int): String {
        val root = rootInActiveWindow ?: return ""
        val r = android.graphics.Rect()
        var best: AccessibilityNodeInfo? = null
        fun visit(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 60) return
            n.getBoundsInScreen(r)
            if (!r.contains(x, y)) return
            best = n
            for (i in 0 until n.childCount) visit(n.getChild(i), depth + 1)
        }
        visit(root, 0)
        val words = mutableListOf<String>()
        var x0: AccessibilityNodeInfo? = best
        var hops = 0
        while (x0 != null && hops < 4) {
            listOfNotNull(x0.text?.toString(), x0.contentDescription?.toString()).filter { it.isNotBlank() }.forEach { words += it }
            if (x0.isClickable && words.isNotEmpty()) break
            x0 = x0.parent
            hops++
        }
        return words.distinct().joinToString(" · ").take(200)
    }

    private fun fill(chosen: List<FieldPlan.Fill>, nodes: Map<String, AccessibilityNodeInfo>) {
        var done = 0
        for (f in chosen) {
            val node = nodes[f.field.id] ?: continue
            node.refresh()
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, f.value) }
            if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) done++
        }
        Log.i(TAG, "filled $done of ${chosen.size} fields")
        note("Filled $done field${if (done == 1) "" else "s"}. Check the form, then send it yourself.", 3_500)
    }

    private fun hide() {
        overlay?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        overlay = null
        owner?.stop()
        owner = null
    }

    companion object {
        const val TAG = "NodelForm"

        /** The running service, while the user has it turned on; null otherwise. */
        @Volatile var instance: FormService? = null
            private set

        /**
         * Offers to fill the form on the screen, for the Nodel device ([app.nodel.link.LinkActions.FILL_FORM]).
         *
         * @return The state and line for the hub; "failed" with how to turn it on when the service is off.
         */
        suspend fun request(): Pair<String, String> = withContext(Dispatchers.Main) {
            instance?.offer() ?: ("failed" to "Turn on Nodel's screen helper first: the phone's Settings, Accessibility, Nodel screen helper.")
        }
    }
}

/** The card over the form: each field Nodel would fill, ticked (ID numbers masked and unticked), what it leaves, and Fill. */
@Composable
private fun FormCard(plan: List<FieldPlan>, onFill: (List<FieldPlan.Fill>) -> Unit, onCancel: () -> Unit) {
    val t = LocalTokens.current
    val fills = plan.filterIsInstance<FieldPlan.Fill>()
    val left = plan.filterIsInstance<FieldPlan.Leave>()
    val chosen = remember { mutableStateMapOf<String, Boolean>().apply { fills.forEach { put(it.field.id, !it.slot.sensitive) } } }
    val count = fills.count { chosen[it.field.id] == true }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).softShadow(CardRadius).clip(CardRadius).background(t.card).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Fill this form with your details?", style = MaterialTheme.typography.titleMedium, color = t.text)
        Text("From your notes on this phone. Nothing is typed until you tap Fill, and Nodel never sends the form.",
            style = MaterialTheme.typography.bodySmall, color = t.muted)
        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
            fills.forEach { f ->
                val on = chosen[f.field.id] == true
                Row(Modifier.fillMaxWidth().clickable { chosen[f.field.id] = !on }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, { chosen[f.field.id] = it }, colors = CheckboxDefaults.colors(checkedColor = t.ink, checkmarkColor = t.inkLabel))
                    Column {
                        Text(f.slot.title, style = MaterialTheme.typography.labelSmall, color = t.muted)
                        Text(if (f.slot.sensitive) FormRules.mask(f.value) else f.value, style = MaterialTheme.typography.bodyMedium, color = t.text)
                    }
                }
            }
            if (left.isNotEmpty()) Text("Left empty: " + left.joinToString("; ") { "${it.field.label.take(28)} (${it.why.said})" },
                style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(top = 6.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            ChoicePill("Cancel", false, onCancel)
            InkPill(if (count == 0) "Fill" else "Fill $count", enabled = count > 0) { onFill(fills.filter { chosen[it.field.id] == true }) }
        }
    }
}

@Composable
private fun Note(text: String) {
    val t = LocalTokens.current
    Text(text, style = MaterialTheme.typography.bodyMedium, color = t.text,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).softShadow(CardRadius).clip(CardRadius).background(t.card).padding(20.dp))
}

/** A lifecycle and saved state for Compose in a window the service adds (there is no activity to lend them). */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    fun start() {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun stop() { registry.currentState = Lifecycle.State.DESTROYED }
}

/** Reads the text fields of the window on the screen. */
object FormReader {
    private val BROWSER_BAR = Regex("(url_bar|omnibox|search_box|search_src_text|location_bar|address_bar)$")

    /** Debug: the tree's shape (class, id, children, editable), no text, for when no field is found. */
    fun outline(root: AccessibilityNodeInfo): List<String> {
        val out = mutableListOf<String>()
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || out.size > 120) return
            out += "  ".repeat(d.coerceAtMost(30)) + "${n.className?.toString()?.substringAfterLast('.')} ${n.viewIdResourceName?.substringAfter(":id/").orEmpty()} " +
                "children=${n.childCount} editable=${n.isEditable} visible=${n.isVisibleToUser}"
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        walk(root, 0)
        return out
    }

    /**
     * Returns the editable fields on the screen, in order, each with what the screen calls it.
     *
     * @return Each field with its node (for filling); at most 40; empty when the screen has none.
     */
    fun fields(root: AccessibilityNodeInfo): List<Pair<FormField, AccessibilityNodeInfo>> {
        val out = mutableListOf<Pair<FormField, AccessibilityNodeInfo>>()
        var before = ""      // the last short text seen, often the field's label on a web page
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 40 || out.size >= 40) return
            // An app's fields say they are editable; Chrome's web inputs are EditTexts that may not (and may not say
            // they are visible), so both count. A browser's own address or search bar is not the form's.
            val field = (n.isEditable || n.className?.toString() == "android.widget.EditText") && n.isEnabled
            if (field && BROWSER_BAR.containsMatchIn(n.viewIdResourceName.orEmpty())) return
            if (field) {
                val text = n.text?.toString().orEmpty()
                val hint = n.hintText?.toString().orEmpty()
                val showingHint = n.isShowingHintText || (text.isNotEmpty() && text == hint)
                val names = listOf(n.labeledBy?.text?.toString(), hint, n.contentDescription?.toString(), if (showingHint) text else null,
                    n.viewIdResourceName?.substringAfter(":id/"), before)
                    .mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }.distinct()
                out += FormField("f${out.size}", names.joinToString(" · "), n.inputType, n.isPassword, filled = text.isNotBlank() && !showingHint) to n
                before = ""
                return
            }
            n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 60 }?.let { before = it }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        return out
    }
}

/** The user's own details for forms: Personal's records that are theirs (never Secret's) and You → Your name. */
object FormProfiles {
    /**
     * Loads what Nodel can fill a form with.
     *
     * @return The profile; empty fields when Nodel doesn't know them.
     */
    suspend fun load(context: Context): FormProfile {
        val graph = AppGraph.get(context)
        val rows = runCatching {
            graph.personalGraph.lock.withLock {
                graph.memory.use { m ->
                    m.client.db.runRaw("""
                        MATCH (n) WHERE (n:Identifier OR n:ContactPoint OR n:Address) AND n.whose = ${'$'}me
                        RETURN labels(n)[0] AS kind, n.label AS label, n.value AS value, n.medium AS medium, toString(n.on) AS on
                        ORDER BY on DESC
                    """.trimIndent(), mapOf("me" to app.nodel.personal.PersonalText.ME))
                }
            }
        }.getOrElse { Log.w(FormService.TAG, "couldn't read Personal's records: ${it.message}"); emptyList() }
        fun first(kind: String, medium: String? = null) = rows.firstOrNull { it["kind"] == kind && (medium == null || it["medium"] == medium) }?.get("value") as? String
        return FormProfile(
            name = app.nodel.memory.MemoryPrefs.yourName(context),
            email = first("ContactPoint", "email"),
            phone = first("ContactPoint", "phone"),
            address = first("Address"),
            ids = rows.filter { it["kind"] == "Identifier" }.mapNotNull { r -> (r["label"] as? String)?.let { l -> (r["value"] as? String)?.let { l to it } } }
                .distinctBy { it.first.lowercase() }.toMap(),
        )
    }
}
