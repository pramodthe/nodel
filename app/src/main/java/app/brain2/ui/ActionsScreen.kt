package app.brain2.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.brain2.AppGraph
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Date

/** To-dos and reminders (R12.8) plus the agent's activity log with undo (R12.6). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionsScreen(graph: AppGraph, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val actions by graph.db.actions().observeAll().collectAsState(initial = emptyList())
    val audit by graph.db.audit().observe().collectAsState(initial = emptyList())
    val fmt = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")

    Scaffold(topBar = {
        TopAppBar(title = { Text("To-dos & activity") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } })
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (actions.isEmpty()) item { Text("No to-dos yet. Try asking: “Remind me to call Daniel Thursday at 6”.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(actions, key = { "a${it.id}" }) { a ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(checked = a.status == "done", onCheckedChange = { done ->
                        scope.launch {
                            graph.db.actions().update(a.copy(status = if (done) "done" else "open"))
                            if (done) graph.reminders.cancel(a.id) else graph.reminders.schedule(a)
                        }
                    })
                    Column(Modifier.weight(1f)) {
                        Text(a.text, style = MaterialTheme.typography.bodyLarge,
                            textDecoration = if (a.status == "done") TextDecoration.LineThrough else null)
                        a.dueAt?.let { Text(runCatching { LocalDateTime.parse(it).format(fmt) }.getOrDefault(it),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
                    }
                }
            }
            item { HorizontalDivider(Modifier.padding(vertical = 12.dp)) }
            item { Text("What Brain2 did for you", style = MaterialTheme.typography.titleMedium) }
            if (audit.isEmpty()) item { Text("Nothing yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(audit, key = { "l${it.id}" }) { l ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(l.preview, style = MaterialTheme.typography.bodyMedium,
                            textDecoration = if (l.state == "undone") TextDecoration.LineThrough else null)
                        Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(l.at)) + " · " +
                            (if (l.inferenceSource == "LOCAL") "suggested from your note" else "on-device"),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (l.state == "done") TextButton(onClick = { scope.launch { graph.agent.undo(l.id) } }) { Text("Undo") }
                }
            }
        }
    }
}
