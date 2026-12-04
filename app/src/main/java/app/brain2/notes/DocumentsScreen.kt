package app.brain2.notes

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.brain2.AppGraph
import app.brain2.core.data.DocRow
import app.brain2.core.data.Note
import app.brain2.core.data.NoteDoc
import app.brain2.core.ui.ActionPill
import app.brain2.core.ui.Fur
import app.brain2.core.ui.GroupTitle
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.PageHeader
import app.brain2.core.ui.flatCard
import app.brain2.core.ui.pageWash
import app.brain2.core.ui.softCard
import app.brain2.home.shortNoteTitle
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Documents: every photo and document Brain2 holds (receipts, letters, prescriptions, tickets, bills, warranties),
 * with what each one is, from whom, how much and when. Search, filter by type, grouped by month; tap to open it.
 */
@Composable
fun DocumentsScreen(graph: AppGraph, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val docs by graph.db.docs().observeDocuments().collectAsState(initial = null)
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { onOpen(graph.notes.addFile(uri, ctx.contentResolver.getType(uri), LocalDate.now())) }
    }
    val all = docs.orEmpty()
    val types = remember(all) { all.mapNotNull { it.type }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val shown = remember(all, query, type) {
        val q = query.trim().lowercase()
        all.filter { d -> (type == null || d.type == type) && (q.isEmpty() || listOfNotNull(d.title, d.merchant, d.text, d.total).any { it.lowercase().contains(q) }) }
    }
    LazyColumn(Modifier.fillMaxSize().pageWash(t, Fur.documents).statusBarsPadding().navigationBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
        item {
            PageHeader("Documents", if (docs == null) null else "${all.size} receipts, letters and photos, read on this phone", onBack = onBack)
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(t.card).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null, tint = t.muted, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("Search documents", style = MaterialTheme.typography.bodyLarge, color = t.faint)
                        BasicTextField(query, { query = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text),
                            cursorBrush = SolidColor(t.link), modifier = Modifier.fillMaxWidth())
                    }
                    if (query.isNotEmpty()) Icon(Icons.Outlined.Close, "Clear", tint = t.muted, modifier = Modifier.size(20.dp).clickable(role = Role.Button) { query = "" })
                }
                Spacer(Modifier.width(10.dp))
                ActionPill(Icons.Outlined.Add, "Add") { picker.launch(arrayOf("application/pdf", "image/*")) }
            }
            if (types.size > 1) LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip("All", type == null) { type = null } }
                items(types) { ty -> FilterChip(plural(ty), type == ty) { type = if (type == ty) null else ty } }
            }
        }
        when {
            docs == null -> item { CircularProgressIndicator(Modifier.padding(top = 32.dp).size(22.dp), strokeWidth = 2.dp) }
            all.isEmpty() -> item {
                Column(Modifier.padding(top = 24.dp).fillMaxWidth().softCard(t).padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Keep the papers you'll need again", style = MaterialTheme.typography.titleLarge)
                    Text("Add a receipt, a clinic letter, a ticket or a bill, as a photo or a PDF. Brain2 reads it on this phone, works out what it is, " +
                        "and finds it when you ask (“the receipt for the kettle”). You can also share PDFs and photos to Brain2 from any app.",
                        style = MaterialTheme.typography.bodyMedium, color = t.muted)
                }
            }
            shown.isEmpty() -> item { Text("Nothing matches. Ask Brain2 instead: it also searches by meaning.", style = MaterialTheme.typography.bodyMedium,
                color = t.muted, modifier = Modifier.padding(top = 24.dp)) }
        }
        shown.groupBy { monthOf(it) }.forEach { (month, rows) ->
            item(key = "m-$month") { GroupTitle(month) }
            item(key = "g-$month") {
                Column(Modifier.fillMaxWidth().flatCard(t).padding(vertical = 4.dp)) {
                    rows.forEachIndexed { i, d ->
                        DocRowItem(d) { onOpen(d.noteId) }
                        if (i < rows.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 90.dp).height(1.dp).background(t.line))
                    }
                }
            }
        }
    }
}

private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK)
private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
private val APPT = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.UK)

/** Grouped by the date printed on it, else the day it was kept. */
private fun monthOf(d: DocRow): String = runCatching { LocalDate.parse((d.docDate ?: d.noteDate).take(10)).format(MONTH) }.getOrDefault(d.noteDate)

private fun plural(type: String) = when (type) {
    NoteDoc.Type.RECEIPT -> "Receipts"; NoteDoc.Type.MEDICAL -> "Medical"; NoteDoc.Type.PRESCRIPTION -> "Prescriptions"; NoteDoc.Type.TICKET -> "Tickets"
    NoteDoc.Type.INVOICE -> "Bills"; NoteDoc.Type.WARRANTY -> "Warranties"; NoteDoc.Type.LETTER -> "Letters"; NoteDoc.Type.ID -> "IDs"
    NoteDoc.Type.PHOTO -> "Photos"; else -> "Other"
}

@Composable
private fun FilterChip(label: String, on: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) t.inkLabel else t.text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) t.ink else t.card).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp))
}

@Composable
private fun DocRowItem(d: DocRow, onClick: () -> Unit) {
    val t = LocalTokens.current
    val bmp by produceState<android.graphics.Bitmap?>(null, d.mediaPath) {
        value = d.mediaPath?.let { p -> withContext(Dispatchers.IO) { runCatching {
            if (d.kind == Note.Kind.DOCUMENT) app.brain2.capture.PdfPages.render(File(p), 0, 240) else app.brain2.pipeline.OcrWorker.loadBitmap(File(p), 240)
        }.getOrNull() } }
    }
    val reading = d.type == null && d.text.isBlank()
    val name = if (d.title.isNullOrBlank() && d.merchant.isNullOrBlank()) null else DocNames.of(d.type, d.title, d.merchant)
    val title = name?.title ?: if (reading) "Reading it on this phone…" else shortNoteTitle(d.text).first.ifBlank { "Document" }
    val printed = d.docDate?.let { runCatching { LocalDate.parse(it.take(10)).format(DAY) }.getOrNull() }
    // What it was for, and the amount; the kind is already in the title ("Argos receipt").
    val detail = listOfNotNull(name?.what?.takeIf { it.isNotBlank() } ?: (if (name == null) d.type?.let { NoteDoc.Type.label(it) } ?: kindLabel(d.kind) else null),
        d.total?.takeIf { it.isNotBlank() && !it.equals("null", true) }).joinToString(" · ")
    val appt = d.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }?.takeIf { it.isAfter(LocalDateTime.now()) }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open $title", onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 60.dp, height = 72.dp).clip(RoundedCornerShape(12.dp)).background(t.fill).border(1.dp, t.line, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) {
            val b = bmp
            if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                modifier = Modifier.size(width = 54.dp, height = 66.dp).clip(RoundedCornerShape(8.dp)))
            else Icon(Icons.Outlined.Description, null, tint = t.muted)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (printed != null) "Dated $printed" else "Brain2 ${runCatching { LocalDate.parse(d.noteDate).format(DAY) }.getOrDefault(d.noteDate)}",
                style = MaterialTheme.typography.labelSmall, color = t.faint)
            appt?.let {
                Row(Modifier.padding(top = 4.dp).clip(RoundedCornerShape(50)).background(t.link.copy(alpha = 0.1f)).padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CalendarMonth, null, tint = t.link, modifier = Modifier.size(13.dp)); Spacer(Modifier.width(4.dp))
                    Text("${d.appointmentWhat ?: "Appointment"} · ${it.format(APPT).replace("AM", "am").replace("PM", "pm")}",
                        style = MaterialTheme.typography.labelSmall, color = t.link)
                }
            }
        }
    }
}
