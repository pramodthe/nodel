package app.brain2.home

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
import app.brain2.core.data.DocTitle
import app.brain2.core.data.NoteRow
import app.brain2.core.ui.CardRadius
import app.brain2.core.ui.Fur
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.pageWash
import app.brain2.core.ui.pressBounce
import app.brain2.core.ui.softCard
import app.brain2.health.HealthMath
import app.brain2.notes.NoteListRow
import app.brain2.notes.listTitle
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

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
 * Home as a bento grid: white tiles of different sizes, each a live view of one area that opens its page. Health leads
 * with three rings (eat, steps, move); to-dos can be ticked off in place; the rest summarise and link.
 */
@Composable
fun HomeScreen(summary: HomeSummary, factCount: Int, outstanding: Int, onTell: (String) -> Unit, onListen: () -> Unit, photos: PhotoTaker, onPage: (String) -> Unit,
               onOpenNote: (Long) -> Unit, onToggleTodo: (Long) -> Unit, brief: @Composable () -> Unit) {
    val t = LocalTokens.current
    val now = LocalTime.now()
    val greet = when { now.hour < 12 -> "Good morning"; now.hour < 18 -> "Good afternoon"; else -> "Good evening" }
    val gap = 12.dp
    LazyColumn(Modifier.fillMaxSize().pageWash(t, Fur.home).statusBarsPadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(greet, style = MaterialTheme.typography.bodyMedium, color = t.muted)
                    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                }
            }
        }
        // Who Brain2 is, in one line. One tap opens Ask, the same place the Ask button goes. No text box, mic or camera
        // here: typing, speaking and photos all live in Ask, so Home has one way in, not four.
        item {
            Spacer(Modifier.height(16.dp))
            Brain2Intro(
                status = if (outstanding > 0) "Organising $outstanding ${if (outstanding == 1) "note" else "notes"} on this phone…"
                    else if (factCount > 0) "$factCount memories, all on this phone" else "Everything stays on this phone",
                onAsk = { onPage("ask") })
        }
        // Brain2 brings things to you: what's due, what a document says is coming, a meal not logged yet. One tap each.
        item { brief() }
        // One list of what's ahead (to-dos and appointments), ticks work here; then health; then the places to go.
        item { Spacer(Modifier.height(gap)); ComingUp(summary, onToggleTodo, onOpenNote) { onPage("actions") } }
        item { Spacer(Modifier.height(gap)); HealthTile(summary.health, summary.healthHint) { onPage("health") } }
        item {
            Spacer(Modifier.height(gap))
            BentoRow(gap, { m ->
                Tile(m, { onPage("notes") }) {
                    TileHead(Icons.AutoMirrored.Outlined.Notes, t.link, "Notes")
                    Big("${summary.notes}")
                    summary.recent.firstOrNull()?.let { (n, d) -> Small("Latest: ${listTitle(n, d).first}", 2) }
                }
            }, { m ->
                Tile(m, { onPage("documents") }) {
                    TileHead(Icons.Outlined.Description, t.mint, "Documents")
                    Big("${summary.documents}")
                    Small("Receipts, bills, letters and tickets", 2)
                }
            })
        }
        item {
            Spacer(Modifier.height(gap))
            BentoRow(gap, { m ->
                Tile(m, { onPage("memory") }) {
                    TileHead(Icons.Outlined.Hub, t.violet, "Memory")
                    Faces(summary.people, summary.peopleCount)
                    Small(if (summary.peopleCount > 0) "${summary.peopleCount} people, and how they connect" else "Who's who, and how they connect", 2)
                }
            }, { m ->
                Tile(m, { onPage("ledger") }) {
                    TileHead(Icons.Outlined.Lock, t.ok, "Privacy")
                    Small("See everything that left this phone", 3)
                }
            })
        }
        if (summary.recent.isNotEmpty()) item {
            Spacer(Modifier.height(gap))
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent notes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text("All notes", style = MaterialTheme.typography.labelLarge, color = t.link,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { onPage("notes") }.padding(horizontal = 10.dp, vertical = 14.dp))
                }
                // In a card like every other list (and like the Notes page), not loose on the page.
                Column(Modifier.fillMaxWidth().softCard(t).padding(vertical = 4.dp)) {
                    summary.recent.forEachIndexed { i, (n, d) ->
                        NoteListRow(n, d) { onOpenNote(n.id) }
                        if (i < summary.recent.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 74.dp).height(1.dp).background(t.line))
                    }
                }
            }
        }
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

/** Home's top: the mascot and what Brain2 does, on the dark glowing card. Tapping it opens Ask; it holds no controls of its own. */
@Composable
private fun Brain2Intro(status: String, onAsk: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().pressBounce().shadow(22.dp, CardRadius, ambientColor = Color(0x333D6BFF), spotColor = Color(0x448B5CF6))
        .clip(CardRadius).background(t.ink).drawBehind {
            drawRect(Brush.radialGradient(listOf(Fur.violet.copy(alpha = 0.55f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(40.dp.toPx(), 40.dp.toPx()), radius = 160.dp.toPx()))
            drawRect(Brush.radialGradient(listOf(Fur.blue.copy(alpha = 0.45f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width, size.height), radius = 190.dp.toPx()))
            drawRect(Brush.radialGradient(listOf(Fur.pink.copy(alpha = 0.22f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width * 0.62f, 0f), radius = 120.dp.toPx()))
        }.clickable(role = Role.Button, onClickLabel = "Ask Brain2", onClick = onAsk).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mascot(64.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Brain2 remembers for you", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text("Write or say anything. Brain2 organises it and finds it again when you ask.", style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.78f))
            }
        }
        Text(status, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f))
    }
}

/** When Brain2 has nothing to suggest: one quiet line, so the section doesn't just vanish. */
@Composable
fun CaughtUp() {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(t.ok.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Check, null, tint = t.ok, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text("All caught up. Brain2 will suggest things here when something's due.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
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
        if (rows.isEmpty()) Text("Nothing coming up. Tell Brain2 what you need to do, and when.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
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
    val eat = Ring(t.mint, day.target?.let { day.eaten.toFloat() / it } ?: 0f)
    val steps = Ring(t.link, day.steps.toFloat() / day.stepGoal)
    val move = Ring(t.amber, day.active.toFloat() / MOVE_GOAL_KCAL)
    Row(Modifier.fillMaxWidth().pressBounce().softCard(t).clickable(role = Role.Button, onClickLabel = "Open Health", onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Rings(listOf(eat, steps, move), 124.dp)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TileHead(Icons.Outlined.FavoriteBorder, t.danger, "Health today")
            Legend(t.mint, "Eaten", "%,d".format(day.eaten) + (day.target?.let { " / %,d kcal".format(it) } ?: " kcal"))
            if (day.target == null && hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = t.link, modifier = Modifier.padding(start = 18.dp))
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

/** Overlapping initial discs for the people Brain2 knows best. */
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
