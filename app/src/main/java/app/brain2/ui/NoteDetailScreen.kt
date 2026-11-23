package app.brain2.ui

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.outlined.Description
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.CallSplit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import android.media.MediaPlayer
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.brain2.AppGraph
import app.brain2.data.EvidenceSpan
import app.brain2.data.Fact
import app.brain2.data.FactEntityName
import app.brain2.data.Note
import kotlinx.coroutines.launch

/**
 * Note page: Details (title, properties, your words with Brain2's highlights) and What Brain2 learned (each fact as a card,
 * with its type, the people in it and a quick action).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteDetailScreen(graph: AppGraph, noteId: Long, onBack: () -> Unit) {
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    val note by graph.db.notes().observe(noteId).collectAsState(initial = null)
    val facts by graph.db.graph().observeFactsForNote(noteId).collectAsState(initial = emptyList())
    val spans by graph.db.graph().observeEvidenceForNote(noteId).collectAsState(initial = emptyList())
    val ents by graph.db.graph().observeEntitiesForNote(noteId).collectAsState(initial = emptyList())
    val doc by graph.db.docs().observe(noteId).collectAsState(initial = null)
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var deepLook by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    val withActions by graph.db.actions().observeFactIdsWithActions().collectAsState(initial = emptyList())
    val n = note ?: return
    val title = doc?.title ?: noteTitle(n.text.ifBlank { kindLabel(n.kind) + " note" }).first

    Column(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
            Spacer(Modifier.weight(1f))
            if (n.mediaPath != null && n.kind == Note.Kind.VOICE) { AudioButton(n.mediaPath); Spacer(Modifier.width(8.dp)) }
            RoundButton(Icons.Outlined.Edit, "Edit") { editing = true }
            Spacer(Modifier.width(8.dp))
            Box {
                RoundButton(Icons.Outlined.MoreHoriz, "More") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    if (graph.policy.current.deeplookEnabled) DropdownMenuItem(text = { Text("Deep look (cloud, redacted)") }, onClick = { menu = false; deepLook = true })
                    DropdownMenuItem(text = { Text("Move to trash") }, onClick = { menu = false; scope.launch { graph.notes.trash(noteId); onBack() } })
                }
            }
        }
        // Tabs with an ink underline
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            listOf("Details", "What Brain2 learned (${facts.size})").forEachIndexed { i, label ->
                Column(Modifier.weight(1f).clickable { tab = i }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, style = MaterialTheme.typography.titleSmall, color = if (tab == i) t.text else t.faint)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if (tab == i) t.ink else t.line))
                }
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (tab == 0) {
                item {
                    IconDisc(kindIcon(n.kind), when (n.kind) { Note.Kind.VOICE -> t.violet; Note.Kind.PHOTO -> t.amber; Note.Kind.SHARED -> t.mint; else -> t.link }, 60.dp)
                    Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 14.dp))
                }
                item {
                    Column(Modifier.fillMaxWidth().softCard(t).padding(horizontal = 18.dp, vertical = 6.dp)) {
                        Property(Icons.Outlined.CalendarMonth, "Date", java.time.LocalDate.parse(n.noteDate).format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale.UK)))
                        Property(kindIcon(n.kind), "Captured as", listOfNotNull(kindLabel(n.kind), n.sourceApp,
                            doc?.pages?.takeIf { it > 1 }?.let { "$it pages" }).joinToString(", "))
                        doc?.let { d ->
                            Property(Icons.Outlined.Description, "What it is", app.brain2.data.NoteDoc.Type.label(d.type))
                            listOfNotNull(d.merchant, d.total).takeIf { it.isNotEmpty() }?.let { Property(Icons.Outlined.Payments, "From", it.joinToString(" · ")) }
                            d.docDate?.let { Property(Icons.Outlined.CalendarMonth, "Dated", java.time.LocalDate.parse(it).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.UK))) }
                            d.appointmentAt?.let { a -> Property(Icons.Outlined.Event, d.appointmentWhat ?: "Appointment",
                                java.time.LocalDateTime.parse(a).format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM yyyy, h:mm a", java.util.Locale.UK))) }
                        }
                        val people = ents.filter { it.type == "person" }.distinctBy { it.entityId }
                        val other = ents.filter { it.type != "person" }.distinctBy { it.entityId }
                        if (people.isNotEmpty()) PropertyChips(Icons.Outlined.Person, "People", people.map { it.name }, t.violet)
                        if (other.isNotEmpty()) PropertyChips(Icons.Outlined.Place, "Places and things", other.map { it.name }.take(6), t.mint)
                        Property(Icons.Outlined.Lock, "Status", when (n.status) {
                            Note.Status.PROCESSED -> if (facts.isEmpty()) "Nothing to remember" else "${facts.size} things remembered, on this phone"
                            Note.Status.FAILED -> "Couldn't organise"
                            else -> "Organising on this phone"
                        }, last = true)
                    }
                    if (n.status == Note.Status.FAILED) TextButton(onClick = { scope.launch { graph.notes.retry(noteId) } }) { Text("Retry") }
                }
                if (n.kind == Note.Kind.PHOTO && n.mediaPath != null) item { PhotoView(n.mediaPath) }
                if (n.kind == Note.Kind.DOCUMENT && n.mediaPath != null) {
                    val pages = (doc?.pages ?: 1).coerceIn(1, 12)
                    items(pages) { i -> PdfPageView(n.mediaPath, i) }
                }
                item { HighlightedText(n, facts, spans, selected) }
            } else {
                if (facts.isEmpty()) item { Text("Nothing to remember in this note.", style = MaterialTheme.typography.bodyLarge, color = t.muted) }
                items(facts, key = { it.id }) { f ->
                    val suggestion = if (f.id in withActions) null else graph.agent.suggestionFor(f, n.noteDate)
                    FactCard(f, ents.filter { it.factId == f.id }, selected == f.id, suggestion,
                        onSuggest = { p -> scope.launch { graph.agent.execute(p) } },
                        onClick = { selected = if (selected == f.id) null else f.id; tab = 0 },
                        onAccept = { scope.launch { graph.notes.setFactState(f.id, Fact.State.ACCEPTED) } },
                        onReject = { scope.launch { graph.notes.setFactState(f.id, Fact.State.REJECTED) } })
                }
            }
        }
    }

    if (deepLook) DeepLookSheet(graph, n.text) { deepLook = false }

    if (editing) {
        var text by remember { mutableStateOf(n.text) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(if (n.kind == Note.Kind.VOICE) "Correct transcript" else "Edit note") },
            text = { OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().height(260.dp)) },
            confirmButton = { TextButton(onClick = { editing = false; scope.launch { graph.notes.updateText(noteId, text) } }) { Text("Save & re-organise") } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }
}

/** One PDF page, rendered on the phone. */
@Composable
private fun PdfPageView(path: String, index: Int) {
    val bmp by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, path, index) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.brain2.capture.PdfPages.render(java.io.File(path), index, 1280) }.getOrNull() }
    }
    bmp?.let {
        androidx.compose.foundation.Image(it.asImageBitmap(), "Page ${index + 1}", contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(androidx.compose.ui.graphics.Color.White))
    }
}

@Composable
private fun Property(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, last: Boolean = false) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = t.muted, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.width(104.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
    if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
}

@Composable
private fun PropertyChips(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, values: List<String>, tint: androidx.compose.ui.graphics.Color) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = t.muted, modifier = Modifier.padding(top = 5.dp).size(18.dp)); Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.width(104.dp).padding(top = 4.dp))
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            values.forEach { Pill(it, tint.copy(alpha = 0.12f), tint) }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
}

@Composable
private fun HighlightedText(n: Note, facts: List<Fact>, spans: List<EvidenceSpan>, selected: Long?) {
    val dark = isSystemInDarkTheme()
    val typeOf = facts.associate { it.id to it.type }
    val text = n.text.ifBlank { "Transcribing…" }
    val annotated = buildAnnotatedString {
        append(text)
        spans.filter { it.factId in typeOf && it.end <= text.length }.forEach { s ->
            val c = factColor(typeOf.getValue(s.factId), dark)
            val alpha = if (selected == null || selected == s.factId) 0.22f else 0.07f
            addStyle(SpanStyle(background = c.copy(alpha = alpha)), s.start, s.end)
            if (selected == s.factId) addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), s.start, s.end)
        }
    }
    Text(annotated, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 27.sp))
}

@Composable
private fun FactCard(f: Fact, ents: List<FactEntityName>, selected: Boolean, suggestion: app.brain2.agent.AgentOutcome.Preview?,
                     onSuggest: (app.brain2.agent.AgentOutcome.Preview) -> Unit, onClick: () -> Unit, onAccept: () -> Unit, onReject: () -> Unit) {
    val t = LocalTokens.current
    val accent = factColor(f.type, false)
    val icon = when (f.type) {
        "Decision" -> Icons.Outlined.CallSplit; "Commitment" -> Icons.Outlined.TaskAlt; "Purchase" -> Icons.Outlined.Payments
        "Feeling" -> Icons.Outlined.FavoriteBorder; "Instruction" -> Icons.Outlined.MenuBook; "Event" -> Icons.Outlined.Event
        else -> Icons.Outlined.Lightbulb
    }
    Column(Modifier.fillMaxWidth().softCard(t).clickable(onClick = onClick).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconDisc(icon, accent, 40.dp); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(f.type, style = MaterialTheme.typography.labelLarge, color = accent)
                f.factDate?.let { Text(dayLabel(it), style = MaterialTheme.typography.bodySmall, color = t.muted) }
            }
            SourceBadge(f.inferenceSource)
        }
        Text(f.summary, style = MaterialTheme.typography.titleMedium)
        f.reason?.let { Text("Why: $it", style = MaterialTheme.typography.bodyMedium, color = t.muted) }
        f.due?.let { Text("Due ${dayLabel(it)}", style = MaterialTheme.typography.bodyMedium, color = accent) }
        if (ents.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ents.distinctBy { it.entityId }.forEach { Pill(it.name, t.fill, t.text) }
        }
        suggestion?.let { s ->
            Row(Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable { onSuggest(s) }.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Alarm, null, tint = t.inkLabel, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text(s.detail?.let { "Remind me, ${it.removePrefix("Reminder ")}" } ?: "Add to my to-dos", style = MaterialTheme.typography.labelLarge, color = t.inkLabel)
            }
        }
        if (f.state == Fact.State.REVIEW) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Not sure about this one", style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.weight(1f))
            Text("Forget", style = MaterialTheme.typography.labelLarge, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill).clickable(onClick = onReject).padding(horizontal = 14.dp, vertical = 8.dp))
            Spacer(Modifier.width(8.dp))
            Text("Keep", style = MaterialTheme.typography.labelLarge, color = t.inkLabel, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable(onClick = onAccept).padding(horizontal = 14.dp, vertical = 8.dp))
        }
    }
}

@Composable
fun SourceBadge(source: String) {
    val onDevice = source != "IN_CLOUD"
    Surface(shape = MaterialTheme.shapes.small, color = if (onDevice) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.PhoneAndroid, null, Modifier.size(12.dp))
            Spacer(Modifier.width(3.dp))
            Text(if (onDevice) "On-device" else "Cloud (redacted)", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun AudioButton(path: String) {
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(path) { onDispose { player?.release(); player = null } }
    RoundButton(if (player != null) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, "Play recording") {
        player?.let { it.release(); player = null } ?: run {
            player = MediaPlayer().apply {
                setDataSource(path); prepare(); start()
                setOnCompletionListener { mp -> mp.release(); player = null }
            }
        }
    }
}

