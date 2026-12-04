package app.brain2.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.brain2.AppGraph
import app.brain2.core.data.ActionItem
import app.brain2.core.data.AuditLog
import app.brain2.core.ui.EditSheet
import app.brain2.core.ui.Fur
import app.brain2.core.ui.GroupTitle
import app.brain2.core.ui.ListGroup
import app.brain2.core.ui.ListRow
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.PageHeader
import app.brain2.core.ui.pageWash
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * To-dos: what's overdue, today, coming up and undated, each with a round tick; done items below; then what Brain2 did
 * for you (reminders it set, phone actions), each with Undo where possible.
 */
@Composable
fun ActionsScreen(graph: AppGraph, onOpenNote: (Long) -> Unit = {}, onBack: () -> Unit) {
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    val actions by graph.db.actions().observeAll().collectAsState(initial = emptyList())
    val audit by graph.db.audit().observe().collectAsState(initial = emptyList())
    var draft by remember { mutableStateOf("") }
    var showDone by remember { mutableStateOf(false) }
    var showActivity by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ActionItem?>(null) }
    val now = LocalDateTime.now()
    val today = LocalDate.now()
    fun due(a: ActionItem) = a.dueAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
    val open = actions.filter { it.status != "done" }
    val overdue = open.filter { due(it)?.isBefore(now) == true && due(it)!!.toLocalDate().isBefore(today) }
    val todays = open.filter { due(it)?.toLocalDate() == today }
    val upcoming = open.filter { due(it)?.toLocalDate()?.isAfter(today) == true }.sortedBy { due(it) }
    val anytime = open.filter { due(it) == null }
    val done = actions.filter { it.status == "done" }
    // Appointments Brain2 read from documents, for the week ahead: the same ones Home lists under "Coming up", so the
    // two pages agree. Each opens its document.
    val docs by graph.db.docs().observeDocuments().collectAsState(initial = emptyList())
    val appts = docs.mapNotNull { d -> d.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        ?.takeIf { it.isAfter(now) && !it.toLocalDate().isAfter(today.plusDays(7)) }?.let { it to d } }.sortedBy { it.first }

    fun toggle(a: ActionItem) = scope.launch {
        val nowDone = a.status != "done"
        graph.db.actions().update(a.copy(status = if (nowDone) "done" else "open"))
        if (nowDone) graph.reminders.cancel(a.id) else graph.reminders.schedule(a)
    }
    fun add() {
        val text = draft.trim(); if (text.isEmpty()) return
        draft = ""
        scope.launch { graph.db.actions().insert(ActionItem(text = text, createdAt = System.currentTimeMillis())) }
    }

    LazyColumn(Modifier.fillMaxSize().pageWash(t, Fur.todos).statusBarsPadding().navigationBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
        item {
            PageHeader("To-dos", when {
                open.isEmpty() && appts.isNotEmpty() -> "No to-dos · ${appts.size} ${if (appts.size == 1) "appointment" else "appointments"} coming up"
                open.isEmpty() -> "Nothing to do. Nice."
                todays.isNotEmpty() || overdue.isNotEmpty() -> "${todays.size + overdue.size} for today · ${open.size} open"
                else -> "${open.size} open"
            }, onBack = onBack)
            Row(Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(t.card).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    if (draft.isEmpty()) Text("Add a to-do", style = MaterialTheme.typography.bodyLarge, color = t.faint)
                    BasicTextField(draft, { draft = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text),
                        cursorBrush = SolidColor(t.link), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { add() }), modifier = Modifier.fillMaxWidth())
                }
                Box(Modifier.size(40.dp).clip(CircleShape).background(if (draft.isBlank()) t.fill else t.ink).clickable(role = Role.Button, onClickLabel = "Add", onClick = ::add),
                    contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, "Add", tint = if (draft.isBlank()) t.muted else t.inkLabel) }
            }
            Text("Or ask Brain2: “Remind me to call Daniel Thursday at 6” sets a time and a reminder.", style = MaterialTheme.typography.bodySmall,
                color = t.faint, modifier = Modifier.padding(start = 6.dp, top = 8.dp))
        }
        section("Overdue", overdue, { toggle(it) }, { editing = it }, overdueStyle = true)
        section("Today", todays, { toggle(it) }, { editing = it })
        section("Coming up", upcoming, { toggle(it) }, { editing = it })
        section("Anytime", anytime, { toggle(it) }, { editing = it })
        if (appts.isNotEmpty()) {
            item(key = "t-appts") { GroupTitle("From your documents") }
            item(key = "s-appts") {
                ListGroup {
                    appts.forEachIndexed { i, (at, d) ->
                        val day = when (at.toLocalDate()) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> at.format(DAY) }
                        ListRow(Icons.Outlined.CalendarMonth, t.link, d.appointmentWhat ?: d.title ?: "Appointment", "$day, ${at.format(TIME).lowercase()}",
                            onClick = { onOpenNote(d.noteId) }, last = i == appts.lastIndex)
                    }
                }
            }
        }
        if (done.isNotEmpty()) {
            item {
                Text(if (showDone) "Hide done (${done.size})" else "Show done (${done.size})", style = MaterialTheme.typography.labelLarge, color = t.link,
                    modifier = Modifier.padding(start = 4.dp, top = 20.dp).clickable(role = Role.Button) { showDone = !showDone })
            }
            if (showDone) section(null, done.take(30), { toggle(it) }, { editing = it })
        }
        // What Brain2 did (alarms, apps opened, reminders added) is a log, not a to-do: one row, opened on demand.
        val acted = audit.filter { it.state == "done" || it.state == "completed" || it.state == "undone" }.take(30)
        if (acted.isNotEmpty()) {
            item {
                Spacer(Modifier.height(20.dp))
                ListGroup {
                    ListRow(Icons.Outlined.History, t.violet, "What Brain2 did for you",
                        if (showActivity) "Undo where Android allows it" else "${acted.size} actions · latest: ${acted.first().preview.substringBefore(" · ")}",
                        onClick = { showActivity = !showActivity }, last = !showActivity)
                    if (showActivity) acted.forEachIndexed { i, l -> AuditRow(l, last = i == acted.lastIndex) { scope.launch { graph.agent.undo(l.id) } } }
                }
            }
        }
    }
    editing?.let { a ->
        EditSheet("Edit to-do", a.text, "Save", minLines = 2, onDismiss = { editing = null },
            danger = "Delete" to { scope.launch { graph.reminders.cancel(a.id); graph.db.actions().delete(a.id) }; editing = null }) { text ->
            scope.launch { graph.db.actions().update(a.copy(text = text)); if (a.status != "done" && a.dueAt != null) graph.reminders.schedule(a.copy(text = text)) }
            editing = null
        }
    }
}

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)
private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

private fun dueLabel(a: ActionItem): String? {
    val d = a.dueAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return null
    val today = LocalDate.now()
    val time = d.format(TIME).lowercase()
    return when (d.toLocalDate()) {
        today -> "Today, $time"; today.plusDays(1) -> "Tomorrow, $time"; today.minusDays(1) -> "Yesterday, $time"
        else -> "${d.format(DAY)}, $time"
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: String?, items: List<ActionItem>, onToggle: (ActionItem) -> Unit,
                                                                  onEdit: (ActionItem) -> Unit, overdueStyle: Boolean = false) {
    if (items.isEmpty()) return
    title?.let { item(key = "t-$it") { GroupTitle(it) } }
    item(key = "s-${title ?: "done"}") {
        ListGroup { items.forEachIndexed { i, a -> TodoRow(a, overdueStyle, last = i == items.lastIndex, onEdit = { onEdit(a) }) { onToggle(a) } } }
    }
}

@Composable
private fun TodoRow(a: ActionItem, overdue: Boolean, last: Boolean, onEdit: () -> Unit, onToggle: () -> Unit) {
    val t = LocalTokens.current
    val done = a.status == "done"
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).then(if (done) Modifier.background(t.ok) else Modifier.border(2.dp, t.fill2, CircleShape))
            .clickable(role = Role.Button, onClickLabel = if (done) "Mark not done" else "Mark done", onClick = onToggle), contentAlignment = Alignment.Center) {
            if (done) Icon(Icons.Outlined.Check, null, tint = t.inkLabel, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Edit", onClick = onEdit)) {
            Text(a.text, style = MaterialTheme.typography.bodyLarge, color = if (done) t.muted else t.text,
                textDecoration = if (done) TextDecoration.LineThrough else null)
            dueLabel(a)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (overdue && !done) t.danger else t.muted) }
        }
    }
    if (!last) Box(Modifier.fillMaxWidth().padding(start = 42.dp).height(1.dp).background(t.line))
}

@Composable
private fun AuditRow(l: AuditLog, last: Boolean, onUndo: () -> Unit) {
    val t = LocalTokens.current
    val undone = l.state == "undone"
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(l.preview, style = MaterialTheme.typography.bodyMedium, color = if (undone) t.muted else t.text,
                textDecoration = if (undone) TextDecoration.LineThrough else null, maxLines = 2)
            Text(Instant.ofEpochMilli(l.at).atZone(ZoneId.systemDefault()).toLocalDateTime().let { "${it.format(DAY)}, ${it.format(TIME).lowercase()}" } +
                (if (undone) " · undone" else ""), style = MaterialTheme.typography.labelSmall, color = t.faint)
        }
        if (l.state == "done") Text("Undo", style = MaterialTheme.typography.labelLarge, color = t.link,
            modifier = Modifier.padding(start = 12.dp).clickable(role = Role.Button, onClick = onUndo))
    }
    if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
}
