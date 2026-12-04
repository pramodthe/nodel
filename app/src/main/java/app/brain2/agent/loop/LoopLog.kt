package app.brain2.agent.loop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.brain2.core.ui.LocalTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "What check-ins did" (R38.9): what Brain2 will look at next and when, and each time it woke, what woke it and what
 * it did (a message, or none). Read from the loop's database on this phone.
 */
@Composable
fun LoopLogDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val t = LocalTokens.current
    var timers by remember { mutableStateOf<List<LoopTimer>>(emptyList()) }
    var runs by remember { mutableStateOf<List<LoopRun>>(emptyList()) }
    var budget by remember { mutableStateOf(Budget.START) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { timers = Loop.db(ctx).timers(); runs = Loop.db(ctx).runs(40); budget = Loop.budget(ctx).budget }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Check-ins") },
        text = {
            LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Text("At most $budget a day now, never 22:00–08:00. Worked out on this phone by rules" +
                        (if (Loop.thinkEnabled(ctx)) "; Think ahead asks the cloud model about new things with names hidden, and each " +
                            "evening checks tomorrow's plans with Google Search (place names sent)." else "; nothing is sent."),
                        style = MaterialTheme.typography.bodySmall, color = t.muted)
                }
                item { Text("Coming up", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                if (timers.isEmpty()) item { Text("Nothing yet.", style = MaterialTheme.typography.bodySmall, color = t.muted) }
                items(timers) { tm ->
                    Column {
                        Text(tm.label.ifBlank { tm.key }, style = MaterialTheme.typography.bodyMedium)
                        Text(whenText(tm.at), style = MaterialTheme.typography.bodySmall, color = t.muted)
                    }
                }
                item { Text("What it did", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                if (runs.isEmpty()) item { Text("Nothing yet.", style = MaterialTheme.typography.bodySmall, color = t.muted) }
                items(runs) { r ->
                    Column {
                        Text(r.result, style = MaterialTheme.typography.bodyMedium)
                        Text("${whenText(r.at)} · ${woke(r.woke)}", style = MaterialTheme.typography.bodySmall, color = t.muted)
                    }
                }
            }
        },
    )
}

private val TIME = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.UK)

private fun whenText(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDateTime()
    return when (t.toLocalDate()) {
        LocalDate.now() -> "Today, " + t.toLocalTime().withSecond(0).withNano(0)
        LocalDate.now().plusDays(1) -> "Tomorrow, " + t.toLocalTime().withSecond(0).withNano(0)
        else -> t.format(TIME)
    }
}

private fun woke(source: String) = when (source) {
    "timer" -> "a timer"; "tap" -> "your tap"; "app" -> "Brain2 opening"; "note" -> "a new note or document"
    "outbox" -> "the outbox"; "debug" -> "a test"; else -> source
}
