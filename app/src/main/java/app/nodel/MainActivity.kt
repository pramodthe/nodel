package app.nodel

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.nodel.capture.VoiceScreen
import app.nodel.capture.WriteScreen
import app.nodel.chat.AskScreen
import app.nodel.chat.Attach
import app.nodel.core.ui.NodelTheme
import app.nodel.demo.DemoMemoryLoader
import app.nodel.home.TABS_MAIN
import app.nodel.notes.NoteDetailScreen
import app.nodel.settings.ActionsScreen
import app.nodel.settings.LedgerScreen
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * Single-activity app. Debug/automation hooks via adb:
 *   --es spike <name> [--es option STABLE]   open the model lab and run a spike
 *   --es note "<text>" [--es date 2026-10-12] add a typed note
 *   --ez seed true                            load Maya's demo memory
 *   --es ask "<question>"                     open Ask and run the question
 *   --es photo <path in app external files>   import an image as a photo note (testing)
 *   --es attach <path>                        hand a photo to Ask as if just taken (on-phone sorting)
 *   --es nodel_action ask|listen|camera        what the shortcuts, widget and Quick Settings tile send
 */
class MainActivity : ComponentActivity() {

    private val labLines = mutableStateListOf<String>()
    private val askRequest = mutableStateOf<String?>(null)
    /** A photo or file added from Home (or the voice button there): handled in the Ask conversation. */
    private val attachRequest = mutableStateOf<app.nodel.chat.Attach?>(null)
    private val listenRequest = mutableStateOf(false)
    /** From a shortcut, the widget or the tile: open Ask ready to type, or the camera (sorted on the phone). */
    private val typeRequest = mutableStateOf(false)
    private val cameraRequest = mutableStateOf(0)
    /** From Nodel Home (the launcher): a page or a note to open ("health", "note:12", "entity:4"). */
    private val openRequest = mutableStateOf<String?>(null)
    private val log: (String) -> Unit = { msg -> Log.i(NodelApplication.TAG, msg); runOnUiThread { labLines += msg } }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Light only: dark status and navigation icons on the light canvas.
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val graph = AppGraph.get(this)
        val first = savedInstanceState == null
        // Benchmarks and model checks run from adb only in debug builds.
        val autoSpike = if (first && BuildConfig.DEBUG) intent.getStringExtra("spike") else null
        if (first) handleAutomation(graph)

        setContent {
            NodelTheme {
                Surface {
                    var screen by rememberSaveable {
                        mutableStateOf(when {
                            autoSpike != null -> "lab"
                            intent.getStringExtra("screen") != null -> intent.getStringExtra("screen")!!
                            !app.nodel.settings.Onboarding.done(this@MainActivity) -> "onboarding"
                            else -> "timeline"
                        })
                    }
                    val pendingAsk by askRequest
                    androidx.compose.runtime.LaunchedEffect(pendingAsk) { if (pendingAsk != null) screen = "ask" }
                    val pendingAttach by attachRequest
                    val pendingListen by listenRequest
                    val pendingType by typeRequest
                    androidx.compose.runtime.LaunchedEffect(pendingAttach, pendingListen, pendingType) {
                        if ((pendingAttach != null || pendingListen || pendingType) && screen != "onboarding") screen = "ask"
                    }
                    val homePhotos = app.nodel.home.rememberPhotoTaker(onPhoto = { attachRequest.value = app.nodel.chat.Attach.Photo(it.absolutePath) },
                        onFile = { u, m -> attachRequest.value = app.nodel.chat.Attach.Doc(u, m) })
                    val cameraAsk by cameraRequest
                    androidx.compose.runtime.LaunchedEffect(cameraAsk) { if (cameraAsk > 0 && screen != "onboarding") homePhotos.camera() }
                    var noteId by rememberSaveable { mutableLongStateOf(0L) }
                    val scope = rememberCoroutineScope()
                    // A small back stack: back returns to the page you came from (Documents → a document → back to Documents).
                    val stack = remember { mutableStateListOf<String>() }
                    var lastSeen by remember { mutableStateOf(screen) }
                    var popping by remember { mutableStateOf(false) }
                    androidx.compose.runtime.LaunchedEffect(screen) {
                        if (screen != lastSeen) {
                            if (screen == "timeline") stack.clear()
                            else if (!popping && lastSeen != "onboarding") { stack.add(lastSeen); if (stack.size > 20) stack.removeAt(0) }
                            popping = false; lastSeen = screen
                        }
                    }
                    val back: () -> Unit = { popping = true; screen = stack.removeLastOrNull() ?: "timeline" }
                    BackHandler(enabled = screen != "timeline") { back() }
                    var capture by remember { mutableStateOf(false) }
                    var healthStart by remember { mutableStateOf<String?>(null) }
                    val pendingOpen by openRequest
                    androidx.compose.runtime.LaunchedEffect(pendingOpen) {
                        val o = pendingOpen ?: return@LaunchedEffect
                        openRequest.value = null
                        if (screen == "onboarding") return@LaunchedEffect
                        when {
                            o.startsWith("note:") -> o.removePrefix("note:").toLongOrNull()?.let { noteId = it; screen = "detail" }
                            o == "health" -> { healthStart = null; screen = "health" }
                            else -> screen = o
                        }
                    }
                    val tabbed = screen in app.nodel.home.TABS_MAIN || screen == "detail"
                    // A note keeps the tab you opened it from lit (Home, or Notes), not always Notes.
                    var lastTab by rememberSaveable { mutableStateOf("timeline") }
                    if (screen in app.nodel.home.TABS_MAIN) lastTab = screen
                    // A note just moved to the trash: offered back for a few seconds.
                    var trashed by remember { mutableStateOf<Long?>(null) }
                    androidx.compose.runtime.LaunchedEffect(trashed) { if (trashed != null) { kotlinx.coroutines.delay(7000); trashed = null } }
                    if (capture) app.nodel.capture.CaptureSheet(graph, onDismiss = { capture = false }, onSpeak = { screen = "voice" }, onWrite = { screen = "write" },
                        onPhoto = { id -> capture = false; noteId = id; screen = "detail" },
                        onMeal = { capture = false; healthStart = "camera"; screen = "health" })
                    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f).let {
                        if (tabbed) it.consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.Companion.navigationBars) else it
                    }) {
                    when (screen) {
                        "write" -> WriteScreen(graph) { id -> if (id != null) { noteId = id; screen = "detail" } else screen = "timeline" }
                        "voice" -> VoiceScreen(graph) { id -> if (id != null) { noteId = id; screen = "detail" } else screen = "timeline" }
                        "detail" -> NoteDetailScreen(graph, noteId, onAskAbout = { f -> attachRequest.value = app.nodel.chat.Attach.About(f) }, onTrashed = { trashed = it }) { back() }
                        "ledger" -> LedgerScreen(graph) { back() }
                        "health" -> androidx.compose.runtime.key(healthStart) {
                            app.nodel.health.ui.HealthScreen(graph, onBack = null, startWith = healthStart,
                                onAsk = { q -> askRequest.value = q; screen = "ask" })
                        }
                        "actions" -> ActionsScreen(graph, onOpenNote = { noteId = it; screen = "detail" }) { back() }
                        "documents" -> app.nodel.notes.DocumentsScreen(graph, onBack = { back() }, onOpen = { noteId = it; screen = "detail" })
                        "onboarding" -> app.nodel.settings.OnboardingScreen(graph) { screen = "timeline" }
                        "settings" -> app.nodel.settings.SettingsScreen(graph, onBack = { screen = "timeline" }, onLedger = { screen = "ledger" }, onActions = { screen = "actions" },
                            onDeleted = { screen = "timeline" }, onHealth = { healthStart = null; screen = "health" },
                            onDemo = { scope.launch { DemoMemoryLoader.load(applicationContext, graph) } }, onLab = { screen = "lab" },
                            onGraph = { screen = "memory" }, onGoals = { screen = "goals" }, onMap = { screen = "map" })
                        "map" -> app.nodel.maps.MapScreen(graph) { back() }
                        "goals" -> app.nodel.goals.GoalsScreen(graph) { back() }
                        "memory" -> app.nodel.graph.MemoryScreen(graph, onBack = { back() }, onOpenNote = { noteId = it; screen = "detail" })
                        "ask", "live" -> androidx.compose.runtime.key(pendingAsk) {
                            AskScreen(graph, pendingAsk, onBack = { askRequest.value = null; back() },
                                onOpenNote = { noteId = it; screen = "detail" }, onOpenActions = { screen = "actions" },
                                onShowGraph = { screen = "memory" },
                                onOpenHealth = { healthStart = null; screen = "health" }, onLedger = { screen = "ledger" },
                                onOpenMap = { screen = "map" },
                                attach = pendingAttach, listen = pendingListen, type = pendingType,
                                onConsumed = { attachRequest.value = null; listenRequest.value = false; typeRequest.value = false },
                                )
                        }
                        "lab" -> DebugHooks.Lab(applicationContext, labLines, log, autoSpike)
                        else -> {
                            val notes by graph.db.notes().timeline().collectAsState(initial = emptyList())
                            val outstanding by graph.db.jobs().observeOutstanding().collectAsState(initial = 0)
                            val drainer by graph.drainer.status.collectAsState()
                            // What memory holds now; read again when a note is added.
                            val facts by androidx.compose.runtime.produceState(0, notes.size) { value = graph.noteMemory.currentFacts() }
                            val docTitles by graph.db.docs().observeTitles().collectAsState(initial = emptyList())
                            val docMap = remember(docTitles) { docTitles.associateBy { it.noteId } }
                            if (screen == "notes") app.nodel.notes.NotesScreen(notes, docMap, onOpen = { noteId = it; screen = "detail" }, onWrite = { capture = true })
                            else app.nodel.home.HomeScreen(
                                summary = run {
                                    val today = remember { LocalDate.now() }
                                    val prof by graph.db.health().observeProfile().collectAsState(initial = null)
                                    val meals by graph.db.health().observeFoodOn(today.toString()).collectAsState(initial = emptyList())
                                    val act by graph.db.health().observeActivity(today.toString()).collectAsState(initial = null)
                                    val actions by graph.db.actions().observeAll().collectAsState(initial = emptyList())
                                    val docs by graph.db.docs().observeDocuments().collectAsState(initial = emptyList())
                                    val people by androidx.compose.runtime.produceState(emptyList<String>(), notes.size) { value = graph.noteMemory.people() }
                                    androidx.compose.runtime.LaunchedEffect(Unit) {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { graph.health.activity.refresh() } }
                                    }
                                    val clock = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.UK)
                                    val dayFmt = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.UK)
                                    val nowT = java.time.LocalDateTime.now()
                                    val dueAt = { a: app.nodel.core.data.ActionItem -> a.dueAt?.let { runCatching { java.time.LocalDateTime.parse(it) }.getOrNull() } }
                                    val open = actions.filter { it.status != "done" }.sortedWith(compareBy({ dueAt(it) == null }, { dueAt(it) }))
                                    val label = { d: java.time.LocalDateTime -> (when (d.toLocalDate()) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> d.format(dayFmt) }) +
                                        ", " + d.format(clock).lowercase() }
                                    val appt = docs.mapNotNull { d -> d.appointmentAt?.let { runCatching { java.time.LocalDateTime.parse(it) }.getOrNull() }?.takeIf { it.isAfter(nowT) }?.let { it to d } }
                                        .minByOrNull { it.first }
                                    // Today's agenda: to-dos due today or overdue, then appointments from documents in the next 3 days.
                                    // Compact, so it stays on one line beside the item: "6pm", "Tomorrow 9am", "Fri 27 Nov".
                                    val hm = { d: java.time.LocalDateTime -> d.format(java.time.format.DateTimeFormatter.ofPattern(if (d.minute == 0) "ha" else "h:mma", java.util.Locale.UK)).lowercase() }
                                    val shortTime = { d: java.time.LocalDateTime -> when (d.toLocalDate()) {
                                        today -> hm(d); today.plusDays(1) -> "Tomorrow " + hm(d)
                                        else -> d.format(dayFmt) } }
                                    val todoItems = open.mapNotNull { a -> dueAt(a)?.let { d -> d to app.nodel.home.AgendaItem(if (d.toLocalDate().isBefore(today)) "Overdue" else shortTime(d), a.text, todoId = a.id, late = d.isBefore(nowT)) } }
                                    val apptItems = docs.mapNotNull { d -> d.appointmentAt?.let { runCatching { java.time.LocalDateTime.parse(it) }.getOrNull() }?.takeIf { it.isAfter(nowT) }
                                        ?.let { at -> at to app.nodel.home.AgendaItem(shortTime(at), d.appointmentWhat ?: d.title ?: "Appointment", noteId = d.noteId) } }
                                    val agendaToday = (todoItems.filter { !it.first.toLocalDate().isAfter(today) } + apptItems.filter { !it.first.toLocalDate().isAfter(today.plusDays(2)) })
                                        .sortedBy { it.first }.map { it.second }
                                    val agendaNext = (todoItems + apptItems).filter { it.first.toLocalDate().isAfter(today) }.minByOrNull { it.first }?.let { (at, item) ->
                                        item.copy(time = label(at)) }
                                    // Coming up: overdue and dated to-dos, appointments in documents this week, then undated to-dos.
                                    val undated = open.filter { dueAt(it) == null }.map { a -> app.nodel.home.AgendaItem("", a.text, todoId = a.id) }
                                    val upcoming = (todoItems + apptItems.filter { !it.first.toLocalDate().isAfter(today.plusDays(7)) })
                                        .sortedBy { it.first }.map { it.second } + undated
                                    app.nodel.home.HomeSummary(
                                        todos = open.take(3).map { a -> app.nodel.home.TodoLine(a.id, a.text, dueAt(a)?.let(label), dueAt(a)?.isBefore(nowT) == true) },
                                        openTodos = open.size, dueToday = open.count { dueAt(it)?.toLocalDate()?.let { d -> !d.isAfter(today) } == true },
                                        notes = notes.size,
                                        recent = notes.take(3).map { it to docMap[it.id] },
                                        documents = docs.size,
                                        nextAppointment = appt?.let { (at, d) -> "${d.appointmentWhat ?: "Appointment"} · ${label(at)}" },
                                        people = people.take(4), peopleCount = people.size,
                                        health = app.nodel.health.HealthMath.day(today, prof, meals, act),
                                        agenda = agendaToday, nextUp = agendaNext, healthHint = app.nodel.health.HealthMath.missingHint(prof),
                                        upcoming = upcoming,
                                    )
                                },
                                factCount = facts, outstanding = outstanding,
                                onTell = { text -> attachRequest.value = app.nodel.chat.Attach.Say(text) },
                                onListen = { listenRequest.value = true }, photos = homePhotos,
                                // What the user picked Nodel for (onboarding, or You): Home shows those parts.
                                interests = app.nodel.settings.Onboarding.interests(this@MainActivity),
                                onType = { typeRequest.value = true },
                                onOpenNote = { noteId = it; screen = "detail" },
                                onToggleTodo = { id -> scope.launch {
                                    graph.db.actions().get(id)?.let { a -> graph.reminders.tick(graph.db, a, true) }
                                } },
                                // Home's card opens Ask exactly as the Ask button does.
                                onPage = { p -> if (p == "health") healthStart = null; if (p == "ask") askRequest.value = null; screen = p },
                                brief = {
                                    // Daily brief (R27): deterministic, from the context graph; refreshed when notes or facts change.
                                    val briefer = remember { app.nodel.genui.Brief(graph, applicationContext) }
                                    var msgs by remember { mutableStateOf<List<String>?>(null) }
                                    var version by remember { mutableStateOf(0) }
                                    androidx.compose.runtime.LaunchedEffect(notes.size, facts, version) { msgs = runCatching { briefer.messages() }.getOrDefault(emptyList()) }
                                    val shown = msgs
                                    if (shown != null && shown.isEmpty()) app.nodel.home.CaughtUp()
                                    if (!shown.isNullOrEmpty()) androidx.compose.runtime.key(shown) {
                                        app.nodel.genui.NodelSurfaceHost(shown, onEvent = { e ->
                                            val c = e.context
                                            when (e.type) {
                                                "brief" -> {
                                                    briefer.mark("${c["key"]}", "${c["action"]}"); version++
                                                    // Done and Later on Home are answers too: they move the check-ins' daily budget.
                                                    if (app.nodel.agent.loop.Loop.enabled(applicationContext)) app.nodel.agent.loop.Loop.answered(applicationContext,
                                                        if (c["action"] == "done") app.nodel.agent.loop.Loop.ACTED else app.nodel.agent.loop.Loop.LATER)
                                                }
                                                // One tap on a suggestion: the conversation shows exactly what will happen, for Confirm.
                                                "brief_act" -> {
                                                    val act = "${c["act"]}"; val key = "${c["key"]}"
                                                    // "Put back" on the memory tidy's documents kept twice.
                                                    if (act.startsWith("restore:")) scope.launch { briefer.putBack(key, act); version++ }
                                                    else {
                                                        if (!app.nodel.chat.Attach.waitsForConfirm(act)) { briefer.mark(key, "later"); version++ }
                                                        if (act == "camera") homePhotos.camera()
                                                        else app.nodel.chat.Attach.ofAct(act, "${c["title"]}", key)?.let { attachRequest.value = it }
                                                    }
                                                }
                                                "open_note" -> (c["noteId"] as? Number)?.toLong()?.let { noteId = it; screen = "detail" }
                                                // Same, Different, Not sure on a "maybe the same" question.
                                                "brief_same" -> scope.launch { briefer.answerSame("${c["key"]}", "${c["answer"]}"); version++ }
                                                "brief_still" -> scope.launch { briefer.answerStill("${c["key"]}", "${c["answer"]}"); version++ }
                                                // Done, Not yet, Drop it on a check-in's question: kept as from its notification.
                                                "brief_answer" -> scope.launch {
                                                    app.nodel.agent.loop.Loop.answerOnHome(applicationContext, graph.db.outcomes(),
                                                        "${c["key"]}".removePrefix("question:"), "${c["answer"]}")
                                                    version++
                                                }
                                            }
                                        })
                                    }
                                },
                            )
                        }
                    }
                    trashed?.let { id ->
                        app.nodel.core.ui.UndoBar("Moved to trash", androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                            .let { if (tabbed) it else it.navigationBarsPadding() }) {
                            trashed = null; scope.launch { graph.notes.restore(id) }
                        }
                    }
                    }
                    if (tabbed) app.nodel.home.NodelNavBar(if (screen == "detail") lastTab else screen, onTab = { t -> screen = t }, onAssistant = { askRequest.value = null; screen = "ask" })
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The Nodel device link runs as a foreground service, which Android lets Nodel start only while it is on screen.
        app.nodel.link.Link.startIfLinked(this)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutomation(AppGraph.get(this))
    }

    private fun handleAutomation(graph: AppGraph) {
        // MainActivity is exported (it's the launcher entry). Extras that add notes, read files or send words to the
        // assistant are accepted only from Nodel's own screens (they carry this process's token) or in debug builds (adb).
        // Shortcuts, the widget, the tile and the assist gesture only open the box, the mic or the camera.
        val trusted = BuildConfig.DEBUG || intent.getStringExtra(InternalIntent.EXTRA) == InternalIntent.token
        intent.removeExtra(InternalIntent.EXTRA)
        if (!trusted) listOf("note", "seed", "ask", "photo", "attach", "say", "attach_uri", "attach_mime", "nodel_act", "nodel_title", "nodel_key", "document",
            app.nodel.link.Link.EXTRA_CALL)
            .forEach { intent.removeExtra(it) }
        val note = intent.getStringExtra("note")
        val date = intent.getStringExtra("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        val seed = intent.getBooleanExtra("seed", false)
        intent.getStringExtra("ask")?.let { askRequest.value = it }
        // An action from the Nodel device, tapped in its notification (link/LinkService): its card in Ask.
        intent.getStringExtra(app.nodel.link.Link.EXTRA_CALL)?.let { raw -> app.nodel.link.Link.attachOf(raw)?.let { attachRequest.value = it } }
        // Shortcuts, the widget, the Quick Settings tile and the assist gesture (Nodel as the digital assistant app).
        when {
            intent.action == android.content.Intent.ACTION_ASSIST -> listenRequest.value = true
            else -> when (intent.getStringExtra(app.nodel.capture.Everywhere.EXTRA)) {
                app.nodel.capture.Everywhere.ASK -> typeRequest.value = true
                app.nodel.capture.Everywhere.LISTEN -> listenRequest.value = true
                app.nodel.capture.Everywhere.CAMERA -> cameraRequest.value++
            }
        }
        intent.removeExtra(app.nodel.capture.Everywhere.EXTRA)
        intent.getStringExtra("photo")?.let { path ->
            val src = java.io.File(getExternalFilesDir(null), path)
            if (src.exists()) graph.scope.launch {
                val dst = java.io.File(java.io.File(filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.png")
                src.copyTo(dst); graph.notes.addPhotoFile(dst, LocalDate.of(2026, 10, 30))
            }
        }
        // Debug/testing: --es attach <path> (absolute, or under the app's external files dir): a photo handed to the
        // conversation as if just taken, so it goes through the on-phone sorting (meal / document / other).
        intent.getStringExtra("attach")?.let { path ->
            val photos = java.io.File(filesDir, "photos").apply { mkdirs() }
            val src = if (path.startsWith("/")) java.io.File(path) else java.io.File(getExternalFilesDir(null), path)
            if (src.exists()) {
                // A photo Nodel Home just took is already in private storage; anything else is copied in first.
                val dst = if (src.parentFile?.canonicalPath == photos.canonicalPath) src
                    else java.io.File(photos, "photo-${System.currentTimeMillis()}.${src.extension.ifBlank { "jpg" }}").also { src.copyTo(it) }
                attachRequest.value = app.nodel.chat.Attach.Photo(dst.absolutePath)
            }
        }
        // From Nodel Home: words for the conversation, a document, a suggestion's one tap, a page to open.
        intent.getStringExtra("say")?.takeIf { it.isNotBlank() }?.let { attachRequest.value = app.nodel.chat.Attach.Say(it) }
        intent.getStringExtra("attach_uri")?.let { attachRequest.value = app.nodel.chat.Attach.Doc(android.net.Uri.parse(it), intent.getStringExtra("attach_mime")) }
        intent.getStringExtra("nodel_act")?.let { act ->
            app.nodel.chat.Attach.ofAct(act, intent.getStringExtra("nodel_title").orEmpty(), intent.getStringExtra("nodel_key"))?.let { attachRequest.value = it }
        }
        intent.getStringExtra("open")?.let { openRequest.value = it }
        // A check-in's notification (agent/loop): a message id and its random token. The action comes from the loop's
        // database, only for a message that was really shown and only with its token, so another app can't open, answer
        // or hide a check-in by guessing ids. Opening it counts as acting on it.
        intent.getLongExtra(app.nodel.agent.loop.LoopNotifier.EXTRA, -1L).takeIf { it > 0 }?.let { id ->
            val token = intent.getStringExtra(app.nodel.agent.loop.LoopNotifier.TOKEN)
            listOf(app.nodel.agent.loop.LoopNotifier.EXTRA, app.nodel.agent.loop.LoopNotifier.TOKEN).forEach { intent.removeExtra(it) }
            graph.scope.launch {
                val m = app.nodel.agent.loop.Loop.db(this@MainActivity).message(id)?.takeIf { it.state == "sent" && token != null && it.token == token }
                    ?: return@launch
                m.notification?.let { app.nodel.agent.loop.LoopNotifier.cancel(this@MainActivity, it) }
                app.nodel.agent.loop.Loop.offer(this@MainActivity, "tap", "$id:acted", app.nodel.agent.loop.Loop.REPLY, "$id|${app.nodel.agent.loop.Loop.ACTED}")
                val act = m.act ?: return@launch
                // A page to open ("open:goals"), as Home's links do.
                if (act.startsWith("open:")) { openRequest.value = act.removePrefix("open:"); return@launch }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    app.nodel.chat.Attach.ofAct(act, m.actTitle ?: m.title, null)?.let { attachRequest.value = it }
                }
            }
        }
        listOf("attach", "say", "attach_uri", "attach_mime", "nodel_act", "nodel_title", "nodel_key", "open").forEach { intent.removeExtra(it) }
        // Debug/demo: --es document <path under the app's external files dir> (a PDF or an image), kept today.
        intent.getStringExtra("document")?.let { path ->
            val src = java.io.File(getExternalFilesDir(null), path)
            if (src.exists()) graph.scope.launch {
                if (src.name.endsWith(".pdf", true)) {
                    val dst = java.io.File(java.io.File(filesDir, "docs").apply { mkdirs() }, "doc-${System.currentTimeMillis()}.pdf")
                    src.copyTo(dst); graph.notes.addDocumentFile(dst, LocalDate.now())
                } else {
                    val dst = java.io.File(java.io.File(filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.${src.extension}")
                    src.copyTo(dst); graph.notes.addPhotoFile(dst, LocalDate.now())
                }
            }
        }
        // Debug builds only (adb): test hooks for the memory file and for cleaning up after tests. Nothing in release builds.
        DebugHooks.handle(this, intent, graph)
        if (note == null && !seed) return
        graph.scope.launch {
            if (seed) DemoMemoryLoader.load(applicationContext, graph)
            if (note != null) graph.notes.addText(note, date)
        }
    }
}

/** A secret for this process only: intents from Nodel's own screens carry it, so other apps can't drive MainActivity. */
object InternalIntent {
    const val EXTRA = "nodel_internal"
    val token: String = java.util.UUID.randomUUID().toString()
}
