package app.brain2.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.brain2.AppGraph
import app.brain2.data.LedgerItem
import app.brain2.privacy.CloudFeatures
import app.brain2.privacy.CloudResult
import app.brain2.privacy.ConsentPreview
import app.brain2.privacy.leakedChars
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

// ====================================================================== Ledger (R10)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(graph: AppGraph, onBack: () -> Unit) {
    val items by graph.db.ledger().observe().collectAsState(initial = emptyList())
    val extractions by graph.db.ledger().observeOnDeviceExtractions().collectAsState(initial = 0)
    val leaked by produceState(0, items) {
        // Identifying names only: a later-learned "Thing" like "sofa" or "£950" is not a leak of who or where.
        val aliases = graph.db.retrieval().aliases().filter { it.type in app.brain2.privacy.IDENTIFYING_TYPES }.map { it.alias }
        value = items.filter { it.status == "sent" }.sumOf { leakedChars(it.payloadText, aliases) }
    }
    var open by remember { mutableStateOf<LedgerItem?>(null) }
    val onDevice = extractions + items.count { it.status == "on_device" }
    val sent = items.count { it.status == "sent" }
    val blocked = items.count { it.status == "blocked" }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Privacy ledger") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } })
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Unredacted text sent", style = MaterialTheme.typography.labelLarge)
                        Text("$leaked characters", style = MaterialTheme.typography.headlineMedium)
                        Text("Recomputed from every payload that left this phone: names of people, places, organisations and health items Brain2 knows today, plus phone numbers, emails, addresses and card or ID numbers.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Stat("On-device AI calls", "$onDevice", Icons.Outlined.Lock, Modifier.weight(1f))
                    Stat("Sent (redacted)", "$sent", Icons.Outlined.Cloud, Modifier.weight(1f))
                    Stat("Blocked", "$blocked", Icons.Outlined.Shield, Modifier.weight(1f))
                }
            }
            item { Text("Every request that could reach the cloud", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
            if (items.isEmpty()) item { Text("Nothing yet. Answers so far were computed on this phone.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(items, key = { it.id }) { li ->
                Card(onClick = { open = li }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(14.dp).fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(featureLabel(li.feature), style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.weight(1f))
                            Text(statusLabel(li.status), style = MaterialTheme.typography.labelMedium,
                                color = if (li.status == "blocked" || li.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        }
                        Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(li.at)) +
                            " · ${li.payloadBytes} chars" + (if (li.status == "sent") " · ${li.model}" else ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    open?.let { li ->
        ModalBottomSheet(onDismissRequest = { open = null }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${featureLabel(li.feature)} · ${statusLabel(li.status)}", style = MaterialTheme.typography.titleLarge)
                Text("Checks: " + if (li.assertionReportJson == "[]") "all passed (no names, no contact details, size OK)" else li.assertionReportJson,
                    style = MaterialTheme.typography.bodySmall)
                Text(if (li.status == "sent") "Exactly what was sent:" else if (li.status == "on_device") "Answered on this phone — the payload was discarded." else "Not sent.",
                    style = MaterialTheme.typography.labelLarge)
                if (li.payloadText.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
                    Text(li.payloadText, style = MonoSmall, modifier = Modifier.padding(12.dp))
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium, modifier = modifier) {
        Column(Modifier.padding(12.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun featureLabel(f: String) = when (f) { "ask" -> "Ask"; "reflect" -> "Reflect"; "deep_look" -> "Deep look"; else -> f }
private fun statusLabel(s: String) = when (s) {
    "on_device" -> "stayed on phone"; "sent" -> "sent · redacted"; "blocked" -> "blocked"; "failed" -> "failed"; "pending" -> "pending"; else -> s
}

// ====================================================================== Consent preview (shared)

@Composable
fun ConsentSheetContent(preview: ConsentPreview, onSend: () -> Unit, onCancel: () -> Unit, extra: @Composable () -> Unit = {}) {
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (preview.blocked) "Blocked before sending" else "This is exactly what will be sent", style = MaterialTheme.typography.titleLarge)
        Text(preview.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        extra()
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(max = 340.dp)) {
            Text(preview.payloadText, style = MonoSmall, modifier = Modifier.padding(12.dp).verticalScroll(rememberScrollState()))
        }
        if (preview.blocked) {
            val o = preview.outcome as app.brain2.privacy.CloudPayload.Outcome.Blocked
            Text("Brain2 refused to send this: ${o.report.failures.joinToString("; ")}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
            Button(enabled = !preview.blocked, onClick = onSend) { Icon(Icons.Outlined.Cloud, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Send redacted") }
        }
    }
}

// ====================================================================== Reflect (R8)

private val STARTERS = listOf("What's been draining me lately?", "What has been going well?", "Who have I been spending time with?", "What keeps coming up that I haven't dealt with?")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReflectScreen(graph: AppGraph, onBack: () -> Unit, onOpenNote: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf(STARTERS.first()) }
    var weeks by remember { mutableStateOf(12) }
    var exclude by remember { mutableStateOf(setOf(CloudFeatures.Category.HEALTH)) }
    var preview by remember { mutableStateOf<ConsentPreview?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CloudResult?>(null) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Reflect") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } })
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Reflect looks for patterns across weeks using a larger cloud model. It sees only a redacted outline — tokens instead of names, no quotes, no note text — and only after you approve it.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item { OutlinedTextField(question, { question = it }, label = { Text("Your question") }, modifier = Modifier.fillMaxWidth()) }
            item { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { STARTERS.forEach { s -> SuggestionChip(onClick = { question = s }, label = { Text(s) }) } } }
            item {
                Text("Window", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(4 to "4 weeks", 12 to "3 months", 52 to "1 year").forEach { (w, l) -> FilterChip(selected = weeks == w, onClick = { weeks = w }, label = { Text(l) }) }
                }
                Text("Leave out", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CloudFeatures.Category.entries.forEach { c ->
                        FilterChip(selected = c in exclude, onClick = { exclude = if (c in exclude) exclude - c else exclude + c },
                            label = { Text(c.name.lowercase().replaceFirstChar { it.uppercase() }) })
                    }
                }
            }
            item {
                Button(enabled = !busy && question.isNotBlank(), onClick = {
                    busy = true
                    scope.launch { preview = graph.cloud.prepareReflect(question, LocalDate.now().minusWeeks(weeks.toLong()), LocalDate.now(), exclude); busy = false }
                }) { Text("Preview what will be sent") }
            }
            if (busy) item { CircularProgressIndicator() }
            when (val r = result) {
                is CloudResult.Reflection -> {
                    item { Row(verticalAlignment = Alignment.CenterVertically) { SourceBadge("IN_CLOUD"); Spacer(Modifier.width(8.dp)); Text("Names restored on your phone", style = MaterialTheme.typography.labelSmall) } }
                    items(r.claims) { c ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(c.text, style = MaterialTheme.typography.bodyLarge)
                                c.facts.forEach { f ->
                                    TextButton(onClick = { onOpenNote(f.noteId) }) { Text("${dayLabel(f.factDate ?: f.noteDate)} · ${f.summary}", style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                }
                is CloudResult.Failed -> item { CloudFailure(r) }
                else -> {}
            }
        }
    }
    preview?.let { p ->
        ModalBottomSheet(onDismissRequest = { preview = null }) {
            ConsentSheetContent(p, onCancel = { preview = null }, onSend = {
                preview = null; busy = true
                scope.launch { result = graph.cloud.sendReflect(p); busy = false }
            })
        }
    }
}

@Composable
fun CloudFailure(r: CloudResult.Failed) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(10.dp))
        Text(if (r.offline) "Cloud isn't set up yet, so nothing was sent. Everything on-device still works." else "Couldn't complete: ${r.reason}",
            style = MaterialTheme.typography.bodyMedium)
    }
}

// ====================================================================== Deep look (R17)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeepLookSheet(graph: AppGraph, noteText: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf("What should I make of this?") }
    var flagged by remember { mutableStateOf(emptyList<String>()) }
    var redactExtra by remember { mutableStateOf(emptySet<String>()) }
    var preview by remember { mutableStateOf<ConsentPreview?>(null) }
    var result by remember { mutableStateOf<CloudResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(noteText) { flagged = graph.cloud.possibleNames(noteText) }
    LaunchedEffect(question, redactExtra) { preview = graph.cloud.prepareDeepLook(noteText, question, redactExtra) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Deep look", style = MaterialTheme.typography.headlineSmall)
                OutlinedTextField(question, { question = it }, label = { Text("Ask about this note") }, modifier = Modifier.fillMaxWidth())
            }
            when (val r = result) {
                is CloudResult.Text -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SourceBadge("IN_CLOUD"); Text(r.text, style = MaterialTheme.typography.bodyLarge)
                }
                is CloudResult.Failed -> Column(Modifier.padding(20.dp)) { CloudFailure(r) }
                else -> preview?.let { p ->
                    ConsentSheetContent(p, onCancel = onDismiss, onSend = {
                        busy = true; scope.launch { result = graph.cloud.sendDeepLook(p); busy = false }
                    }) {
                        if (flagged.isNotEmpty()) {
                            Text("Possible names Brain2 doesn't know — tap to hide them too", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                flagged.forEach { w -> FilterChip(selected = w in redactExtra, onClick = { redactExtra = if (w in redactExtra) redactExtra - w else redactExtra + w }, label = { Text(w) }) }
                            }
                        }
                    }
                }
            }
            if (busy) CircularProgressIndicator(Modifier.padding(20.dp))
        }
    }
}
