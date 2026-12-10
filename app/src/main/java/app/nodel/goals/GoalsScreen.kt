package app.nodel.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.nodel.AppGraph
import app.nodel.core.data.Goal
import app.nodel.core.time.DateResolver
import app.nodel.core.ui.Fur
import app.nodel.core.ui.GroupTitle
import app.nodel.core.ui.InkPill
import app.nodel.core.ui.ListGroup
import app.nodel.core.ui.ListRow
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.PageHeader
import app.nodel.core.ui.SoftField
import app.nodel.core.ui.pageWash
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The kinds a goal can be, in the order the screen offers them: what, an example, its icon. */
private data class Kind(val kind: String, val title: String, val example: String)

private val KINDS = listOf(
    Kind("steps", "Walk more", "8,000 steps on 5 days a week"),
    Kind("notes", "Write notes", "3 notes a week, or about a word: gym"),
    Kind("todos", "Get to-dos done", "Tick off 5 to-dos a week"),
    Kind("contact", "Keep in touch", "Call or text Mum every week"),
    Kind("promises", "Keep promises", "Keep 80% of what you say you'll do"),
    Kind("save", "Save money", "Save £500 by 31 March"),
)

@Composable
private fun icon(kind: String) = when (kind) {
    "steps" -> Icons.AutoMirrored.Outlined.DirectionsWalk to LocalTokens.current.mint
    "notes" -> Icons.Outlined.EditNote to LocalTokens.current.violet
    "todos" -> Icons.Outlined.TaskAlt to LocalTokens.current.amber
    "contact" -> Icons.Outlined.Call to LocalTokens.current.link
    "promises" -> Icons.Outlined.Check to LocalTokens.current.ok
    else -> Icons.Outlined.AccountBalanceWallet to LocalTokens.current.mint
}

/**
 * You → Goals: each goal with where it stands this week (worked out by [GoalRules] from what Nodel keeps), and the kinds
 * of goal to add. Tapping a goal offers to delete it.
 */
@Composable
fun GoalsScreen(graph: AppGraph, onBack: () -> Unit) {
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    val goals by graph.db.goals().observe().collectAsState(initial = emptyList())
    var progress by remember { mutableStateOf<Map<Long, GoalRules.Progress>>(emptyMap()) }
    var adding by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Goal?>(null) }
    LaunchedEffect(goals) {
        val today = LocalDate.now()
        val r = GoalRecords(graph).read(today.minusDays(35), today)
        progress = goals.associate { it.id to GoalRules.progress(it, r, today) }
    }
    val met = progress.values.count { it.met }
    LazyColumn(Modifier.fillMaxSize().pageWash(t, Fur.reflect).statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
        item {
            PageHeader("Goals", if (goals.isEmpty()) "Set one, and Nodel keeps count from what it already knows"
                else "${goals.size} ${if (goals.size == 1) "goal" else "goals"} · $met met", onBack = onBack)
        }
        if (goals.isNotEmpty()) item {
            Spacer(Modifier.padding(top = 12.dp))
            ListGroup {
                goals.forEachIndexed { i, g ->
                    val p = progress[g.id]
                    val (ic, tint) = icon(g.kind)
                    val status = when { p == null -> ""; p.met -> " · met"; p.behind && p.canStillMake -> " · behind, still possible"; p.behind -> " · behind"; else -> " · on track" }
                    ListRow(ic, tint, GoalRules.title(g), (p?.line ?: "Counting…") + status, onClick = { deleting = g }, last = i == goals.lastIndex,
                        detailColor = when { p?.met == true -> t.ok; p?.behind == true -> t.amber; else -> null })
                }
            }
        }
        item { GroupTitle("Add a goal") }
        item {
            ListGroup {
                KINDS.forEachIndexed { i, k ->
                    val (ic, tint) = icon(k.kind)
                    ListRow(ic, tint, k.title, k.example, onClick = { adding = k.kind }, last = i == KINDS.lastIndex)
                }
            }
        }
        item {
            Text("Counted on this phone from what Nodel already keeps: steps, your notes, ticked to-dos, your answers to check-ins, the calls and " +
                "texts Nodel opened for you, and savings in your notes. No model, and nothing leaves the phone. With check-ins on, a weekly goal " +
                "that's behind but still possible gets one nudge a week, from Thursday evening.",
                style = MaterialTheme.typography.bodySmall, color = t.faint, modifier = Modifier.padding(start = 6.dp, top = 12.dp))
        }
    }
    adding?.let { kind -> GoalSheet(kind, onDismiss = { adding = null }) { g -> scope.launch { graph.db.goals().insert(g) }; adding = null } }
    deleting?.let { g ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { deleting = null },
            title = { Text(GoalRules.title(g)) }, text = { Text("Delete this goal? What it counted stays: it's your notes and records.") },
            confirmButton = { androidx.compose.material3.TextButton({ scope.launch { graph.db.goals().delete(g.id) }; deleting = null }) { Text("Delete", color = t.danger) } },
            dismissButton = { androidx.compose.material3.TextButton({ deleting = null }) { Text("Keep") } })
    }
}

/**
 * The sheet that sets a goal of [kind]: its numbers (filled with a usual value), and who, which word or by when where
 * the kind needs one. Saves only what can be counted: a number above zero, a person for contact, a day ahead for saving.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun GoalSheet(kind: String, onDismiss: () -> Unit, onSave: (Goal) -> Unit) {
    val t = LocalTokens.current
    val k = KINDS.first { it.kind == kind }
    var number by remember { mutableStateOf(when (kind) { "steps" -> "8000"; "notes" -> "3"; "todos" -> "5"; "promises" -> "80"; "save" -> "500"; else -> "1" }) }
    var days by remember { mutableStateOf("5") }
    var text by remember { mutableStateOf("") }
    val target = number.replace(",", "").toDoubleOrNull()?.takeIf { it > 0 }
    val until = if (kind == "save") DateResolver.resolve(text)?.at?.toLocalDate()?.takeIf { it.isAfter(LocalDate.now()) } else null
    val ok = target != null && when (kind) {
        "steps" -> days.toIntOrNull() in 1..7
        "contact" -> text.isNotBlank()
        "promises" -> target <= 100
        "save" -> until != null
        else -> true
    }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = t.canvas,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(k.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp))
            Text(k.example, style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(start = 4.dp))
            when (kind) {
                "steps" -> {
                    SoftField(number, { number = it }, "8000", Modifier.fillMaxWidth(), unit = "steps a day", keyboard = KeyboardType.Number)
                    SoftField(days, { days = it }, "5", Modifier.fillMaxWidth(), unit = "days a week", keyboard = KeyboardType.Number)
                }
                "notes" -> {
                    SoftField(number, { number = it }, "3", Modifier.fillMaxWidth(), unit = "notes a week", keyboard = KeyboardType.Number)
                    SoftField(text, { text = it }, "About a word (optional), e.g. gym", Modifier.fillMaxWidth())
                }
                "todos" -> SoftField(number, { number = it }, "5", Modifier.fillMaxWidth(), unit = "to-dos a week", keyboard = KeyboardType.Number)
                "contact" -> SoftField(text, { text = it }, "Who, e.g. Mum", Modifier.fillMaxWidth(), autoFocus = true)
                "promises" -> SoftField(number, { number = it }, "80", Modifier.fillMaxWidth(), unit = "% kept", keyboard = KeyboardType.Number)
                "save" -> {
                    SoftField(number, { number = it }, "500", Modifier.fillMaxWidth(), unit = "pounds", keyboard = KeyboardType.Number)
                    SoftField(text, { text = it }, "By when, e.g. 31 March", Modifier.fillMaxWidth())
                    if (text.isNotBlank() && until == null) Text("Nodel can't read that as a day ahead: try “31 March” or “in 3 months”.",
                        style = MaterialTheme.typography.bodySmall, color = t.danger, modifier = Modifier.padding(start = 4.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Text("Cancel", style = MaterialTheme.typography.labelLarge, color = t.text,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onDismiss).padding(horizontal = 14.dp, vertical = 11.dp))
                Spacer(Modifier.width(6.dp))
                InkPill("Set goal", enabled = ok) {
                    onSave(Goal(kind = kind, target = target!!, days = if (kind == "steps") days.toInt() else null,
                        about = text.trim().takeIf { it.isNotEmpty() && (kind == "notes" || kind == "contact") },
                        until = until?.toString(), createdAt = System.currentTimeMillis()))
                }
            }
        }
    }
}
