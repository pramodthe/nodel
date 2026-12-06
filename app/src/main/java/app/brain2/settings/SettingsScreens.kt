package app.brain2.settings

import android.content.Context
import android.speech.SpeechRecognizer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneAndroid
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import app.brain2.AppGraph
import app.brain2.chat.ConversationStore
import app.brain2.core.ai.ModelDownloader
import app.brain2.core.ui.Fur
import app.brain2.core.ui.IconDisc
import app.brain2.core.ui.InkPill
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.SoftField
import app.brain2.core.ui.flatCard
import app.brain2.core.ui.pageWash
import app.brain2.core.ui.softCard
import app.brain2.demo.DemoMemoryLoader
import app.brain2.home.Mascot
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ====================================================================== Onboarding (R11, R24)

object Onboarding {
    private fun prefs(c: Context) = c.getSharedPreferences("brain2", Context.MODE_PRIVATE)
    fun done(c: Context) = prefs(c).getBoolean("onboarded", false)
    fun markDone(c: Context) = prefs(c).edit().putBoolean("onboarded", true).apply()
}

@Composable
fun OnboardingScreen(graph: AppGraph, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var nano by remember { mutableStateOf("checking…") }
    var nanoProgress by remember { mutableFloatStateOf(-1f) }
    var embedder by remember { mutableStateOf(if (graph.embedder.isAvailable()) "ready" else "not downloaded") }
    var embedProgress by remember { mutableFloatStateOf(-1f) }
    var demo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { nano = graph.ai.modelStatus() }

    val t = LocalTokens.current
    val nanoReady = nano == "READY"
    val searchReady = embedder == "ready" || embedder.startsWith("verified") || embedder.startsWith("downloaded")
    // The phone's language model (Qwen3.5-4B, 2.6 GB), downloaded once; the download resumes if it is interrupted.
    fun getNano() = scope.launch {
        nanoProgress = 0f
        runCatching { app.brain2.core.ai.ModelInstaller.install(app.brain2.core.ai.ModelInstaller.llm(graph.ai.local)) { nanoProgress = it } }
            .onFailure { nano = "download failed"; android.util.Log.w("Brain2Models", "Qwen download failed", it) }
        nanoProgress = -1f
        runCatching { graph.ai.warmUp() }
        if (nano != "download failed") nano = graph.ai.modelStatus()
    }
    fun getSearch() = scope.launch {
        embedProgress = 0f
        embedder = try { ModelDownloader.download(ctx, onProgress = { embedProgress = it }) } catch (e: Exception) { embedProgress = -1f; "failed: ${e.message}" }
        app.brain2.pipeline.EmbedWorker.kick(ctx)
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
                SetupRow(Icons.Outlined.PhoneAndroid, "Understands your notes on this phone", when {
                    nanoReady -> "Ready"; nanoProgress in 0f..0.999f -> "Downloading… ${(nanoProgress * 100).toInt()}%"; nano == "checking…" -> "Checking…"
                    nano == "download failed" -> "Didn't download. Try again."; else -> "A 2.6 GB download, once"
                }, nanoReady, nanoProgress, if (nanoReady || nanoProgress in 0f..0.999f) null else ("Get it" to { getNano() }))
                Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(t.line))
                SetupRow(Icons.Outlined.Search, "Finds notes by meaning", when {
                    searchReady -> "Ready"; embedProgress in 0f..0.999f -> "Downloading… ${(embedProgress * 100).toInt()}%"; embedder.startsWith("failed") -> "Didn't download. Try again."
                    else -> "A 184 MB download, once"
                }, searchReady, embedProgress, if (searchReady || embedProgress in 0f..0.999f) null else ("Download" to { getSearch() }))
                Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(t.line))
                SetupRow(Icons.Outlined.Lock, "Nothing leaves this phone", "Unless you add your own cloud key in You. Then names are hidden first, and every request is listed.", true, -1f, null)
            }
            // Optional: a ready-made memory to try Brain2 with, before writing anything.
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

// ====================================================================== Settings (R11.5, R20, task 26)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(graph: AppGraph, onBack: () -> Unit, onDeleted: () -> Unit, onLedger: () -> Unit = {}, onActions: () -> Unit = {}, onHealth: () -> Unit = {},
                   onDemo: () -> Unit = {}, onLab: () -> Unit = {}, onGraph: () -> Unit = {}) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var nano by remember { mutableStateOf("checking…") }
    val drainer by graph.drainer.status.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { nano = graph.ai.modelStatus() + ", " + graph.ai.onDeviceModelName() }
    // Whether a Fireworks key is saved; the cloud sheet updates it, so the switches that need the cloud appear at once.
    var cloudOn by remember { mutableStateOf(graph.cloudConfigured) }
    var showCloud by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var llmProgress by remember { mutableFloatStateOf(-1f) }
    var fgInstalled by remember { mutableStateOf(graph.device.functionGemma.isInstalled()) }
    var fgBusy by remember { mutableStateOf(false) }
    var embedProgress by remember { mutableFloatStateOf(-1f) }
    var embedFailed by remember { mutableStateOf(false) }
    val fgImport = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { fgBusy = true; runCatching { graph.device.functionGemma.import(uri) }; fgInstalled = graph.device.functionGemma.isInstalled(); fgBusy = false }
    }

    Column(Modifier.fillMaxSize().pageWash(t, Fur.you).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("You", style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
        Row(Modifier.fillMaxWidth().softCard(t).padding(start = 10.dp, end = 18.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Mascot(72.dp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Nodel lives on this phone", style = MaterialTheme.typography.titleMedium)
                Text("Your notes and health log stay in this app's private storage. Backups are off. Nothing leaves this phone unless you add your own cloud key; then only requests with names hidden, and meal photos you log.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
        Text("Your memory", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            YouRow(Icons.Outlined.Hub, t.violet, "Memory graph", "Everything Nodel learned, as a graph you can query", onGraph)
            YouRow(Icons.Outlined.IosShare, t.link, "Export my memory",
                "One Relate file you own: open it on a laptop with the relate tool, or let an assistant read it", { showExport = true }, last = true)
        }
        if (showExport) ExportSheet(graph, onDone = { showExport = false })
        // Brain2 beyond the app: each row hands the choice to Android or the launcher; the user confirms there.
        Text("Nodel everywhere", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        var morning by remember { mutableStateOf(app.brain2.genui.MorningBrief.enabled(ctx)) }
        var checkins by remember { mutableStateOf(app.brain2.agent.loop.Loop.enabled(ctx)) }
        var think by remember { mutableStateOf(app.brain2.agent.loop.Loop.thinkEnabled(ctx)) }
        var showLoop by remember { mutableStateOf(false) }
        val loopScope = androidx.compose.runtime.rememberCoroutineScope()
        val checkinAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) { checkins = true; loopScope.launch { app.brain2.agent.loop.Loop.setEnabled(ctx, true) } }
        }
        val notifAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) { app.brain2.genui.MorningBrief.set(ctx, true); morning = true }
        }
        val homeAlias = android.content.ComponentName(ctx, "app.brain2.launcher.Brain2HomeChoice")
        var showModels by remember { mutableStateOf(false) }
        var tileNote by remember { mutableStateOf<String?>(null) }
        var tilePending by remember { mutableStateOf(false) }
        var homeOn by remember { mutableStateOf(ctx.packageManager.getComponentEnabledSetting(homeAlias) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED) }
        YouGroup {
            // Brain2 Home: offered to Android as a home app only while this is on; Android's own screen is where the user picks it.
            YouSwitch(Icons.Outlined.Home, t.link, "Nodel as your home screen",
                "The box, Nodel suggests and your apps on your home screen. Turn off to go back.", homeOn) { on ->
                ctx.packageManager.setComponentEnabledSetting(homeAlias,
                    if (on) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP)
                homeOn = on
                if (on) runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) }
            }
            YouRow(Icons.Outlined.Visibility, t.violet, "Preview Nodel Home", "See it without changing your home screen", onClick = {
                ctx.startActivity(android.content.Intent(ctx, app.brain2.launcher.HomeActivity::class.java))
            })
            // Where facts are extracted for memory. Only offered when there is a cloud to use.
            YouRow(Icons.Outlined.Cloud, t.link, "Cloud model (optional)",
                if (cloudOn) "Fireworks · ${graph.ai.cloudModel.substringAfterLast('/')}. Tap to change or remove the key."
                else "Off: everything runs on this phone. Add your own Fireworks key to use a bigger model, names hidden.", { showCloud = true })
            if (cloudOn) {
                var cloudFacts by remember { mutableStateOf(app.brain2.memory.MemoryPrefs.where(ctx) == app.brain2.memory.Brain2ChatModel.Where.CLOUD) }
                YouSwitch(Icons.Outlined.Cloud, t.link, "Organise notes with the cloud model",
                    "Names are hidden on this phone first, and notes about health always stay on the phone. Off (the default): everything is organised on the phone.",
                    cloudFacts) { on ->
                    app.brain2.memory.MemoryPrefs.setWhere(ctx, if (on) app.brain2.memory.Brain2ChatModel.Where.CLOUD else app.brain2.memory.Brain2ChatModel.Where.ON_DEVICE)
                    cloudFacts = on
                }
            }
            // More sources for memory, each off until the user switches it on (and grants its permission).
            var calendarOn by remember { mutableStateOf(app.brain2.memory.MemoryPrefs.calendar(ctx)) }
            var contactsOn by remember { mutableStateOf(app.brain2.memory.MemoryPrefs.contacts(ctx)) }
            val calendarAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
                if (ok) { app.brain2.memory.MemoryPrefs.setCalendar(ctx, true); calendarOn = true; graph.syncSources() }
            }
            val contactsAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
                if (ok) { app.brain2.memory.MemoryPrefs.setContacts(ctx, true); contactsOn = true; graph.syncSources() }
            }
            YouSwitch(Icons.Outlined.CalendarMonth, t.link, "Learn from my calendar",
                "Events from the last month and the next two become part of memory. Names are hidden before anything goes to the cloud; health appointments stay on the phone. Off: memory forgets them.",
                calendarOn) { on ->
                if (on && ctx.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    calendarAsk.launch(android.Manifest.permission.READ_CALENDAR)
                else { app.brain2.memory.MemoryPrefs.setCalendar(ctx, on); calendarOn = on; graph.syncSources() }
            }
            YouSwitch(Icons.Outlined.Contacts, t.link, "Learn from starred contacts",
                "Each starred contact's name, work and birthday becomes part of memory. Phone numbers and emails are not copied. Off: memory forgets them.",
                contactsOn) { on ->
                if (on && ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    contactsAsk.launch(android.Manifest.permission.READ_CONTACTS)
                else { app.brain2.memory.MemoryPrefs.setContacts(ctx, on); contactsOn = on; graph.syncSources() }
            }
            YouSwitch(Icons.Outlined.WbSunny, t.amber, "Morning brief", "At 8:00, a notification with what Nodel suggests today. Made on this phone.", morning) { on ->
                if (on && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    notifAsk.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else { app.brain2.genui.MorningBrief.set(ctx, on); morning = on }
            }
            // Check-ins: the always-on loop (agent/loop, agent-v2.md §3.8). Opt-in; asks for notifications first.
            YouSwitch(Icons.Outlined.NotificationsActive, t.violet, "Check-ins",
                "Nodel looks for what's coming, like an appointment tomorrow or a repeat to order, and nudges you: 1 a day to start, " +
                    "never 22:00–08:00. Rules on this phone; nothing sent.", checkins) { on ->
                if (on && !app.brain2.agent.loop.LoopNotifier.canNotify(ctx) && android.os.Build.VERSION.SDK_INT >= 33)
                    checkinAsk.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else { checkins = on; loopScope.launch { app.brain2.agent.loop.Loop.setEnabled(ctx, on) } }
            }
            // Think ahead (agent/loop/ThinkAhead.kt): the cloud model looks at each new thing; needs check-ins on and a key.
            if (checkins && cloudOn) YouSwitch(Icons.Outlined.AutoAwesome, t.amber, "Think ahead",
                "When you add something, like a reminder, a letter or a note, the cloud model looks at it with what " +
                    "your memory knows. It may ask one question, like whether a blood test needs fasting, or connect a few things " +
                    "you've said on different days into a gentle guess you can answer Yes or No. " +
                    "Names of people are hidden; health notes go too. Each request is in What left this phone.", think) { on -> think = on; loopScope.launch { app.brain2.agent.loop.Loop.setThink(ctx, on) } }
            if (checkins) YouRow(Icons.Outlined.History, t.link, "What check-ins did", "What's coming up, and each time Nodel woke", { showLoop = true })
            if (showLoop) app.brain2.agent.loop.LoopLogDialog(onDismiss = { showLoop = false })
            val widgets = ctx.getSystemService(android.appwidget.AppWidgetManager::class.java)
            if (widgets?.isRequestPinAppWidgetSupported == true) YouRow(Icons.Outlined.Widgets, t.link, "Add Nodel to your home screen",
                "A box on the launcher: type, speak or snap without opening the app", onClick = {
                widgets.requestPinAppWidget(android.content.ComponentName(ctx, app.brain2.capture.TellWidget::class.java), null, null)
            })
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                YouRow(Icons.Outlined.Mic, t.violet, "Add Nodel to the swipe-down panel", "A button next to Wi-Fi and the torch: tap it in any app and speak to Nodel", onClick = {
                    // Android asks "Add tile?". Some phones (realme / ColorOS) never show it and never answer: then, after a
                    // moment, say how to add it by hand instead of doing nothing.
                    tileNote = null; tilePending = true
                    val sbm = ctx.getSystemService(android.app.StatusBarManager::class.java)
                    runCatching {
                        sbm!!.requestAddTileService(android.content.ComponentName(ctx, app.brain2.capture.AskTileService::class.java), "Ask Nodel",
                            android.graphics.drawable.Icon.createWithResource(ctx, app.brain2.R.drawable.ic_k_mic), ctx.mainExecutor) { result ->
                            android.util.Log.i("Brain2Tile", "add tile result $result")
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
            YouRow(Icons.Outlined.Lock, t.link, "What left this phone", "Every cloud request, with its exact payload", onLedger, last = true)
        }
        // The models and tools behind Brain2: one row, opened on demand (status, the optional FunctionGemma model, the demo
        // memory and the model lab), so the page stays about the user.
        Text("How Nodel works", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            val nanoOk = nano.startsWith("READY")
            // The model's status ("READY, Qwen3.5-4B (NPU)") in plain words; the raw value stays in the model lab.
            val nanoShown = when {
                llmProgress in 0f..0.999f -> "downloading ${(llmProgress * 100).toInt()}%"
                nanoOk -> "Ready"
                nano.startsWith("checking") -> "Checking…"
                else -> "Not downloaded yet"
            }
            YouRow(Icons.Outlined.Memory, t.violet, "The AI on this phone",
                if (showModels) "What each model does, and whether it's ready" else if (nanoOk) "Qwen is ready. Tap for every model and tool." else "Qwen: ${nanoShown.lowercase()}",
                { showModels = !showModels }, last = !showModels)
            if (showModels) {
                YouStatus("Qwen3.5-4B", "Understands your notes, questions and requests, on the NPU", nanoShown, nanoOk)
                if (!nanoOk && llmProgress !in 0f..0.999f) YouRow(Icons.Outlined.Download, t.link, "Download Qwen3.5-4B",
                    "2.6 GB, once (Wi-Fi recommended). Nodel understands your notes with it.", {
                        scope.launch {
                            llmProgress = 0f
                            runCatching { app.brain2.core.ai.ModelInstaller.install(app.brain2.core.ai.ModelInstaller.llm(graph.ai.local)) { llmProgress = it } }
                                .onFailure { android.util.Log.w("Brain2Models", "Qwen download failed", it) }
                            llmProgress = -1f
                            nano = graph.ai.modelStatus() + ", " + graph.ai.onDeviceModelName()
                        }
                    })
                val embedOk = graph.embedder.isAvailable()
                YouStatus("EmbeddingGemma", "Finds notes by meaning", when {
                    embedProgress in 0f..0.999f -> "downloading ${(embedProgress * 100).toInt()}%"
                    embedOk -> "ready"
                    embedFailed -> "download failed"
                    else -> "not downloaded"
                }, embedOk)
                val stt = SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
                YouStatus("Speech to text", "Turns voice notes into text", if (stt) "on this phone" else "unavailable, type instead", stt)
                YouStatus("Text recognition (ML Kit)", "Reads photos, receipts and letters", "built in", true)
                YouStatus("FunctionGemma", "Phone commands, on this phone (optional)", if (fgBusy) "copying" else if (fgInstalled) "ready" else "not added", fgInstalled)
                YouStatus("Cloud model (Fireworks)", "Optional, your own key. Only text with names hidden", if (cloudOn) "ready · ${graph.ai.cloudModel.substringAfterLast('/')}" else "off", cloudOn)
                YouStatus("Organising notes", "Runs in the background on this phone", drainer.lastError ?: "no problems", drainer.lastError == null)
                if (!fgInstalled) YouRow(Icons.Outlined.TaskAlt, t.mint, "Add the FunctionGemma model", "Mobile Actions .litertlm from Hugging Face (Gemma terms). Phone commands work without it.",
                    { fgImport.launch(arrayOf("*/*")) })
                // Memory and search by meaning both need this model, and onboarding is the only other place it is offered.
                if (!embedOk && embedProgress !in 0f..0.999f) YouRow(Icons.Outlined.Download, t.link, "Download EmbeddingGemma",
                    "184 MB, once. Your memory and finding notes by meaning need it.", {
                        scope.launch {
                            embedFailed = false; embedProgress = 0f
                            runCatching { ModelDownloader.download(ctx) { embedProgress = it } }
                                .onSuccess { app.brain2.pipeline.EmbedWorker.kick(ctx) }
                                .onFailure { embedFailed = true; android.util.Log.w("Brain2Models", "embedder download failed", it) }
                            embedProgress = -1f
                        }
                    })
                YouRow(Icons.Outlined.TaskAlt, t.amber, "Load Maya's demo memory", "40 synthetic notes from the demo persona, organised on this phone", onDemo,
                    last = !app.brain2.DebugHooks.HAS_LAB)
                // Only debug builds carry the benchmarks.
                if (app.brain2.DebugHooks.HAS_LAB) YouRow(Icons.Outlined.Science, t.muted, "Model lab", "Benchmarks and model checks", onLab, last = true)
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
    if (showCloud) CloudKeySheet(graph, onDone = { showCloud = false; cloudOn = graph.cloudConfigured })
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
 * Saves or removes the user's Fireworks key and model: the optional cloud tier. Without a key nothing leaves the phone.
 *
 * @param onDone Called when the sheet closes, saved or not.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CloudKeySheet(graph: AppGraph, onDone: () -> Unit) {
    val t = LocalTokens.current
    val fw = graph.ai.fireworks
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(fw.model) }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDone, containerColor = t.canvas) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IconDisc(Icons.Outlined.Cloud, t.link, 48.dp)
            Text("Cloud model", style = MaterialTheme.typography.headlineSmall)
            Text("Optional. With your own Fireworks AI key, Nodel can use a bigger model for organising notes, answers and Think ahead. " +
                "Names are replaced on this phone before anything is sent, notes about health stay here, and every request is listed in " +
                "What left this phone. The key is stored only on this phone.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
            SoftField(key, { key = it }, if (fw.isConfigured) "A key is saved. Paste a new one to replace it" else "Fireworks API key", Modifier.fillMaxWidth())
            SoftField(model, { model = it }, "Model", Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (fw.isConfigured) Text("Remove key", style = MaterialTheme.typography.labelLarge, color = t.danger,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { fw.apiKey = null; onDone() }
                        .padding(horizontal = 14.dp, vertical = 11.dp))
                Spacer(Modifier.weight(1f))
                Text("Cancel", style = MaterialTheme.typography.labelLarge, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { onDone() }
                    .padding(horizontal = 14.dp, vertical = 11.dp))
                Spacer(Modifier.width(6.dp))
                val canSave = key.isNotBlank() || (fw.isConfigured && model.isNotBlank())
                Text("Save", style = MaterialTheme.typography.labelLarge, color = if (canSave) Color.White else t.muted,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (canSave) t.ink else t.fill2)
                        .clickable(role = Role.Button, enabled = canSave) {
                            if (key.isNotBlank()) fw.apiKey = key
                            fw.model = model
                            onDone()
                        }.padding(horizontal = 18.dp, vertical = 11.dp))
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
    fun export(withText: Boolean) = scope.launch {
        busy = true
        runCatching { app.brain2.memory.MemoryExport.export(ctx, graph.memory, withText, graph.ai.onDeviceModelName()) }
            .onSuccess { r ->
                done = "${r.file.name} · ${r.bytes / 1024} KB · " + r.counts.entries.joinToString(", ") { "${it.value} ${it.key}" }
                ctx.startActivity(app.brain2.memory.MemoryExport.shareIntent(ctx, r.file))
            }
            .onFailure { done = "Couldn't export just now: ${it.message?.take(120)}"; android.util.Log.w("Brain2Memory", "export failed", it) }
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
            if (busy) Text("Copying your memory…", style = MaterialTheme.typography.bodyMedium, color = t.link)
            done?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted) }
            YouRow(Icons.Outlined.Lock, t.ok, "Memories only (recommended)",
                "People, places, facts, preferences and each fact's short quote. Not your notes' full text.", { if (!busy) export(false) })
            YouRow(Icons.Outlined.Description, t.amber, "Everything, with your notes' text",
                "Also every note in full. Anyone who gets the file can read them.", { if (!busy) export(true) }, last = true)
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
    app.brain2.agent.loop.Loop.clear(ctx)
    runCatching { app.brain2.agent.loop.Loop.start(ctx) }
    runCatching { graph.forgetMemory() }.onFailure { android.util.Log.w("Brain2Memory", "couldn't empty memory", it) }
    listOf("audio", "photos", "docs", "food").forEach { File(ctx.filesDir, it).deleteRecursively() }
    withContext(Dispatchers.Main) { ConversationStore.clear(ctx) }
    ctx.cacheDir.deleteRecursively()
}
private const val TILE_BY_HAND = "Your phone didn't show the prompt, so add it by hand: swipe down twice from the top, tap the pencil (Edit), " +
    "find Ask Nodel with Nodel's mic, and drag it up into your tiles."
