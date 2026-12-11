package app.nodel.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assistant
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import app.nodel.AppGraph
import app.nodel.chat.ConversationStore
import app.nodel.core.ui.Fur
import app.nodel.core.ui.IconDisc
import app.nodel.core.ui.InkPill
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.SoftField
import app.nodel.core.ui.flatCard
import app.nodel.core.ui.pageWash
import app.nodel.core.ui.softCard
import app.nodel.demo.DemoMemoryLoader
import app.nodel.home.Mascot
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ====================================================================== Onboarding

object Onboarding {
    private fun prefs(c: Context) = c.getSharedPreferences("nodel", Context.MODE_PRIVATE)
    fun done(c: Context) = prefs(c).getBoolean("onboarded", false)
    fun markDone(c: Context) = prefs(c).edit().putBoolean("onboarded", true).apply()
}

@Composable
fun OnboardingScreen(graph: AppGraph, onDone: () -> Unit) {
    val ctx = LocalContext.current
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

    val t = LocalTokens.current
    // Understanding needs all three: LFM3 writes, d1 decides (fact learning scored 0.22 with LFM3 alone, 0.79 with d1),
    // and LFM3-Omni reads photos and documents and hears voice.
    val modelsReady = llmStatus == "READY" && d1Ok && omniOk
    val searchReady = embedder == "ready" || embedder.startsWith("verified") || embedder.startsWith("downloaded")
    // The phone's language model (LFM3-1.7B) and decision model (d1-2B), 1.8 GB each, and LFM3-Omni (1.5 GB), downloaded
    // once and together; a download resumes if it is interrupted.
    val modelSpecs = listOf(app.nodel.core.ai.ModelInstaller.llm(graph.ai.local), app.nodel.core.ai.ModelInstaller.d1(graph.ai.decider),
        app.nodel.core.ai.ModelInstaller.d1Image(graph.ai.decider)) + app.nodel.core.ai.ModelInstaller.omni(graph.ai.omni)
    val modelsLeftGb = modelSpecs.filterNot(app.nodel.core.ai.ModelInstaller::installed).sumOf { it.bytes } / 1e9
    // How many of the three models are still to download (d1 and LFM3-Omni are two files each, one model each).
    val modelsLeft = listOf(modelSpecs.take(1), modelSpecs.drop(1).take(2), modelSpecs.drop(3))
        .count { files -> files.any { !app.nodel.core.ai.ModelInstaller.installed(it) } }
    fun getModels() = scope.launch {
        modelsProgress = 0f
        runCatching { app.nodel.core.ai.ModelInstaller.installAll(modelSpecs) { modelsProgress = it } }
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
        runCatching { app.nodel.core.ai.ModelInstaller.installAll(app.nodel.core.ai.ModelInstaller.vision(graph.ai.vision)) { visionProgress = it } }
            .onFailure { visionFailed = true; android.util.Log.w("NodelModels", "meal-photo model download failed", it) }
        visionProgress = -1f
        visionOk = graph.ai.vision.isInstalled()
    }
    fun getSearch() = scope.launch {
        embedProgress = 0f
        embedder = try { app.nodel.core.ai.ModelInstaller.install(app.nodel.core.ai.ModelInstaller.embedder(graph.embedder)) { embedProgress = it } } catch (e: Exception) { embedProgress = -1f; "failed: ${e.message}" }
        app.nodel.pipeline.EmbedWorker.kick(ctx)
    }
    Column(Modifier.fillMaxSize().pageWash(t, Fur.welcome, 0.26f).systemBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Spacer(Modifier.height(24.dp))
            Mascot(112.dp)
            Text("Remembers for you.\nTells no one.", style = MaterialTheme.typography.displaySmall)
            Text("Tell it anything, by voice, text or photo. It keeps it, organises it and finds it again when you ask, all on this phone.",
                style = MaterialTheme.typography.bodyLarge, color = t.muted)
            Spacer(Modifier.height(4.dp))
            Column(Modifier.fillMaxWidth().flatCard(t).padding(horizontal = 16.dp, vertical = 4.dp)) {
                SetupRow(Icons.Outlined.PhoneAndroid, "Understands your notes, photos and voice on this phone", when {
                    modelsReady -> "Ready"; modelsProgress in 0f..0.999f -> "Downloading… ${(modelsProgress * 100).toInt()}%"; llmStatus == "checking…" -> "Checking…"
                    llmStatus == "download failed" -> "Didn't download. Try again."; else -> "A %.1f GB download, once (%s)".format(modelsLeftGb, listOf("one model", "two models", "three models")[(modelsLeft - 1).coerceIn(0, 2)])
                }, modelsReady, modelsProgress, if (modelsReady || modelsProgress in 0f..0.999f) null else ("Get it" to { getModels() }))
                Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(t.line))
                SetupRow(Icons.Outlined.Search, "Finds notes by meaning", when {
                    searchReady -> "Ready"; embedProgress in 0f..0.999f -> "Downloading… ${(embedProgress * 100).toInt()}%"; embedder.startsWith("failed") -> "Didn't download. Try again."
                    else -> "A 380 MB download, once"
                }, searchReady, embedProgress, if (searchReady || embedProgress in 0f..0.999f) null else ("Download" to { getSearch() }))
                Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(t.line))
                SetupRow(Icons.Outlined.PhotoCamera, "Reads your meal photos", when {
                    visionOk -> "Ready"; visionProgress in 0f..0.999f -> "Downloading… ${(visionProgress * 100).toInt()}%"
                    visionFailed -> "Didn't download. Try again."; else -> "Optional: a 2 GB download. Without it, say what you ate."
                }, visionOk, visionProgress, if (visionOk || visionProgress in 0f..0.999f) null else ("Download" to { getVision() }))
                Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(t.line))
                SetupRow(Icons.Outlined.Lock, "Nothing leaves this phone", "Nodel's models run here. Only the model downloads come from the internet.", true, -1f, null)
            }
            // Optional: a ready-made memory to try Nodel with, before writing anything.
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(t.violet.copy(alpha = 0.08f))
                .clickable(role = Role.Button, enabled = demo == null) { scope.launch { val n = DemoMemoryLoader.load(ctx, graph); demo = "Added $n demo notes. Nodel is organising them now." } }
                .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconDisc(Icons.Outlined.AutoAwesome, t.violet, 40.dp); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (demo == null) "Try it with Maya's notes" else "Maya's notes added", style = MaterialTheme.typography.titleSmall)
                    Text(demo ?: "40 made-up notes from a demo persona, clearly marked. Optional.", style = MaterialTheme.typography.bodySmall, color = t.muted)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Text("Start", style = MaterialTheme.typography.labelLarge, color = t.inkLabel, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(t.ink)
                .clickable(role = Role.Button) { Onboarding.markDone(ctx); onDone() }.padding(vertical = 16.dp))
    }
}

@Composable
private fun SetupRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, status: String, done: Boolean, progress: Float, action: Pair<String, () -> Unit>?) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconDisc(icon, if (done) t.ok else t.link, 40.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(status, style = MaterialTheme.typography.bodySmall, color = if (status == "Ready") t.ok else t.muted)
            }
            action?.let { (label, act) -> InkPill(label, onClick = act) }
        }
        if (progress in 0f..0.999f) LinearProgressIndicator(progress = { progress }, color = t.link, trackColor = t.fill2,
            modifier = Modifier.fillMaxWidth().padding(start = 52.dp).clip(RoundedCornerShape(50)))
    }
}

// ====================================================================== Settings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(graph: AppGraph, onBack: () -> Unit, onDeleted: () -> Unit, onLedger: () -> Unit = {}, onActions: () -> Unit = {}, onHealth: () -> Unit = {},
                   onDemo: () -> Unit = {}, onLab: () -> Unit = {}, onGraph: () -> Unit = {}, onGoals: () -> Unit = {}, onMap: () -> Unit = {}) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var llmStatus by remember { mutableStateOf("checking…") }
    val drainer by graph.drainer.status.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { llmStatus = graph.ai.modelStatus() + ", " + graph.ai.onDeviceModelName() }
    var showExport by remember { mutableStateOf(false) }
    var showName by remember { mutableStateOf(false) }
    var yourName by remember { mutableStateOf(app.nodel.memory.MemoryPrefs.yourName(ctx)) }
    var llmProgress by remember { mutableFloatStateOf(-1f) }
    var d1Ok by remember { mutableStateOf(graph.ai.decider.isInstalled()) }
    var d1Progress by remember { mutableFloatStateOf(-1f) }
    var embedProgress by remember { mutableFloatStateOf(-1f) }
    var embedFailed by remember { mutableStateOf(false) }
    var omniOk by remember { mutableStateOf(graph.ai.omni.isInstalled()) }
    var omniProgress by remember { mutableFloatStateOf(-1f) }
    var visionOk by remember { mutableStateOf(graph.ai.vision.isInstalled()) }
    var visionProgress by remember { mutableFloatStateOf(-1f) }
    var glinerOk by remember { mutableStateOf(graph.ai.gliner.isInstalled()) }
    var glinerProgress by remember { mutableFloatStateOf(-1f) }

    Column(Modifier.fillMaxSize().pageWash(t, Fur.you).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("You", style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
        Row(Modifier.fillMaxWidth().softCard(t).padding(start = 10.dp, end = 18.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Mascot(72.dp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Nodel lives on this phone", style = MaterialTheme.typography.titleMedium)
                Text("Your notes and health log stay in this app's private storage. Backups are off. Nodel's models run on this phone, so nothing you write leaves it.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
        YouGroup {
            YouRow(Icons.Outlined.TaskAlt, t.amber, "Goals", "Steps, notes, to-dos, keeping in touch, promises, saving: counted from what Nodel keeps",
                onGoals, last = true)
        }
        Text("Your memory", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            YouRow(Icons.Outlined.Badge, t.mint, yourName ?: "Your name",
                if (yourName == null) "So letters and documents addressed to you are yours, not someone else's" else "Documents addressed to you are yours",
                { showName = true })
            YouRow(Icons.Outlined.Hub, t.violet, "Memory graph", "Everything Nodel learned, as a graph you can query", onGraph)
            YouRow(Icons.Outlined.IosShare, t.link, "Export my memory",
                "One Relate file you own: open it on a laptop with the relate tool, or let an assistant read it", { showExport = true }, last = true)
        }
        if (showExport) ExportSheet(graph, onDone = { showExport = false })
        if (showName) NameSheet(graph, onDone = { showName = false; yourName = app.nodel.memory.MemoryPrefs.yourName(ctx) })
        // Nodel beyond the app: each row hands the choice to Android or the launcher; the user confirms there.
        Text("Nodel everywhere", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        var morning by remember { mutableStateOf(app.nodel.genui.MorningBrief.enabled(ctx)) }
        var checkins by remember { mutableStateOf(app.nodel.agent.loop.Loop.enabled(ctx)) }
        var outcomes by remember { mutableStateOf(app.nodel.agent.loop.Loop.outcomesOn(ctx)) }
        var showLoop by remember { mutableStateOf(false) }
        var showGoal by remember { mutableStateOf(false) }
        var showTidy by remember { mutableStateOf(false) }
        var showPlaces by remember { mutableStateOf(false) }
        val loopScope = androidx.compose.runtime.rememberCoroutineScope()
        val checkinAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) { checkins = true; loopScope.launch { app.nodel.agent.loop.Loop.setEnabled(ctx, true) } }
        }
        val notifAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) { app.nodel.genui.MorningBrief.set(ctx, true); morning = true }
        }
        val homeAlias = android.content.ComponentName(ctx, "app.nodel.launcher.NodelHomeChoice")
        var showModels by remember { mutableStateOf(false) }
        var tileNote by remember { mutableStateOf<String?>(null) }
        var tilePending by remember { mutableStateOf(false) }
        var homeOn by remember { mutableStateOf(ctx.packageManager.getComponentEnabledSetting(homeAlias) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED) }
        YouGroup {
            // Nodel Home: offered to Android as a home app only while this is on; Android's own screen is where the user picks it.
            YouSwitch(Icons.Outlined.Home, t.link, "Nodel as your home screen",
                "The box, Nodel suggests and your apps on your home screen. Turn off to go back.", homeOn) { on ->
                ctx.packageManager.setComponentEnabledSetting(homeAlias,
                    if (on) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP)
                homeOn = on
                if (on) runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) }
            }
            YouRow(Icons.Outlined.Visibility, t.violet, "Preview Nodel Home", "See it without changing your home screen", onClick = {
                ctx.startActivity(android.content.Intent(ctx, app.nodel.launcher.HomeActivity::class.java))
            })
            // More sources for memory, each off until the user switches it on (and grants its permission).
            var calendarOn by remember { mutableStateOf(app.nodel.memory.MemoryPrefs.calendar(ctx)) }
            var contactsOn by remember { mutableStateOf(app.nodel.memory.MemoryPrefs.contacts(ctx)) }
            val calendarAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
                if (ok) { app.nodel.memory.MemoryPrefs.setCalendar(ctx, true); calendarOn = true; graph.syncSources() }
            }
            val contactsAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
                if (ok) { app.nodel.memory.MemoryPrefs.setContacts(ctx, true); contactsOn = true; graph.syncSources() }
            }
            YouSwitch(Icons.Outlined.CalendarMonth, t.link, "Learn from my calendar",
                "Events from the last month and the next two become part of memory, on this phone. Off: memory forgets them.",
                calendarOn) { on ->
                if (on && ctx.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    calendarAsk.launch(android.Manifest.permission.READ_CALENDAR)
                else { app.nodel.memory.MemoryPrefs.setCalendar(ctx, on); calendarOn = on; graph.syncSources() }
            }
            YouSwitch(Icons.Outlined.Contacts, t.link, "Learn from starred contacts",
                "Each starred contact's name, work and birthday becomes part of memory. Phone numbers and emails are not copied. Off: memory forgets them.",
                contactsOn) { on ->
                if (on && ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    contactsAsk.launch(android.Manifest.permission.READ_CONTACTS)
                else { app.nodel.memory.MemoryPrefs.setContacts(ctx, on); contactsOn = on; graph.syncSources() }
            }
            YouSwitch(Icons.Outlined.WbSunny, t.amber, "Morning brief", "At 8:00, a notification with what Nodel suggests today. Made on this phone.", morning) { on ->
                if (on && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    notifAsk.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else { app.nodel.genui.MorningBrief.set(ctx, on); morning = on }
            }
            // Check-ins: the always-on loop (agent/loop). Opt-in; asks for notifications first.
            YouSwitch(Icons.Outlined.NotificationsActive, t.violet, "Check-ins",
                "Nodel looks for what's coming, like an appointment tomorrow or a repeat to order, and nudges you: 1 a day to start, " +
                    "never 22:00–08:00. Rules on this phone; nothing sent.", checkins) { on ->
                if (on && !app.nodel.agent.loop.LoopNotifier.canNotify(ctx) && android.os.Build.VERSION.SDK_INT >= 33)
                    checkinAsk.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else { checkins = on; loopScope.launch { app.nodel.agent.loop.Loop.setEnabled(ctx, on) } }
            }
            // Follow-up questions: part of check-ins, on unless turned off (agent/loop/FollowUpRules).
            if (checkins) YouSwitch(Icons.Outlined.TaskAlt, t.violet, "Ask whether I did what I said I'd do",
                "The day after a promise or deadline in your notes, Nodel asks once: \"Did you send the Leeds deck to Tom?\" " +
                    "Done, Not yet or Drop it. Within the same daily limit.", outcomes) { on ->
                outcomes = on; app.nodel.agent.loop.Loop.setOutcomes(ctx, on)
                loopScope.launch { app.nodel.agent.loop.Loop.offer(ctx, "settings", "outcomes:$on:${System.currentTimeMillis()}", app.nodel.agent.loop.Loop.PLAN) }
            }
            if (checkins && outcomes) YouRow(Icons.Outlined.TaskAlt, t.violet, "Nodel's goal",
                "No promise you write down slips by: how it's doing, and what it changed to get there", { showGoal = true })
            if (showGoal) app.nodel.agent.loop.LoopGoalDialog(graph.db.outcomes(), onDismiss = { showGoal = false })
            YouRow(Icons.Outlined.History, t.link, "Places", "Reminders when you arrive somewhere: a prescription to collect, an appointment, a to-do there", { showPlaces = true })
            YouRow(Icons.Outlined.Map, t.ok, "Map", "Your places on OpenStreetMap's streets, drawn on this phone", onMap)
            if (showPlaces) app.nodel.places.PlacesDialog(graph, onDismiss = { showPlaces = false })
            YouRow(Icons.Outlined.History, t.link, "What the memory tidy did", "Once a day, as you leave Nodel: a weekly copy of memory, leftovers cleared, facts to check", { showTidy = true })
            if (showTidy) TidyLogDialog(app.nodel.memory.MemoryTidy(graph, ctx).log().map { app.nodel.memory.TidyRules.line(it) }, onDismiss = { showTidy = false })
            if (checkins) YouRow(Icons.Outlined.History, t.link, "What check-ins did", "What's coming up, and each time Nodel woke", { showLoop = true })
            if (showLoop) app.nodel.agent.loop.LoopLogDialog(onDismiss = { showLoop = false })
            val widgets = ctx.getSystemService(android.appwidget.AppWidgetManager::class.java)
            if (widgets?.isRequestPinAppWidgetSupported == true) YouRow(Icons.Outlined.Widgets, t.link, "Add Nodel to your home screen",
                "A box on the launcher: type, speak or snap without opening the app", onClick = {
                widgets.requestPinAppWidget(android.content.ComponentName(ctx, app.nodel.capture.TellWidget::class.java), null, null)
            })
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                YouRow(Icons.Outlined.Mic, t.violet, "Add Nodel to the swipe-down panel", "A button next to Wi-Fi and the torch: tap it in any app and speak to Nodel", onClick = {
                    // Android asks "Add tile?". Some phones (realme / ColorOS) never show it and never answer: then, after a
                    // moment, say how to add it by hand instead of doing nothing.
                    tileNote = null; tilePending = true
                    val sbm = ctx.getSystemService(android.app.StatusBarManager::class.java)
                    runCatching {
                        sbm!!.requestAddTileService(android.content.ComponentName(ctx, app.nodel.capture.AskTileService::class.java), "Ask Nodel",
                            android.graphics.drawable.Icon.createWithResource(ctx, app.nodel.R.drawable.ic_k_mic), ctx.mainExecutor) { result ->
                            android.util.Log.i("NodelTile", "add tile result $result")
                            tilePending = false
                            tileNote = when (result) {
                                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Added. Swipe down from the top of the screen to find Ask Nodel."
                                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "It's already in your swipe-down panel."
                                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> null
                                else -> TILE_BY_HAND
                            }
                        }
                    }.onFailure { tilePending = false; tileNote = TILE_BY_HAND }
                    scope.launch { kotlinx.coroutines.delay(2500); if (tilePending) { tilePending = false; tileNote = TILE_BY_HAND } }
                })
                tileNote?.let { n ->
                    Text(n, style = MaterialTheme.typography.bodySmall, color = t.text,
                        modifier = Modifier.padding(start = 52.dp, bottom = 12.dp).clip(RoundedCornerShape(14.dp)).background(t.violet.copy(alpha = 0.08f)).padding(12.dp))
                }
            }
            YouRow(Icons.Outlined.Assistant, t.mint, "Make Nodel your assistant", "In Settings › Default apps › Digital assistant app. Then the assist gesture opens Nodel.", {
                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                    .onFailure { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }
            }, last = true)
        }
        Text("Privacy", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            YouRow(Icons.Outlined.Lock, t.link, "What left this phone", "Every request sent off this phone, word for word", onLedger, last = true)
        }
        // The models and tools behind Nodel: one row, opened on demand (status, the d1 model, the demo
        // memory and the model lab), so the page stays about the user.
        Text("How Nodel works", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            val llmOk = llmStatus.startsWith("READY")
            // The model's status ("READY, LFM3-1.7B (NPU)") in plain words; the raw value stays in the model lab.
            val llmShown = when {
                llmProgress in 0f..0.999f -> "downloading ${(llmProgress * 100).toInt()}%"
                llmOk -> "Ready"
                llmStatus.startsWith("checking") -> "Checking…"
                else -> "Not downloaded yet"
            }
            YouRow(Icons.Outlined.Memory, t.violet, "The AI on this phone",
                if (showModels) "What each model does, and whether it's ready" else if (llmOk) "LFM3 is ready. Tap for every model and tool." else "LFM3: ${llmShown.lowercase()}",
                { showModels = !showModels }, last = !showModels)
            if (showModels) {
                YouStatus("LFM3-1.7B", "Understands your notes, questions and requests, on the NPU", llmShown, llmOk)
                if (!llmOk && llmProgress !in 0f..0.999f) YouRow(Icons.Outlined.Download, t.link, "Download LFM3-1.7B",
                    "1.8 GB, once (Wi-Fi recommended). Nodel understands your notes with it.", {
                        scope.launch {
                            llmProgress = 0f
                            runCatching { app.nodel.core.ai.ModelInstaller.install(app.nodel.core.ai.ModelInstaller.llm(graph.ai.local)) { llmProgress = it } }
                                .onFailure { android.util.Log.w("NodelModels", "model download failed", it) }
                            llmProgress = -1f
                            llmStatus = graph.ai.modelStatus() + ", " + graph.ai.onDeviceModelName()
                        }
                    })
                val embedOk = graph.embedder.isAvailable()
                YouStatus("LFM2.5-Embedding", "Finds notes and memories by meaning", when {
                    embedProgress in 0f..0.999f -> "downloading ${(embedProgress * 100).toInt()}%"
                    embedOk -> "ready"
                    embedFailed -> "download failed"
                    else -> "not downloaded"
                }, embedOk)
                YouStatus("LFM3-Omni-2B", "Looks at photos, reads documents and writes down what you say",
                    if (omniProgress in 0f..0.999f) "downloading ${(omniProgress * 100).toInt()}%" else if (omniOk) "ready" else "not downloaded", omniOk)
                if (!omniOk && omniProgress !in 0f..0.999f) YouRow(Icons.Outlined.Download, t.link, "Download LFM3-Omni-2B",
                    "1.5 GB, once. Without it, Nodel can't read photos and documents or hear voice notes. It starts when needed and stops a minute and a half later.", {
                        scope.launch {
                            omniProgress = 0f
                            runCatching { app.nodel.core.ai.ModelInstaller.installAll(app.nodel.core.ai.ModelInstaller.omni(graph.ai.omni)) { omniProgress = it } }
                                .onFailure { android.util.Log.w("NodelModels", "Omni download failed", it) }
                            omniProgress = -1f
                            omniOk = graph.ai.omni.isInstalled()
                            app.nodel.pipeline.OcrWorker.kick(ctx)
                        }
                    })
                YouStatus("LFM3-VL-2B", "Looks at meal photos (optional; without it, say what you ate)",
                    if (visionProgress in 0f..0.999f) "downloading ${(visionProgress * 100).toInt()}%" else if (visionOk) "ready" else "not downloaded", visionOk)
                if (!visionOk && visionProgress !in 0f..0.999f) YouRow(Icons.Outlined.Download, t.link, "Download LFM3-VL-2B",
                    "2 GB, once. It starts when you add a meal photo and stops a minute and a half later.", {
                        scope.launch {
                            visionProgress = 0f
                            runCatching { app.nodel.core.ai.ModelInstaller.installAll(app.nodel.core.ai.ModelInstaller.vision(graph.ai.vision)) { visionProgress = it } }
                                .onFailure { android.util.Log.w("NodelModels", "meal-photo model download failed", it) }
                            visionProgress = -1f
                            visionOk = graph.ai.vision.isInstalled()
                        }
                    })
                YouStatus("GLiNER2.5 base", "Finds the people, places and things in your notes for memory (optional; without it, LFM3 does)",
                    if (glinerProgress in 0f..0.999f) "downloading ${(glinerProgress * 100).toInt()}%" else if (glinerOk) "ready" else "not downloaded", glinerOk)
                if (!glinerOk && glinerProgress !in 0f..0.999f) YouRow(Icons.Outlined.Download, t.link, "Download GLiNER2.5 base",
                    "780 MB, once. Memory learns your notes in under half the time, with cleaner names. It runs on the phone's processor.", {
                        scope.launch {
                            glinerProgress = 0f
                            runCatching { app.nodel.core.ai.ModelInstaller.installAll(app.nodel.core.ai.ModelInstaller.gliner(graph.ai.gliner)) { glinerProgress = it } }
                                .onFailure { android.util.Log.w("NodelModels", "GLiNER download failed", it) }
                            glinerProgress = -1f
                            glinerOk = graph.ai.gliner.isInstalled()
                        }
                    })
                YouStatus("d1 decision model", "Chooses phone actions and where each message goes, and checks what memory learns",
                    if (d1Progress in 0f..0.999f) "downloading ${(d1Progress * 100).toInt()}%" else if (d1Ok) "ready" else "not downloaded", d1Ok)
                YouStatus("Organising notes", "Runs in the background on this phone", drainer.lastError ?: "no problems", drainer.lastError == null)
                if ((!d1Ok || !graph.ai.decider.seesPictures()) && d1Progress !in 0f..0.999f) YouRow(Icons.Outlined.Download, t.link, "Download d1",
                    if (d1Ok) "Its image part, 200 MB, once: d1 then tells a meal photo from a document or anything else."
                    else "2 GB with its image part, once. Without it, the language model makes these choices, more slowly and less well.", {
                        scope.launch {
                            d1Progress = 0f
                            runCatching { app.nodel.core.ai.ModelInstaller.installAll(listOf(app.nodel.core.ai.ModelInstaller.d1(graph.ai.decider),
                                app.nodel.core.ai.ModelInstaller.d1Image(graph.ai.decider))) { d1Progress = it } }
                                .onFailure { android.util.Log.w("NodelModels", "d1 download failed", it) }
                            d1Progress = -1f
                            d1Ok = graph.ai.decider.isInstalled()
                        }
                    })
                // Memory and search by meaning both need this model, and onboarding is the only other place it is offered.
                if (!embedOk && embedProgress !in 0f..0.999f) YouRow(Icons.Outlined.Download, t.link, "Download LFM2.5-Embedding",
                    "380 MB, once. Your memory and finding notes by meaning need it.", {
                        scope.launch {
                            embedFailed = false; embedProgress = 0f
                            runCatching { app.nodel.core.ai.ModelInstaller.install(app.nodel.core.ai.ModelInstaller.embedder(graph.embedder)) { embedProgress = it } }
                                .onSuccess { app.nodel.pipeline.EmbedWorker.kick(ctx) }
                                .onFailure { embedFailed = true; android.util.Log.w("NodelModels", "embedder download failed", it) }
                            embedProgress = -1f
                        }
                    })
                YouRow(Icons.Outlined.TaskAlt, t.amber, "Load Maya's demo memory", "40 synthetic notes from the demo persona, organised on this phone", onDemo,
                    last = !app.nodel.DebugHooks.HAS_LAB)
                // Only debug builds carry the benchmarks.
                if (app.nodel.DebugHooks.HAS_LAB) YouRow(Icons.Outlined.Science, t.muted, "Model lab", "Benchmarks and model checks", onLab, last = true)
            }
        }
        Row(Modifier.fillMaxWidth().flatCard(t).clickable(role = Role.Button) { confirm = true }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            IconDisc(Icons.Outlined.DeleteOutline, t.danger, 40.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Delete everything", style = MaterialTheme.typography.titleMedium, color = t.danger)
                Text("Notes, memories and the ledger. Models are kept.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
    }
    if (confirm) {
        var typed by remember { mutableStateOf("") }
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { confirm = false }, containerColor = t.canvas) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IconDisc(Icons.Outlined.DeleteOutline, t.danger, 48.dp)
                Text("Delete everything?", style = MaterialTheme.typography.headlineSmall)
                Text("Every note, recording, photo, memory and to-do, and the record of what left this phone, is deleted from this phone for good. " +
                    "It can't be undone. Downloaded models are kept.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                SoftField(typed, { typed = it }, "Type DELETE to confirm", Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    Text("Cancel", style = MaterialTheme.typography.labelLarge, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { confirm = false }
                        .padding(horizontal = 14.dp, vertical = 11.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete everything", style = MaterialTheme.typography.labelLarge, color = if (typed == "DELETE") Color.White else t.muted,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (typed == "DELETE") t.danger else t.fill2)
                            .clickable(role = Role.Button, enabled = typed == "DELETE") { confirm = false; scope.launch { deleteEverything(ctx, graph); onDeleted() } }
                            .padding(horizontal = 18.dp, vertical = 11.dp))
                }
            }
        }
    }
}

/**
 * Exports the memory as one Relate file and opens the share sheet (memory/MemoryExport.kt). Nothing is uploaded: the
 * user picks where the file goes.
 *
 * @param onDone Called when the sheet closes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportSheet(graph: AppGraph, onDone: () -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    // Which agents' parts go in the file: each is its own block of the graph; personal details stay out unless chosen.
    var parts by remember { mutableStateOf(app.nodel.memory.MemoryExport.DEFAULT_PARTS) }
    fun export(withText: Boolean) = scope.launch {
        busy = true
        runCatching { app.nodel.memory.MemoryExport.export(ctx, graph.memory, withText, graph.ai.onDeviceModelName(), parts) }
            .onSuccess { r ->
                done = "${r.file.name} · ${r.bytes / 1024} KB · " + r.counts.entries.joinToString(", ") { "${it.value} ${it.key}" }
                ctx.startActivity(app.nodel.memory.MemoryExport.shareIntent(ctx, r.file))
            }
            .onFailure { done = "Couldn't export just now: ${it.message?.take(120)}"; android.util.Log.w("NodelMemory", "export failed", it) }
        busy = false
    }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDone, containerColor = t.canvas) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IconDisc(Icons.Outlined.IosShare, t.link, 48.dp)
            Text("Export my memory", style = MaterialTheme.typography.headlineSmall)
            Text("Your memory is one Relate graph file. Nodel copies it and opens the share sheet: you choose where it goes " +
                "(Files, Drive, Quick Share, email). Nodel uploads nothing. On a laptop, the relate tool opens it, and " +
                "its read-only MCP server lets an assistant read it without changing it.",
                style = MaterialTheme.typography.bodyMedium, color = t.muted)
            Text("What goes in", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
            Text("People, places and the facts between them always do. Each agent's part is its own block: leave out what isn't to be shared.",
                style = MaterialTheme.typography.bodySmall, color = t.muted)
            Column {
                for (part in app.nodel.memory.MemoryExport.Part.entries) {
                    val icon = when (part) {
                        app.nodel.memory.MemoryExport.Part.HEALTH -> Icons.Outlined.Favorite
                        app.nodel.memory.MemoryExport.Part.MONEY -> Icons.Outlined.Payments
                        app.nodel.memory.MemoryExport.Part.PLANS -> Icons.Outlined.CalendarMonth
                        app.nodel.memory.MemoryExport.Part.ACTIONS -> Icons.Outlined.TaskAlt
                        app.nodel.memory.MemoryExport.Part.PERSONAL -> Icons.Outlined.Key
                    }
                    YouSwitch(icon, if (part == app.nodel.memory.MemoryExport.Part.PERSONAL) t.amber else t.link, part.title,
                        part.about + if (part == app.nodel.memory.MemoryExport.Part.PERSONAL) ". Anyone who gets the file can read them." else "",
                        part in parts) { on -> parts = if (on) parts + part else parts - part }
                }
            }
            if (busy) Text("Copying your memory…", style = MaterialTheme.typography.bodyMedium, color = t.link)
            done?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted) }
            YouRow(Icons.Outlined.Lock, t.ok, "Memories only (recommended)",
                "The parts above, and each fact's short quote. Not your notes' full text.", { if (!busy) export(false) })
            YouRow(Icons.Outlined.Description, t.amber, "Everything, with your notes' text",
                "Also every note in full. Anyone who gets the file can read them.", { if (!busy) export(true) }, last = true)
        }
    }
}

/**
 * The user's name: saved, then every person memory learned under it ("Ms Maya Hart" from a letter) is folded into the
 * user ([app.nodel.memory.YourName]), and later documents addressed to them are theirs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NameSheet(graph: AppGraph, onDone: () -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(app.nodel.memory.MemoryPrefs.yourName(ctx).orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    fun save() {
        if (busy || draft.isBlank()) return
        busy = true
        app.nodel.memory.MemoryPrefs.setYourName(ctx, draft)
        scope.launch {
            val folded = runCatching { graph.memory.use { app.nodel.memory.YourName.fold(it, draft) } }
                .onFailure { android.util.Log.w("NodelMemory", "couldn't fold your name", it) }.getOrNull()
            done = when {
                folded == null -> "Saved. Memory is busy; it will be applied after the next note it learns."
                folded.isEmpty() -> "Saved. Memory knows no one else by that name."
                else -> "Saved. ${folded.joinToString(" and ")} ${if (folded.size == 1) "is" else "are"} now you."
            }
            busy = false
        }
    }
    // Opened in full, so the field and what it did are above the navigation bar.
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDone, containerColor = t.canvas,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IconDisc(Icons.Outlined.Badge, t.mint, 48.dp)
            Text("Your name", style = MaterialTheme.typography.headlineSmall)
            Text("Your letters and documents say your name. With it, \u201cMs Maya Hart\u201d on a policy is you, not someone else.",
                style = MaterialTheme.typography.bodyMedium, color = t.muted)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(t.card).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    if (draft.isEmpty()) Text("First and last name", style = MaterialTheme.typography.bodyLarge, color = t.faint)
                    androidx.compose.foundation.text.BasicTextField(draft, { draft = it; done = null }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text), cursorBrush = androidx.compose.ui.graphics.SolidColor(t.link),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words,
                            imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { save() }),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Your name" })
                }
                Box(Modifier.size(40.dp).clip(CircleShape).background(if (draft.isBlank() || busy) t.fill else t.ink)
                    .clickable(role = Role.Button, onClickLabel = "Save", onClick = ::save), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Check, "Save", tint = if (draft.isBlank() || busy) t.muted else t.inkLabel)
                }
            }
            if (busy) Text("Looking through memory\u2026", style = MaterialTheme.typography.bodyMedium, color = t.link)
            done?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Text("Only the whole name counts, with or without a title such as Ms or Dr. Someone with exactly your name would count as you too.",
                style = MaterialTheme.typography.bodySmall, color = t.faint)
        }
    }
}

@Composable
private fun YouGroup(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().flatCard(LocalTokens.current).padding(horizontal = 16.dp, vertical = 4.dp)) { content() }
}

@Composable
private fun YouRow(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, title: String, sub: String, onClick: () -> Unit, last: Boolean = false) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(icon, tint, 40.dp); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = t.faint, modifier = Modifier.size(20.dp))
    }
    if (!last) Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(t.line))
}

@Composable
private fun YouSwitch(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, title: String, sub: String, on: Boolean,
                      onChange: (Boolean) -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onChange(!on) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(icon, tint, 40.dp); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Spacer(Modifier.width(8.dp))
        androidx.compose.material3.Switch(checked = on, onCheckedChange = onChange)
    }
    Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(t.line))
}

@Composable
private fun YouStatus(name: String, role: String, value: String, ok: Boolean, last: Boolean = false) {
    val t = LocalTokens.current
    // Name and role on the left, the status on its own line underneath, so a long status never squeezes the role.
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(name, style = MaterialTheme.typography.titleSmall)
        Text(role, style = MaterialTheme.typography.bodySmall, color = t.muted)
        Row(Modifier.clip(RoundedCornerShape(50)).background(if (ok) t.ok.copy(alpha = 0.10f) else t.fill).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (ok) t.ok else t.faint)); Spacer(Modifier.width(6.dp))
            Text(value.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall, color = if (ok) t.ok else t.muted, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
    if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
}

/** R20.1: wipes the database, media and scheduled work. Models stay (they contain no user data). */
suspend fun deleteEverything(ctx: Context, graph: AppGraph) = withContext(Dispatchers.IO) {
    WorkManager.getInstance(ctx).cancelAllWork()
    graph.db.clearAllTables()
    app.nodel.agent.loop.Loop.clear(ctx)
    runCatching { app.nodel.agent.loop.Loop.start(ctx) }
    runCatching { graph.forgetMemory() }.onFailure { android.util.Log.w("NodelMemory", "couldn't empty memory", it) }
    listOf("audio", "photos", "docs", "food", app.nodel.memory.MemoryTidy.BACKUPS).forEach { File(ctx.filesDir, it).deleteRecursively() }
    ctx.getSharedPreferences("tidy", Context.MODE_PRIVATE).edit().clear().apply()
    // The places are gone with the tables; Play Services stops watching them too.
    runCatching { app.nodel.places.PlaceFences.setOn(ctx, false) }
    withContext(Dispatchers.Main) { ConversationStore.clear(ctx) }
    ctx.cacheDir.deleteRecursively()
}
private const val TILE_BY_HAND = "Your phone didn't show the prompt, so add it by hand: swipe down twice from the top, tap the pencil (Edit), " +
    "find Ask Nodel with Nodel's mic, and drag it up into your tiles."

/** What the memory tidy did ([app.nodel.memory.MemoryTidy]): its last runs, newest first, one line each. */
@Composable
private fun TidyLogDialog(lines: List<String>, onDismiss: () -> Unit) {
    val t = LocalTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Memory tidy") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Once a day, as you leave Nodel, rules look after memory on this phone: a copy every week, names nothing " +
                    "uses any more removed, and facts your notes don't quite say asked about on Home. No model; nothing is sent.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
                if (lines.isEmpty()) Text("Not run yet.", style = MaterialTheme.typography.bodyMedium)
                lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        },
    )
}
