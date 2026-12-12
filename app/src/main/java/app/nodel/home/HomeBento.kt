package app.nodel.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.nodel.core.data.DocTitle
import app.nodel.core.data.NoteRow
import app.nodel.core.ui.CardRadius
import app.nodel.core.ui.Fur
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.pageWash
import app.nodel.core.ui.pressBounce
import app.nodel.core.ui.softCard
import app.nodel.health.HealthMath
import app.nodel.notes.NoteListRow
import app.nodel.notes.listTitle
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import app.nodel.core.ui.DisplayType
import app.nodel.core.ui.softShadow
import app.nodel.notes.timeOf

/** One open to-do as Home shows it. */
data class TodoLine(val id: Long, val text: String, val due: String?, val late: Boolean)

/** One thing on today's agenda: a to-do with a time, or an appointment found in a document. */
data class AgendaItem(val time: String, val title: String, val todoId: Long? = null, val noteId: Long? = null, val late: Boolean = false)

/** Everything the Home tiles show, computed from the database by the caller. */
data class HomeSummary(
    val todos: List<TodoLine> = emptyList(), val openTodos: Int = 0, val dueToday: Int = 0,
    val notes: Int = 0, val recent: List<Pair<NoteRow, DocTitle?>> = emptyList(),
    val documents: Int = 0, val nextAppointment: String? = null,
    val people: List<String> = emptyList(), val peopleCount: Int = 0,
    val health: HealthMath.Day? = null,
    /** Why there is no calorie target yet ("Add your age for a daily target"). */
    val healthHint: String? = null,
    /** Due today (and overdue), then appointments in the next few days, in time order. */
    val agenda: List<AgendaItem> = emptyList(),
    /** The next thing after that, shown when nothing is due today. */
    val nextUp: AgendaItem? = null,
    /** Coming up: overdue and dated to-dos, this week's appointments from documents, then undated to-dos. */
    val upcoming: List<AgendaItem> = emptyList(),
)

/** The daily move goal for the third ring: active kcal (no profile field yet, so a common everyday target). */
const val MOVE_GOAL_KCAL = 300

/**
 * Home: a greeting by name, then one hero, voice mode with Nodel's live mascot (it waves, and answers a tap, a long press
 * or a swipe), three things to do (Ask, Scan, Note), what Nodel suggests, what's coming up, the latest notes as rows, and
 * last the places to go (Health, Notes, Documents, Memory, Map). Only the parts the user picked show (onboarding or You).
 */
@Composable
fun HomeScreen(summary: HomeSummary, factCount: Int, outstanding: Int, onTell: (String) -> Unit, onListen: () -> Unit, photos: PhotoTaker, onPage: (String) -> Unit,
               onOpenNote: (Long) -> Unit, onToggleTodo: (Long) -> Unit, interests: Set<String>? = null, onType: () -> Unit = { onPage("ask") },
               brief: @Composable () -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val name = remember { app.nodel.memory.MemoryPrefs.yourName(ctx)?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() } }
    val gap = 12.dp
    // What the user picked Nodel for in onboarding (or You); null means they never picked: everything shows.
    fun wants(part: String) = interests == null || part in interests
    LazyColumn(Modifier.fillMaxSize().pageWash(t).statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
        item { HomeHeader(name) { onPage("settings") } }
        item { Greeting(name) }
        item { Spacer(Modifier.height(20.dp)); VoiceHero(onListen) }
        item { Spacer(Modifier.height(gap)); QuickActions(onAsk = onType, onScan = photos.camera, onNote = { onPage("write") }) }
        if (outstanding > 0) item {
            Text("Organising $outstanding ${if (outstanding == 1) "note" else "notes"} on this phone…", style = MaterialTheme.typography.bodySmall,
                color = t.muted, modifier = Modifier.padding(start = 4.dp, top = 10.dp))
        }
        // Nodel brings things to you: what's due, what a document says is coming, a meal not logged yet. One tap each.
        item { brief() }
        // What's ahead (to-dos and appointments); ticks work here. What's due always shows when there is something.
        if (wants("todos") || summary.upcoming.isNotEmpty()) item { Spacer(Modifier.height(gap)); ComingUp(summary, onToggleTodo, onOpenNote) { onPage("actions") } }
        if (summary.recent.isNotEmpty()) item { Recent(summary.recent, onOpenNote) { onPage("notes") } }
        if (wants("health")) item { Spacer(Modifier.height(gap + 6.dp)); HealthTile(summary.health, summary.healthHint) { onPage("health") } }
        val tiles = buildList<@Composable (Modifier) -> Unit> {
            add { m ->
                Tile(m, { onPage("notes") }) {
                    TileHead(Icons.AutoMirrored.Outlined.Notes, t.link, "Notes")
                    Big("${summary.notes}")
                    Small("Written, said and snapped", 2)
                }
            }
            if (wants("documents")) add { m ->
                Tile(m, { onPage("documents") }) {
                    TileHead(Icons.Outlined.Description, t.mint, "Documents")
                    Big("${summary.documents}")
                    Small("Receipts, bills, letters and tickets", 2)
                }
            }
            add { m ->
                Tile(m, { onPage("memory") }) {
                    TileHead(Icons.Outlined.Hub, t.violet, "Memory")
                    Faces(summary.people, summary.peopleCount)
                    Small(if (summary.peopleCount > 0) "${summary.peopleCount} people, and how they connect" else "Who's who, and how they connect", 2)
                }
            }
            if (wants("places")) add { m ->
                Tile(m, { onPage("map") }) {
                    TileHead(Icons.Outlined.Map, t.ok, "Map")
                    Small("Your places and what's near you, offline", 3)
                }
            }
        }
        // Two to a row; an odd one out takes the row.
        tiles.chunked(2).forEach { row ->
            item {
                Spacer(Modifier.height(gap))
                if (row.size == 2) BentoRow(gap, row[0], row[1]) else row[0](Modifier.fillMaxWidth())
            }
        }
    }
}

// ---------------------------------------------------------------- the top of Home

/** Nodel's head and name, and the user's initial, which opens You. */
@Composable
private fun HomeHeader(name: String?, onYou: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        MascotHead(32.dp)
        Spacer(Modifier.width(10.dp))
        Text("Nodel", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Box(Modifier.size(44.dp).softShadow(CircleShape, 8.dp).clip(CircleShape).background(t.card)
            .clickable(role = Role.Button, onClickLabel = "You", onClick = onYou), contentAlignment = Alignment.Center) {
            if (name != null) Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleSmall)
            else Icon(Icons.Outlined.Person, "You", tint = t.text, modifier = Modifier.size(20.dp))
        }
    }
}

/** "Hey Maya, / what's on your mind?": the one large line on Home, in two tones. */
@Composable
private fun Greeting(name: String?) {
    val t = LocalTokens.current
    Column(Modifier.padding(top = 22.dp, start = 2.dp).semantics(mergeDescendants = true) { heading() }) {
        Text(if (name != null) "Hey $name," else "Hey there,", style = DisplayType, color = t.text)
        Text("what's on your mind?", style = DisplayType, color = t.faint)
    }
}

/**
 * The hero: voice mode, with Nodel's mascot alive in a porthole of dots that runs off the card's edge. The mascot waves
 * when Home opens and answers a tap, a long press or a swipe ([app.nodel.live.MascotStage]); "Start talking" opens voice
 * mode.
 */
@Composable
private fun VoiceHero(onListen: () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.fillMaxWidth().height(212.dp).softCard(t)) {
        Box(Modifier.align(Alignment.CenterEnd).offset(x = 58.dp).size(226.dp), contentAlignment = Alignment.Center) {
            DotRing(Modifier.matchParentSize())
            Box(Modifier.size(152.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(Fur.sky.copy(alpha = 0.22f), t.card.copy(alpha = 0f))))
                .border(1.dp, t.line, CircleShape))
            app.nodel.live.MascotStage(app.nodel.live.MascotMood.IDLE, { 0f }, Modifier.offset(x = (-8).dp).size(120.dp, 146.dp), greet = true)
        }
        Column(Modifier.fillMaxHeight().padding(start = 20.dp, top = 20.dp, bottom = 18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(t.ok))
                    Spacer(Modifier.width(6.dp))
                    Text("Voice mode", style = MaterialTheme.typography.labelMedium, color = t.muted)
                }
                Spacer(Modifier.height(8.dp))
                Text("Talk it out,\nNodel listens.", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(4.dp))
                Text("Private, on this phone", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
            Row(Modifier.pressBounce().clip(RoundedCornerShape(50)).background(t.ink)
                .clickable(role = Role.Button, onClickLabel = "Start talking", onClick = onListen)
                .padding(start = 6.dp, end = 18.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Mic, null, tint = t.ink, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text("Start talking", style = MaterialTheme.typography.labelLarge, color = t.inkLabel)
            }
        }
    }
}

/** The porthole round the mascot: a thin circle, a ring of soft dots, and four in the mascot's colours. */
@Composable
private fun DotRing(modifier: Modifier) {
    val t = LocalTokens.current
    Canvas(modifier) {
        val c = center
        val outer = size.minDimension / 2f - 4.dp.toPx()
        drawCircle(t.line, radius = outer - 20.dp.toPx(), center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        val n = 44
        for (i in 0 until n) {
            val a = 2 * Math.PI * i / n
            drawCircle(t.faint.copy(alpha = 0.35f), radius = 1.4.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(c.x + outer * kotlin.math.cos(a).toFloat(), c.y + outer * kotlin.math.sin(a).toFloat()))
        }
        listOf(Fur.sky to -0.5, Fur.pink to 2.3, Fur.mint to 3.6, Fur.amber to 1.0).forEach { (col, a) ->
            drawCircle(col.copy(alpha = 0.8f), radius = 3.2.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(c.x + outer * kotlin.math.cos(a).toFloat(), c.y + outer * kotlin.math.sin(a).toFloat()))
        }
    }
}

/** Three things to do from Home, each saying what it does: ask in words, scan a page or a photo, write a note. */
@Composable
private fun QuickActions(onAsk: () -> Unit, onScan: () -> Unit, onNote: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        QuickAction(Modifier.weight(1f).fillMaxHeight(), Icons.Outlined.ChatBubbleOutline, "Ask", "Type anything", onAsk)
        QuickAction(Modifier.weight(1f).fillMaxHeight(), Icons.Outlined.DocumentScanner, "Scan", "A page or photo", onScan)
        QuickAction(Modifier.weight(1f).fillMaxHeight(), Icons.Outlined.EditNote, "Note", "Write it down", onNote)
    }
}

@Composable
private fun QuickAction(modifier: Modifier, icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Column(modifier.pressBounce().softCard(t).clickable(role = Role.Button, onClick = onClick).padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(t.fill), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = t.text, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Outlined.NorthEast, null, tint = t.faint, modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- recent

/** The latest notes as rows, each on its own: what kind it is, when, and an arrow to open it. */
@Composable
private fun Recent(recent: List<Pair<NoteRow, DocTitle?>>, onOpenNote: (Long) -> Unit, onAll: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Recent", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onAll).padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("See all", style = MaterialTheme.typography.labelLarge, color = t.muted)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = t.muted, modifier = Modifier.size(16.dp))
            }
        }
        recent.forEach { (n, d) -> RecentRow(n, d) { onOpenNote(n.id) } }
    }
}

@Composable
private fun RecentRow(n: NoteRow, doc: DocTitle?, onClick: () -> Unit) {
    val t = LocalTokens.current
    val title = listTitle(n, doc).first
    val (icon, kind, dot) = when {
        doc != null || n.kind == app.nodel.core.data.Note.Kind.DOCUMENT -> Triple(Icons.Outlined.Description, "Document", t.amber)
        n.kind == app.nodel.core.data.Note.Kind.PHOTO -> Triple(Icons.Outlined.PhotoCamera, "Photo", t.amber)
        n.kind == app.nodel.core.data.Note.Kind.VOICE -> Triple(Icons.Outlined.Mic, "Voice note", t.mint)
        else -> Triple(Icons.AutoMirrored.Outlined.Notes, "Note", t.link)
    }
    Row(Modifier.fillMaxWidth().pressBounce().clip(CardRadius).background(t.card).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(t.fill), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = t.text, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(6.dp))
                Text("$kind · ${whenWritten(n)}", style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 1)
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = t.text, modifier = Modifier.size(18.dp))
    }
}

// When a note was written, as a person says it: "9:44 am" today, "Yesterday", else "Fri 11 Dec".
private fun whenWritten(n: NoteRow): String {
    val at = java.time.Instant.ofEpochMilli(n.createdAt).atZone(java.time.ZoneId.systemDefault())
    val today = LocalDate.now()
    return when (at.toLocalDate()) {
        today -> timeOf(n)
        today.minusDays(1) -> "Yesterday"
        else -> at.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
    }
}

// ---------------------------------------------------------------- tiles

/** Two tiles side by side at the same height. */
@Composable
private fun BentoRow(gap: Dp, left: @Composable (Modifier) -> Unit, right: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
        left(Modifier.weight(1f).fillMaxHeight()); right(Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun Tile(modifier: Modifier, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalTokens.current
    // The same white card and soft shadow as the rest of Home, so a tile stands clear of the tinted page behind it.
    // Its colour is in its icon; a tint on the card itself only blurred it into the background.
    Column(modifier.pressBounce().softCard(t).clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun TileHead(icon: ImageVector, tint: Color, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable private fun Big(s: String) = Text(s, style = MaterialTheme.typography.headlineSmall)
@Composable private fun Small(s: String, lines: Int) =
    Text(s, style = MaterialTheme.typography.bodySmall, color = LocalTokens.current.muted, maxLines = lines, overflow = TextOverflow.Ellipsis)


/** A to-do's circle: tapped, it fills green with a tick and springs, then the to-do goes (the change you just made, shown). */
@Composable
private fun TickCircle(late: Boolean, onDone: () -> Unit) {
    val t = LocalTokens.current
    var ticked by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (ticked) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 500f), label = "tick")
    LaunchedEffect(ticked) { if (ticked) { kotlinx.coroutines.delay(450); onDone() } }
    Box(Modifier.size(24.dp).clip(CircleShape).border(2.dp, if (ticked) t.mint else if (late) t.danger else t.fill2, CircleShape)
        .clickable(role = Role.Button, enabled = !ticked, onClickLabel = "Mark done") { ticked = true }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(t.mint), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(15.dp))
        }
    }
}

/** When Nodel has nothing to suggest: one quiet line, so the section doesn't just vanish. */
@Composable
fun CaughtUp() {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(t.ok.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Check, null, tint = t.ok, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text("You're all caught up.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
    }
}

/**
 * Coming up: to-dos (overdue first, then by date, then undated) and appointments found in documents this week, in one
 * list. Ticks work here; an appointment opens its document. Four at most; the rest is on the To-dos page.
 */
@Composable
private fun ComingUp(s: HomeSummary, onToggle: (Long) -> Unit, onOpenNote: (Long) -> Unit, onOpen: () -> Unit) {
    val t = LocalTokens.current
    val rows = s.upcoming.take(4)
    Column(Modifier.fillMaxWidth().pressBounce().softCard(t).clickable(role = Role.Button, onClickLabel = "Open to-dos", onClick = onOpen).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TileHead(Icons.Outlined.TaskAlt, t.amber, "Coming up")
            Spacer(Modifier.weight(1f))
            Text(if (s.openTodos == 0) "See all" else "${s.openTodos} ${if (s.openTodos == 1) "to-do" else "to-dos"}", style = MaterialTheme.typography.labelMedium, color = t.link)
        }
        if (rows.isEmpty()) Text("Nothing coming up. Tell Nodel what you need to do, and when.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
        rows.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = if (a.noteId != null) Modifier.clickable(role = Role.Button) { onOpenNote(a.noteId) } else Modifier) {
                if (a.todoId != null) TickCircle(a.late) { onToggle(a.todoId) }
                else Box(Modifier.size(24.dp).clip(CircleShape).background(t.link.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.CalendarMonth, null, tint = t.link, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(a.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (a.time.isNotEmpty()) {
                    Spacer(Modifier.width(10.dp))
                    Text(a.time, style = MaterialTheme.typography.labelMedium, color = if (a.late) t.danger else t.muted, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        maxLines = 1, modifier = Modifier.widthIn(max = 124.dp))
                }
            }
        }
        if (s.upcoming.size > 4) Text("+${s.upcoming.size - 4} more", style = MaterialTheme.typography.labelSmall, color = t.muted)
    }
}

/** Three concentric rings, outside in: eaten vs target, steps vs goal, movement vs the move goal. */
@Composable
private fun HealthTile(d: HealthMath.Day?, hint: String?, onClick: () -> Unit) {
    val t = LocalTokens.current
    val day = d ?: HealthMath.Day(LocalDate.now(), 0, 0, 0, 0.0, 0.0, 0.0, 0.0, null, null, 0, 0, 8000)
    // Nothing logged yet today: one slim row, not three empty rings and zeros.
    if (day.eaten == 0 && day.steps == 0 && day.active == 0) {
        Row(Modifier.fillMaxWidth().pressBounce().softCard(t).clickable(role = Role.Button, onClickLabel = "Open Health", onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            TileHead(Icons.Outlined.FavoriteBorder, t.danger, "Health today")
            Spacer(Modifier.weight(1f))
            Text("Nothing logged yet", style = MaterialTheme.typography.bodySmall, color = t.muted)
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = t.muted, modifier = Modifier.size(16.dp))
        }
        return
    }
    val eat = Ring(t.mint, day.target?.let { day.eaten.toFloat() / it } ?: 0f)
    val steps = Ring(t.link, day.steps.toFloat() / day.stepGoal)
    val move = Ring(t.amber, day.active.toFloat() / MOVE_GOAL_KCAL)
    Row(Modifier.fillMaxWidth().pressBounce().softCard(t).clickable(role = Role.Button, onClickLabel = "Open Health", onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Rings(listOf(eat, steps, move), 104.dp)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TileHead(Icons.Outlined.FavoriteBorder, t.danger, "Health today")
            Legend(t.mint, "Eaten", "%,d".format(day.eaten) + (day.target?.let { " / %,d kcal".format(it) } ?: " kcal"))
            if (day.target == null && hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = t.muted, modifier = Modifier.padding(start = 18.dp))
            Legend(t.link, "Steps", "%,d / %,d".format(day.steps, day.stepGoal))
            Legend(t.amber, "Moving", "%,d / %,d kcal".format(day.active, MOVE_GOAL_KCAL))
        }
    }
}

private data class Ring(val color: Color, val frac: Float)

@Composable
private fun Rings(rings: List<Ring>, size: Dp) {
    // The one moment of motion on opening: the rings sweep round to today's values.
    val grow = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, androidx.compose.animation.core.tween(1100, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    Canvas(Modifier.size(size)) {
        val stroke = this.size.minDimension * 0.105f
        rings.forEachIndexed { i, r ->
            val inset = stroke / 2 + i * (stroke + stroke * 0.22f)
            val arc = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            drawArc(r.color.copy(alpha = 0.16f), -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
            val sweep = 360f * r.frac.coerceIn(0f, 1f) * grow.value
            if (sweep > 0f) drawArc(r.color, -90f, sweep.coerceAtLeast(4f * grow.value), false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun Legend(color: Color, label: String, value: String) {
    val t = LocalTokens.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(8.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = t.muted)
            Text(value, style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** Overlapping initial discs for the people Nodel knows best. */
@Composable
private fun Faces(names: List<String>, total: Int) {
    val t = LocalTokens.current
    val colors = listOf(t.link, t.violet, t.mint, t.amber)
    Row(verticalAlignment = Alignment.CenterVertically) {
        names.take(4).forEachIndexed { i, n ->
            Box(Modifier.offset(x = (-8 * i).dp).size(34.dp).clip(CircleShape).background(t.card).padding(2.dp).clip(CircleShape).background(colors[i % colors.size]),
                contentAlignment = Alignment.Center) {
                Text(n.take(1).uppercase(), style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
        }
        if (names.isEmpty()) Text("No one yet", style = MaterialTheme.typography.bodySmall, color = t.muted)
    }
}
