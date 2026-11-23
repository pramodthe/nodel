package app.brain2

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.brain2.demo.DemoMemoryLoader
import app.brain2.spike.Day1Spikes
import app.brain2.spike.SpikeRunner
import app.brain2.ui.ActionsScreen
import app.brain2.ui.AskScreen
import app.brain2.ui.LedgerScreen
import app.brain2.ui.ReflectScreen
import app.brain2.ui.Brain2Theme
import app.brain2.ui.NoteDetailScreen
import app.brain2.ui.SpikeLab
import app.brain2.ui.VoiceScreen
import app.brain2.ui.WriteScreen
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Single-activity app. Debug/automation hooks via adb:
 *   --es spike <name>                         open the model lab and run a spike
 *   --es note "<text>" [--es date 2026-10-12] add a typed note
 *   --ez seed true                            load Maya's demo memory
 *   --es ask "<question>"                     open Ask and run the question
 *   --es photo <path in app external files>   import an image as a photo note (testing)
 */
class MainActivity : ComponentActivity() {

    private val labLines = mutableStateListOf<String>()
    private val askRequest = mutableStateOf<String?>(null)
    private val graphHighlight = mutableStateOf<Set<Long>>(emptySet())
    private val log: (String) -> Unit = { msg -> Log.i(Brain2Application.TAG, msg); runOnUiThread { labLines += msg } }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Light only: dark status and navigation icons on the light canvas.
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val graph = AppGraph.get(this)
        val cloud = (application as Brain2Application).cloudConfigured
        val first = savedInstanceState == null
        val autoSpike = if (first) intent.getStringExtra("spike") else null
        if (first) handleAutomation(graph)

        setContent {
            Brain2Theme {
                Surface {
                    var screen by rememberSaveable {
                        mutableStateOf(when {
                            autoSpike != null -> "lab"
                            intent.getStringExtra("screen") != null -> intent.getStringExtra("screen")!!
                            !app.brain2.ui.Onboarding.done(this@MainActivity) -> "onboarding"
                            else -> "timeline"
                        })
                    }
                    val pendingAsk by askRequest
                    androidx.compose.runtime.LaunchedEffect(pendingAsk) { if (pendingAsk != null) screen = "ask" }
                    var noteId by rememberSaveable { mutableLongStateOf(0L) }
                    var entityId by rememberSaveable { mutableLongStateOf(0L) }
                    val scope = rememberCoroutineScope()
                    BackHandler(enabled = screen != "timeline") { screen = "timeline" }
                    var capture by remember { mutableStateOf(false) }
                    val tabbed = screen in app.brain2.ui.TABS_MAIN || screen == "entity" || screen == "detail"
                    if (capture) app.brain2.ui.CaptureSheet(graph, onDismiss = { capture = false }, onSpeak = { screen = "voice" }, onWrite = { screen = "write" },
                        onPhoto = { id -> capture = false; noteId = id; screen = "detail" })
                    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f).let {
                        if (tabbed) it.consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.Companion.navigationBars) else it
                    }) {
                    when (screen) {
                        "write" -> WriteScreen(graph) { id -> if (id != null) { noteId = id; screen = "detail" } else screen = "timeline" }
                        "voice" -> VoiceScreen(graph) { id -> if (id != null) { noteId = id; screen = "detail" } else screen = "timeline" }
                        "detail" -> NoteDetailScreen(graph, noteId) { screen = "timeline" }
                        "ledger" -> LedgerScreen(graph) { screen = "timeline" }
                        "actions" -> ActionsScreen(graph) { screen = "timeline" }
                        "onboarding" -> app.brain2.ui.OnboardingScreen(graph) { screen = "timeline" }
                        "settings" -> app.brain2.ui.SettingsScreen(graph, onBack = { screen = "timeline" }, onReview = { screen = "review" }, onLedger = { screen = "ledger" }, onActions = { screen = "actions" },
                            onDeleted = { screen = "timeline" })
                        "review" -> app.brain2.ui.ReviewScreen(graph, onBack = { screen = "settings" }, onOpenNote = { noteId = it; screen = "detail" })
                        "memory" -> app.brain2.ui.MemoryScreen(graph, onBack = { graphHighlight.value = emptySet(); screen = "timeline" },
                            onOpenEntity = { entityId = it; screen = "entity" }, highlight = graphHighlight.value,
                            onOpenNote = { noteId = it; screen = "detail" })
                        "entity" -> app.brain2.ui.EntityScreen(graph, entityId, onBack = { screen = "memory" },
                            onOpenNote = { noteId = it; screen = "detail" }, onOpenEntity = { entityId = it })
                        "reflect" -> ReflectScreen(graph, onBack = { screen = "timeline" }, onOpenNote = { noteId = it; screen = "detail" })
                        "ask" -> androidx.compose.runtime.key(pendingAsk) {
                            AskScreen(graph, pendingAsk, onBack = { askRequest.value = null; screen = "timeline" },
                                onOpenNote = { noteId = it; screen = "detail" }, onOpenActions = { screen = "actions" },
                                onShowGraph = { graphHighlight.value = it; screen = "memory" },
                                onCapture = { capture = true }, onSpeak = { screen = "voice" })
                        }
                        "lab" -> SpikeLab(remember { SpikeRunner(applicationContext, log) }, remember { Day1Spikes(applicationContext, log) }, cloud, labLines, autoSpike)
                        else -> {
                            val notes by graph.db.notes().timeline().collectAsState(initial = emptyList())
                            val outstanding by graph.db.jobs().observeOutstanding().collectAsState(initial = 0)
                            val drainer by graph.drainer.status.collectAsState()
                            val facts by graph.db.graph().observeAcceptedFactCount().collectAsState(initial = 0)
                            val spans by graph.db.graph().observeEvidenceSpans().collectAsState(initial = emptyList())
                            val spanMap = remember(spans) { spans.groupBy({ it.noteId }, { it.start..it.end }) }
                            val reflectOn = graph.policy.policy.collectAsState().value.reflectEnabled
                            if (screen == "notes") app.brain2.ui.NotesScreen(notes, spanMap, onOpen = { noteId = it; screen = "detail" }, onWrite = { screen = "write" })
                            else app.brain2.ui.HomeScreen(
                                notes, outstanding, drainer, facts, spanMap,
                                onOpen = { noteId = it; screen = "detail" },
                                onAssistant = { askRequest.value = null; screen = "ask" },
                                onSpeak = { screen = "voice" }, onWrite = { screen = "write" }, onPhoto = { capture = true },
                                onAllNotes = { screen = "notes" }, onLedger = { screen = "ledger" },
                                onMenu = buildMap {
                                    put("To-dos and activity") { screen = "actions" }
                                    if (reflectOn) put("Reflect across weeks") { screen = "reflect" }
                                    put("What left this phone") { screen = "ledger" }
                                    put("Load Maya's demo memory") { scope.launch { DemoMemoryLoader.load(applicationContext, graph) } }
                                    put("Model lab") { screen = "lab" }
                                },
                                brief = {
                                    // Daily brief (R27): deterministic, from the context graph; refreshed when notes or facts change.
                                    val briefer = remember { app.brain2.genui.Brief(graph, applicationContext) }
                                    var msgs by remember { mutableStateOf<List<String>>(emptyList()) }
                                    var version by remember { mutableStateOf(0) }
                                    androidx.compose.runtime.LaunchedEffect(notes.size, facts, version) { msgs = runCatching { briefer.messages() }.getOrDefault(emptyList()) }
                                    if (msgs.isNotEmpty()) androidx.compose.runtime.key(msgs) {
                                        app.brain2.ui.a2ui.Brain2SurfaceHost(msgs, onEvent = { e ->
                                            val c = e.context
                                            when (e.type) {
                                                "brief" -> { briefer.mark("${c["key"]}", "${c["action"]}"); version++ }
                                                "open_note" -> (c["noteId"] as? Number)?.toLong()?.let { noteId = it; screen = "detail" }
                                                "open_entity" -> scope.launch {
                                                    (c["entityId"] as? Number)?.toLong()?.let { graph.db.memory().entity(it) }?.let { en ->
                                                        askRequest.value = "Who is ${en.canonicalName}?"; screen = "ask"
                                                    }
                                                }
                                            }
                                        })
                                    }
                                },
                            )
                        }
                    }
                    }
                    if (tabbed) app.brain2.ui.Brain2NavBar(screen, onTab = { t -> screen = t }, onAssistant = { askRequest.value = null; screen = "ask" })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutomation(AppGraph.get(this))
    }

    private fun handleAutomation(graph: AppGraph) {
        val note = intent.getStringExtra("note")
        val date = intent.getStringExtra("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        val seed = intent.getBooleanExtra("seed", false)
        intent.getStringExtra("ask")?.let { askRequest.value = it }
        intent.getStringExtra("photo")?.let { path ->
            val src = java.io.File(getExternalFilesDir(null), path)
            if (src.exists()) graph.scope.launch {
                val dst = java.io.File(java.io.File(filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.png")
                src.copyTo(dst); graph.notes.addPhotoFile(dst, LocalDate.of(2026, 10, 30))
            }
        }
        // Debug/demo: --es document <path under the app's external files dir> (a PDF or an image), saved today.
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
        if (note == null && !seed) return
        graph.scope.launch {
            if (seed) DemoMemoryLoader.load(applicationContext, graph)
            if (note != null) graph.notes.addText(note, date)
        }
    }

    companion object {
    }
}
