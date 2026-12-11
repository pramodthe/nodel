package app.nodel.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.nodel.AppGraph
import app.nodel.core.ai.ModelInstaller
import app.nodel.core.ui.Fur
import app.nodel.core.ui.IconDisc
import app.nodel.core.ui.InkPill
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.NodelTokens
import app.nodel.core.ui.flatCard
import app.nodel.core.ui.pageWash
import app.nodel.demo.DemoMemoryLoader
import app.nodel.home.Mascot
import app.nodel.memory.MemoryPrefs
import kotlinx.coroutines.launch

/** First-run state: whether onboarding is done, and what the user picked Nodel for. */
object Onboarding {
    /**
     * A part of Nodel a user can pick in onboarding (and later in You): Home shows what was picked.
     *
     * @param id How it's stored, e.g. "health".
     * @param always True for the part that can't be turned off (notes and memory are what Nodel is).
     */
    enum class Part(val id: String, val title: String, val sub: String, val always: Boolean = false) {
        MEMORY("memory", "Notes & memory", "Found again when you ask", always = true),
        TODOS("todos", "To-dos", "What's due and what you promised"),
        HEALTH("health", "Health", "Meals, steps, medicines, lab results"),
        DOCUMENTS("documents", "Documents", "Receipts, letters and tickets"),
        PLACES("places", "Places & map", "What's near you, offline"),
        VOICE("voice", "Voice", "Speak your notes and questions"),
    }

    private fun prefs(c: Context) = c.getSharedPreferences("nodel", Context.MODE_PRIVATE)
    fun done(c: Context) = prefs(c).getBoolean("onboarded", false)
    fun markDone(c: Context) = prefs(c).edit().putBoolean("onboarded", true).apply()

    /**
     * Returns what the user picked Nodel for ([Part] ids), or null when they never picked (an install from before the
     * question existed, or onboarding skipped): Home then shows everything.
     */
    fun interests(c: Context): Set<String>? = prefs(c).getStringSet("interests", null)?.toSet()

    /** Saves the picks; null goes back to showing everything. */
    fun setInterests(c: Context, picked: Set<String>?) {
        prefs(c).edit().apply { if (picked == null) remove("interests") else putStringSet("interests", picked + Part.MEMORY.id) }.apply()
    }
}

private fun look(p: Onboarding.Part, t: NodelTokens): Pair<ImageVector, Color> = when (p) {
    Onboarding.Part.MEMORY -> Icons.Outlined.Hub to t.violet
    Onboarding.Part.TODOS -> Icons.Outlined.TaskAlt to t.amber
    Onboarding.Part.HEALTH -> Icons.Outlined.FavoriteBorder to t.mint
    Onboarding.Part.DOCUMENTS -> Icons.Outlined.Description to t.link
    Onboarding.Part.PLACES -> Icons.Outlined.Map to t.ok
    Onboarding.Part.VOICE -> Icons.Outlined.Mic to t.violet
}

private const val STEPS = 4

/**
 * Onboarding, in four steps: what Nodel is, what the user wants it for (which shapes Home), their name and the
 * permissions those picks need (each asked with its reason, all optional), and the model downloads. Skip goes straight to
 * the downloads; Back steps back.
 *
 * @param onDone Called once the user starts: the picks and the name are saved by then.
 */
@Composable
fun OnboardingScreen(graph: AppGraph, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val t = LocalTokens.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf(Onboarding.interests(ctx) ?: setOf(Onboarding.Part.MEMORY.id)) }
    // Only picks the user confirmed are saved: skipping the question leaves Home showing everything.
    var chose by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(MemoryPrefs.yourName(ctx).orEmpty()) }
    var downloading by remember { mutableStateOf(false) }
    BackHandler(enabled = step > 0) { step-- }

    fun finish() {
        if (chose) Onboarding.setInterests(ctx, picked)
        val n = name.trim()
        if (n.isNotEmpty() && n != MemoryPrefs.yourName(ctx)) {
            MemoryPrefs.setYourName(ctx, n)
            // People memory already learned under this name become the user (as You → Your name does).
            graph.scope.launch { runCatching { graph.memory.use { app.nodel.memory.YourName.fold(it, n) } } }
        }
        Onboarding.markDone(ctx); onDone()
    }

    Column(Modifier.fillMaxSize().pageWash(t).systemBarsPadding().imePadding()) {
        // Where the user is in the four steps, with Back and Skip.
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(if (step > 0) t.card else Color.Transparent)
                .clickable(enabled = step > 0, role = Role.Button, onClickLabel = "Back") { step-- }, contentAlignment = Alignment.Center) {
                if (step > 0) Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = t.text, modifier = Modifier.size(20.dp))
            }
            Row(Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = "Step ${step + 1} of $STEPS" },
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(STEPS) { i -> Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(50)).background(if (i <= step) t.ink else t.fill2)) }
            }
            Box(Modifier.width(56.dp), contentAlignment = Alignment.CenterEnd) {
                if (step < STEPS - 1) Text("Skip", style = MaterialTheme.typography.labelLarge, color = t.muted,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { step = STEPS - 1 }.padding(horizontal = 10.dp, vertical = 12.dp))
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (step) {
                0 -> Promise()
                1 -> Picks(picked) { picked = it }
                2 -> AboutYou(picked, name) { name = it }
                else -> Downloads(graph) { downloading = it }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (step == STEPS - 1 && downloading) Text("Stay on this page until the download finishes. If you start now it pauses, and you can carry on in You.",
            style = MaterialTheme.typography.bodySmall, color = t.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp))
        Text(when (step) { 0 -> "Get started"; STEPS - 1 -> "Start using Nodel"; else -> "Continue" },
            style = MaterialTheme.typography.labelLarge, color = t.inkLabel, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(t.ink)
                .clickable(role = Role.Button) { if (step == 1) chose = true; if (step < STEPS - 1) step++ else finish() }.padding(vertical = 16.dp))
    }
}

@Composable
private fun Title(title: String, sub: String, hero: Boolean = false) {
    val t = LocalTokens.current
    Text(title, style = if (hero) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    Text(sub, style = MaterialTheme.typography.bodyMedium, color = t.muted)
}

// Step 1: what Nodel is (the pitch on the landing page and README), in three lines.
@Composable
private fun Promise() {
    val t = LocalTokens.current
    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { Mascot(132.dp) }
    Title("The personal assistant that never leaves your phone.",
        "Talk to it, show it things with the camera, or snap a photo. It remembers what matters and gets things done.", hero = true)
    Column(Modifier.fillMaxWidth().flatCard(t).padding(horizontal = 16.dp, vertical = 4.dp)) {
        InfoRow(Icons.Outlined.Mic, t.violet, "Talk, type or show it", "By voice, text, the camera or a photo. No titles, folders or tags.")
        Line()
        InfoRow(Icons.Outlined.Search, t.link, "It answers and acts", "“What did I promise Tom?” It answers from what you told it, and sets alarms, reminders and texts.")
        Line()
        InfoRow(Icons.Outlined.Lock, t.ok, "It never leaves this phone", "The AI runs here. Once set up, it works without the internet. No account.")
    }
}

// Step 2: what the user wants Nodel for. Home shows what's picked.
@Composable
private fun Picks(picked: Set<String>, onChange: (Set<String>) -> Unit) {
    val t = LocalTokens.current
    Title("What can Nodel help with?", "Pick any. You can change this later in You.")
    Onboarding.Part.entries.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { p ->
                val on = p.always || p.id in picked
                val (icon, tint) = look(p, t)
                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(28.dp)).background(t.card)
                    .border(if (on) 2.dp else 1.dp, if (on) t.ink else t.line, RoundedCornerShape(28.dp))
                    .toggleable(value = on, enabled = !p.always, role = Role.Checkbox) { onChange(if (it) picked + p.id else picked - p.id) }
                    .padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconDisc(icon, tint, 36.dp)
                        Spacer(Modifier.weight(1f))
                        Box(Modifier.size(24.dp).clip(CircleShape).background(if (on) t.ink else Color.Transparent)
                            .border(1.5.dp, if (on) t.ink else t.line, CircleShape), contentAlignment = Alignment.Center) {
                            if (on) Icon(Icons.Outlined.Check, null, tint = t.inkLabel, modifier = Modifier.size(15.dp))
                        }
                    }
                    Text(p.title, style = MaterialTheme.typography.titleSmall)
                    Text(if (p.always) "${p.sub}. Always on." else p.sub, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2)
                }
            }
        }
    }
}

// Step 3: the user's name, and what their picks need Android's permission for, each with its reason. All optional.
@Composable
private fun AboutYou(picked: Set<String>, name: String, onName: (String) -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    var checkins by remember { mutableStateOf(app.nodel.agent.loop.Loop.enabled(ctx)) }
    var mic by remember { mutableStateOf(granted(Manifest.permission.RECORD_AUDIO)) }
    var location by remember { mutableStateOf(granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)) }
    fun checkinsOn() { checkins = true; scope.launch { app.nodel.agent.loop.Loop.setEnabled(ctx, true) } }
    val notifyAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) checkinsOn() }
    val micAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mic = it }
    val locationAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> location = r.values.any { it } }

    Title("A little about you", "So Nodel knows what's yours. Everything here is optional.")
    Column(Modifier.fillMaxWidth().flatCard(t).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Your name", style = MaterialTheme.typography.titleSmall)
        Text("So a letter or bill addressed to you is yours, not someone else's.", style = MaterialTheme.typography.bodySmall, color = t.muted)
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(t.fill).padding(horizontal = 16.dp, vertical = 14.dp)) {
            if (name.isEmpty()) Text("First and last name", style = MaterialTheme.typography.bodyLarge, color = t.faint)
            BasicTextField(name, onName, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text),
                cursorBrush = SolidColor(t.link), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Your name" })
        }
    }
    val rows = buildList<@Composable () -> Unit> {
        if (Onboarding.Part.TODOS.id in picked) add {
            SetupRow(Icons.Outlined.NotificationsActive, "Reminders and check-ins",
                if (checkins) "On" else "Nodel tells you what's due and asks if you did what you said. Needs notifications.", checkins, -1f,
                if (checkins) null else ("Turn on" to {
                    if (android.os.Build.VERSION.SDK_INT >= 33 && !app.nodel.agent.loop.LoopNotifier.canNotify(ctx)) notifyAsk.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else checkinsOn()
                }), doneLabel = "On")
        }
        if (Onboarding.Part.VOICE.id in picked) add {
            SetupRow(Icons.Outlined.Mic, "Microphone", if (mic) "Allowed" else "To hear your voice notes and questions. The audio stays on this phone.", mic, -1f,
                if (mic) null else ("Allow" to { micAsk.launch(Manifest.permission.RECORD_AUDIO) }), doneLabel = "Allowed")
        }
        if (Onboarding.Part.PLACES.id in picked) add {
            SetupRow(Icons.Outlined.Place, "Location", if (location) "Allowed" else "For what's near you and reminders at your places. Read on this phone, never sent.",
                location, -1f, if (location) null else ("Allow" to {
                    locationAsk.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }), doneLabel = "Allowed")
        }
    }
    if (rows.isNotEmpty()) Column(Modifier.fillMaxWidth().flatCard(t).padding(horizontal = 16.dp, vertical = 4.dp)) {
        rows.forEachIndexed { i, row -> if (i > 0) Line(); row() }
    }
}

// Step 4: the models Nodel runs on the phone. Downloaded once; a download resumes if it is interrupted.
@Composable
private fun Downloads(graph: AppGraph, onBusy: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    var llmStatus by remember { mutableStateOf("checking…") }
    var modelsProgress by remember { mutableFloatStateOf(-1f) }
    var embedder by remember { mutableStateOf(if (graph.embedder.isAvailable()) "ready" else "not downloaded") }
    var embedProgress by remember { mutableFloatStateOf(-1f) }
    var d1Ok by remember { mutableStateOf(graph.ai.decider.isInstalled()) }
    var omniOk by remember { mutableStateOf(graph.ai.omni.isInstalled()) }
    var visionOk by remember { mutableStateOf(graph.ai.vision.isInstalled()) }
    var visionProgress by remember { mutableFloatStateOf(-1f) }
    var visionFailed by remember { mutableStateOf(false) }
    var demo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { llmStatus = graph.ai.modelStatus() }
    LaunchedEffect(modelsProgress, embedProgress, visionProgress) { onBusy(listOf(modelsProgress, embedProgress, visionProgress).any { it in 0f..0.999f }) }

    // Understanding needs all three: LFM3 writes, d1 decides (fact learning scored 0.22 with LFM3 alone, 0.79 with d1),
    // and LFM3-Omni reads photos and documents and hears voice.
    val modelsReady = llmStatus == "READY" && d1Ok && omniOk
    val searchReady = embedder == "ready" || embedder.startsWith("verified") || embedder.startsWith("downloaded")
    // The phone's language model (LFM3-1.7B) and decision model (d1-2B), 1.8 GB each, and LFM3-Omni (1.5 GB), downloaded
    // once and together.
    val modelSpecs = listOf(ModelInstaller.llm(graph.ai.local), ModelInstaller.d1(graph.ai.decider), ModelInstaller.d1Image(graph.ai.decider)) +
        ModelInstaller.omni(graph.ai.omni)
    val modelsLeftGb = modelSpecs.filterNot(ModelInstaller::installed).sumOf { it.bytes } / 1e9
    // How many of the three models are still to download (d1 and LFM3-Omni are two files each, one model each).
    val modelsLeft = listOf(modelSpecs.take(1), modelSpecs.drop(1).take(2), modelSpecs.drop(3)).count { files -> files.any { !ModelInstaller.installed(it) } }
    fun getModels() = scope.launch {
        modelsProgress = 0f
        runCatching { ModelInstaller.installAll(modelSpecs) { modelsProgress = it } }
            .onFailure { llmStatus = "download failed"; android.util.Log.w("NodelModels", "model download failed", it) }
        modelsProgress = -1f
        d1Ok = graph.ai.decider.isInstalled()
        omniOk = graph.ai.omni.isInstalled()
        app.nodel.pipeline.OcrWorker.kick(ctx)   // photos and documents kept before Omni arrived
        runCatching { graph.ai.warmUp() }
        if (llmStatus != "download failed") llmStatus = graph.ai.modelStatus()
    }
    // Optional: the meal-photo model (LFM3-VL-2B, 2 GB); without it a meal is estimated from words.
    fun getVision() = scope.launch {
        visionFailed = false; visionProgress = 0f
        runCatching { ModelInstaller.installAll(ModelInstaller.vision(graph.ai.vision)) { visionProgress = it } }
            .onFailure { visionFailed = true; android.util.Log.w("NodelModels", "meal-photo model download failed", it) }
        visionProgress = -1f
        visionOk = graph.ai.vision.isInstalled()
    }
    fun getSearch() = scope.launch {
        embedProgress = 0f
        embedder = try { ModelInstaller.install(ModelInstaller.embedder(graph.embedder)) { embedProgress = it } } catch (e: Exception) { embedProgress = -1f; "failed: ${e.message}" }
        app.nodel.pipeline.EmbedWorker.kick(ctx)
    }

    Title("The AI, on this phone", "Nodel's models run here, so they download once. Wi-Fi is best.")
    Column(Modifier.fillMaxWidth().flatCard(t).padding(horizontal = 16.dp, vertical = 4.dp)) {
        SetupRow(Icons.Outlined.PhoneAndroid, "Understands your notes, photos and voice", when {
            modelsReady -> "Ready"; modelsProgress in 0f..0.999f -> "Downloading… ${(modelsProgress * 100).toInt()}%"; llmStatus == "checking…" -> "Checking…"
            llmStatus == "download failed" -> "Didn't download. Try again."
            else -> "A %.1f GB download, once (%s)".format(modelsLeftGb, listOf("one model", "two models", "three models")[(modelsLeft - 1).coerceIn(0, 2)])
        }, modelsReady, modelsProgress, if (modelsReady || modelsProgress in 0f..0.999f) null else ("Get it" to { getModels() }))
        Line()
        SetupRow(Icons.Outlined.Search, "Finds notes by meaning", when {
            searchReady -> "Ready"; embedProgress in 0f..0.999f -> "Downloading… ${(embedProgress * 100).toInt()}%"; embedder.startsWith("failed") -> "Didn't download. Try again."
            else -> "A 380 MB download, once"
        }, searchReady, embedProgress, if (searchReady || embedProgress in 0f..0.999f) null else ("Download" to { getSearch() }))
        Line()
        SetupRow(Icons.Outlined.PhotoCamera, "Reads your meal photos", when {
            visionOk -> "Ready"; visionProgress in 0f..0.999f -> "Downloading… ${(visionProgress * 100).toInt()}%"
            visionFailed -> "Didn't download. Try again."; else -> "Optional: a 2 GB download. Without it, say what you ate."
        }, visionOk, visionProgress, if (visionOk || visionProgress in 0f..0.999f) null else ("Download" to { getVision() }))
        Line()
        SetupRow(Icons.Outlined.Lock, "Nothing you write leaves this phone",
            "The internet is used for these downloads, and for maps if you turn them on. Each request is listed in You.", true, -1f, null, doneLabel = null)
    }
    // Optional: a ready-made memory to try Nodel with, before writing anything.
    Row(Modifier.fillMaxWidth().flatCard(t)
        .clickable(role = Role.Button, enabled = demo == null) { scope.launch { val n = DemoMemoryLoader.load(ctx, graph); demo = "Added $n demo notes. Nodel is organising them now." } }
        .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(Icons.Outlined.AutoAwesome, t.violet, 40.dp); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (demo == null) "Try it with Maya's notes" else "Maya's notes added", style = MaterialTheme.typography.titleSmall)
            Text(demo ?: "40 made-up notes from a demo persona, clearly marked. Optional.", style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
    }
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(LocalTokens.current.line))

@Composable
private fun InfoRow(icon: ImageVector, tint: Color, title: String, sub: String) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(icon, tint, 40.dp); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
    }
}

/**
 * One thing to set up: what it is, where it stands, and its button while there's something to do.
 *
 * @param doneLabel The status that means done ("Ready", "On", "Allowed"), shown in green; null for a row that is only a note.
 */
@Composable
private fun SetupRow(icon: ImageVector, title: String, status: String, done: Boolean, progress: Float, action: Pair<String, () -> Unit>?,
                     doneLabel: String? = "Ready") {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconDisc(icon, if (done) t.ok else t.link, 40.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(status, style = MaterialTheme.typography.bodySmall, color = if (status == doneLabel) t.ok else t.muted)
            }
            action?.let { (label, act) -> Spacer(Modifier.width(8.dp)); InkPill(label, onClick = act) }
        }
        if (progress in 0f..0.999f) LinearProgressIndicator(progress = { progress }, color = t.link, trackColor = t.fill2,
            modifier = Modifier.fillMaxWidth().padding(start = 52.dp).clip(RoundedCornerShape(50)))
    }
}
