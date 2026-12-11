package app.nodel.launcher

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.nodel.AppGraph
import app.nodel.MainActivity
import app.nodel.capture.Everywhere
import app.nodel.chat.Attach
import app.nodel.core.ui.NodelTheme
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.softCard
import app.nodel.health.HealthMath
import app.nodel.home.Mascot
import app.nodel.home.TellBox
import app.nodel.home.rememberPhotoTaker
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Nodel Home: Nodel as the phone's home screen. The box searches your apps as you type and sends anything else to Nodel;
 * below it, what Nodel suggests today and a glance at to-dos, food and what's next; at the bottom, your dock and every
 * app. Offered to Android as a home app only after the user turns it on in You (an alias, disabled by default), and
 * Android asks them to choose it.
 */
class HomeActivity : ComponentActivity() {
    /** Bumped when Home is pressed while Nodel Home is already showing: close the drawer, clear the box. */
    private val resets = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val graph = AppGraph.get(this)
        val apps = Apps(this)
        setContent {
            NodelTheme {
                NodelHome(graph, apps, resets.intValue, isDefault = isDefaultHome(), onLeave = { finish() }) { extras ->
                    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(app.nodel.InternalIntent.EXTRA, app.nodel.InternalIntent.token).apply(extras))
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        resets.intValue++
    }

    private fun isDefaultHome(): Boolean = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
        PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
}

@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun NodelHome(graph: AppGraph, apps: Apps, reset: Int, isDefault: Boolean, onLeave: () -> Unit, launch: (Intent.() -> Unit) -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf(AppCache.apps) }
    var dockVersion by remember { mutableIntStateOf(0) }
    var drawer by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var boxKey by remember { mutableIntStateOf(0) }
    var resumes by remember { mutableIntStateOf(0) }
    // Apps are reloaded each time Home comes back (something may have been installed or removed).
    val lifecycle = LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) { resumes++; scope.launch { all = apps.load(); AppCache.apps = all } } }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(reset) { if (reset > 0) { drawer = false; query = ""; boxKey++ } }
    BackHandler(enabled = drawer || query.isNotEmpty() || !isDefault) {
        when { drawer -> drawer = false; query.isNotEmpty() -> { query = ""; boxKey++ }; else -> onLeave() }
    }
    val dock = remember(all, dockVersion) { apps.dock(all) }
    val photos = rememberPhotoTaker(
        onPhoto = { f -> launch { putExtra("attach", f.absolutePath) } },
        onFile = { u, m -> launch { putExtra("attach_uri", u.toString()); putExtra("attach_mime", m); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) } })

    Box(Modifier.fillMaxSize().background(t.canvas.copy(alpha = 0.92f))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Header { launch { } } }
                item {
                    key(boxKey) {
                        TellBox(hint = "Type an app's name to open it, or tell Nodel anything.", onSend = { s -> query = ""; boxKey++; launch { putExtra("say", s) } },
                            onListen = { launch { putExtra(Everywhere.EXTRA, Everywhere.LISTEN) } }, photos = photos, onDraftChange = { query = it })
                    }
                }
                if (query.isNotBlank()) {
                    item { AppResults(Apps.search(all, query) { it.label }, query, onOpen = { a -> query = ""; boxKey++; apps.open(a) },
                        onAsk = { val s = query; query = ""; boxKey++; launch { putExtra("say", s) } }) }
                } else {
                    item { Suggestions(graph, ctx, resumes, launch, onCamera = { photos.camera() }) }
                    item { Glance(graph) { page -> launch { putExtra("open", page) } } }
                }
            }
            // While typing, the keyboard needs the room: results matter more than the dock.
            if (!WindowInsets.isImeVisible) Dock(dock, onOpen = { apps.open(it) }, onAllApps = { drawer = true })
        }
        AnimatedVisibility(drawer, enter = slideInVertically { it / 3 } + fadeIn(), exit = slideOutVertically { it / 3 } + fadeOut()) {
            Drawer(all, apps, onClose = { drawer = false }, onOpen = { apps.open(it); drawer = false }, onDockChanged = { dockVersion++ })
        }
    }
}

/** The app list survives the activity being recreated, so Home never flashes empty. */
private object AppCache { var apps: List<App> = emptyList() }

@Composable
private fun Header(onNodel: () -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    // The phone's own 12- or 24-hour setting, like the status bar.
    val clock = remember { if (android.text.format.DateFormat.is24HourFormat(ctx)) "H:mm" else "h:mm" }
    val now by produceState(LocalDateTime.now()) { while (true) { delay((60 - LocalTime.now().second) * 1000L); value = LocalDateTime.now() } }
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(now.format(DateTimeFormatter.ofPattern(clock, Locale.UK)), style = MaterialTheme.typography.displayLarge)
            Text(now.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)), style = MaterialTheme.typography.titleMedium, color = t.muted)
        }
        // The full Nodel app: notes, health, memory.
        Column(Modifier.clip(RoundedCornerShape(28.dp)).clickable(onClickLabel = "Open Nodel", onClick = onNodel).padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Mascot(56.dp)
            Text("Open Nodel", style = MaterialTheme.typography.labelSmall, color = t.muted)
        }
    }
}

/** What Nodel suggests today: the same brief as Nodel's own Home, one tap each. */
@Composable
private fun Suggestions(graph: AppGraph, ctx: android.content.Context, resumes: Int, launch: (Intent.() -> Unit) -> Unit, onCamera: () -> Unit) {
    val briefer = remember { app.nodel.genui.Brief(graph, ctx) }
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    // Rebuilt each time Home comes back: something may have been confirmed in Nodel meanwhile.
    var loaded by remember { mutableStateOf(false) }
    val msgs by produceState(emptyList<String>(), version, resumes) { value = runCatching { briefer.messages() }.getOrDefault(emptyList()); loaded = true }
    if (msgs.isEmpty()) { if (loaded) app.nodel.home.CaughtUp(); return }
    key(msgs) {
        app.nodel.genui.NodelSurfaceHost(msgs, onEvent = { e ->
            val c = e.context
            when (e.type) {
                "brief" -> { briefer.mark("${c["key"]}", "${c["action"]}"); version++ }
                // Same, Different, Not sure on a "maybe the same" question.
                "brief_same" -> scope.launch { briefer.answerSame("${c["key"]}", "${c["answer"]}"); version++ }
                "brief_still" -> scope.launch { briefer.answerStill("${c["key"]}", "${c["answer"]}"); version++ }
                // Done, Not yet, Drop it on a check-in's question: kept as from its notification.
                "brief_answer" -> scope.launch {
                    app.nodel.agent.loop.Loop.answerOnHome(ctx, graph.db.outcomes(), "${c["key"]}".removePrefix("question:"), "${c["answer"]}")
                    version++
                }
                "brief_act" -> {
                    val act = "${c["act"]}"; val key = "${c["key"]}"
                    // "Put back" on the memory tidy's documents kept twice.
                    if (act.startsWith("restore:")) scope.launch { briefer.putBack(key, act); version++ }
                    else {
                        if (!app.nodel.chat.Attach.waitsForConfirm(act)) { briefer.mark(key, "later"); version++ }
                        if (act == "camera") onCamera() else launch { putExtra("nodel_act", act); putExtra("nodel_title", "${c["title"]}"); putExtra("nodel_key", key) }
                    }
                }
                "open_note" -> (c["noteId"] as? Number)?.toLong()?.let { id -> launch { putExtra("open", "note:$id") } }
                "open_entity" -> (c["entityId"] as? Number)?.toLong()?.let { id -> launch { putExtra("open", "entity:$id") } }
            }
        })
    }
}

/** To-dos, food today and what's next, each opening its page in Nodel. */
@Composable
private fun Glance(graph: AppGraph, onPage: (String) -> Unit) {
    val t = LocalTokens.current
    val today = remember { LocalDate.now() }
    val actions by graph.db.actions().observeAll().collectAsState(initial = emptyList())
    val prof by graph.db.health().observeProfile().collectAsState(initial = null)
    val meals by graph.db.health().observeFoodOn(today.toString()).collectAsState(initial = emptyList())
    val act by graph.db.health().observeActivity(today.toString()).collectAsState(initial = null)
    val docs by graph.db.docs().observeDocuments().collectAsState(initial = emptyList())
    val open = actions.filter { it.status != "done" }
    val now = LocalDateTime.now()
    val due = open.count { a -> a.dueAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }?.toLocalDate()?.let { !it.isAfter(today) } == true }
    val day = HealthMath.day(today, prof, meals, act)
    val next = docs.mapNotNull { d -> d.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }?.takeIf { it.isAfter(now) }?.let { it to (d.appointmentWhat ?: d.title ?: "Appointment") } }
        .minByOrNull { it.first }
    // Short enough for a third of the screen: the day on top, the time and what it is underneath.
    val day0 = { d: LocalDateTime -> when (d.toLocalDate()) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> d.format(DateTimeFormatter.ofPattern("EEE d", Locale.UK)) } }
    val time = { d: LocalDateTime -> d.format(DateTimeFormatter.ofPattern("h:mm a", Locale.UK)).lowercase() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GlanceTile(Modifier.weight(1f), Icons.Outlined.TaskAlt, t.link, if (due > 0) "$due due" else "${open.size}", when { due > 0 -> "of ${open.size} ${if (open.size == 1) "to-do" else "to-dos"}"; open.size == 1 -> "to-do"; else -> "to-dos" }) { onPage("actions") }
        GlanceTile(Modifier.weight(1f), Icons.Outlined.Restaurant, t.mint, "%,d".format(day.eaten), day.target?.let { "of %,d kcal".format(it) } ?: "kcal eaten") { onPage("health") }
        GlanceTile(Modifier.weight(1f), Icons.Outlined.CalendarMonth, t.amber, next?.first?.let(day0) ?: "Nothing",
            next?.let { (at, what) -> "${time(at)} · $what" } ?: "coming up") { onPage("documents") }
    }
}

@Composable
private fun GlanceTile(modifier: Modifier, icon: ImageVector, tint: androidx.compose.ui.graphics.Color, big: String, small: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Column(modifier.softCard(t).clickable(onClick = onClick).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        }
        Text(big, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(small, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Typing in the box: matching apps first (tap to open), then "Ask Nodel" with the words. */
@Composable
private fun AppResults(found: List<App>, query: String, onOpen: (App) -> Unit, onAsk: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().softCard(t).padding(vertical = 8.dp)) {
        if (found.isNotEmpty()) {
            Text("Apps", style = MaterialTheme.typography.labelMedium, color = t.muted, modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp))
            found.take(4).forEach { a ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(a) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(a.icon, null, Modifier.size(40.dp)); Spacer(Modifier.width(14.dp))
                    Text(a.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("Open", style = MaterialTheme.typography.labelLarge, color = t.link)
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(1.dp).background(t.line))
        }
        Row(Modifier.fillMaxWidth().clickable(onClick = onAsk).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Mascot(44.dp, glow = false); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Tell Nodel", style = MaterialTheme.typography.titleSmall)
                Text("“$query”", style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Up to five pinned apps and the way to every app. Swipe up here to open the drawer too. */
@Composable
private fun Dock(dock: List<App>, onOpen: (App) -> Unit, onAllApps: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().softCard(t)
        .pointerInput(Unit) { detectVerticalDragGestures { _, dy -> if (dy < -12) onAllApps() } }
        .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        dock.forEach { a ->
            Image(a.icon, a.label, Modifier.size(50.dp).clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Open ${a.label}") { onOpen(a) })
        }
        Box(Modifier.size(50.dp).clip(CircleShape).background(t.fill).clickable(onClickLabel = "All apps", onClick = onAllApps), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Apps, "All apps", tint = t.text, modifier = Modifier.size(24.dp))
        }
    }
}

/** Every app, searchable; long-press to pin to the dock or see app info. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Drawer(all: List<App>, apps: Apps, onClose: () -> Unit, onOpen: (App) -> Unit, onDockChanged: () -> Unit) {
    val t = LocalTokens.current
    var q by remember { mutableStateOf("") }
    val shown = if (q.isBlank()) all else Apps.search(all, q, max = 100) { it.label }
    Column(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).softCard(t).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Search, null, tint = t.muted, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Text("Search ${all.size} apps", style = MaterialTheme.typography.bodyLarge, color = t.faint)
                    BasicTextField(q, { q = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text),
                        cursorBrush = SolidColor(t.link), modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.size(44.dp).clip(CircleShape).background(t.fill).clickable(onClickLabel = "Close", onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, "Close", tint = t.text)
            }
        }
        LazyVerticalGrid(GridCells.Fixed(4), Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(shown, key = { it.key }) { a ->
                var menu by remember { mutableStateOf(false) }
                Box {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).combinedClickable(onClick = { onOpen(a) }, onLongClick = { menu = true })
                        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(a.icon, null, Modifier.size(54.dp))
                        Text(a.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        val pinned = apps.inDock(all, a)
                        DropdownMenuItem(text = { Text(if (pinned) "Remove from dock" else "Add to dock") }, onClick = {
                            menu = false; apps.pin(all, a, !pinned); onDockChanged()
                        })
                        DropdownMenuItem(text = { Text("App info") }, onClick = { menu = false; apps.info(a) })
                    }
                }
            }
        }
    }
}
