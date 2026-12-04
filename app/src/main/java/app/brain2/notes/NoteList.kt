package app.brain2.notes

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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.brain2.core.data.DocTitle
import app.brain2.core.data.Note
import app.brain2.core.data.NoteRow
import app.brain2.core.ui.ActionPill
import app.brain2.core.ui.Fur
import app.brain2.core.ui.IconDisc
import app.brain2.core.ui.Brain2Tokens
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.flatCard
import app.brain2.core.ui.pageWash
import app.brain2.home.shortNoteTitle
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The title a note shows in lists: a photo or document's own title (from NoteDoc), else its first sentence. */
fun listTitle(n: NoteRow, doc: DocTitle?): Pair<String, String> {
    if (doc != null && (doc.title.isNotBlank() || doc.merchant != null)) return DocNames.of(doc.type, doc.title, doc.merchant).let { it.title to it.what }
    if (n.text.isBlank()) return (if (n.kind == Note.Kind.PHOTO || n.kind == Note.Kind.DOCUMENT) "Reading it on this phone…" else "Transcribing…") to ""
    val (title, rest) = shortNoteTitle(n.text)
    if (rest.isEmpty()) return title to rest
    // Cut in the middle of a sentence (a voice note with no full stops): the second line starts with "…", so it reads
    // as the rest of the first and not as a new thought. The title is left alone, so it still fits on one line.
    val norm = n.text.trim().replace(Regex("\\s+"), " ")
    val before = norm.dropLast(rest.length).trimEnd().lastOrNull()
    return if (norm.endsWith(rest) && before != null && before !in ".!?") title to "…$rest" else title to rest
}

private val CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)
fun timeOf(n: NoteRow): String = Instant.ofEpochMilli(n.createdAt).atZone(ZoneId.systemDefault()).format(CLOCK).lowercase()

/** A small square preview: the photo or the PDF's first page; otherwise the kind's icon. */
@Composable
fun NoteThumb(n: NoteRow, size: androidx.compose.ui.unit.Dp = 48.dp, paper: Boolean = n.kind == Note.Kind.DOCUMENT) {
    val t = LocalTokens.current
    val visual = n.mediaPath != null && (n.kind == Note.Kind.PHOTO || n.kind == Note.Kind.DOCUMENT)
    val bmp by produceState<android.graphics.Bitmap?>(null, n.mediaPath) {
        if (visual) value = withContext(Dispatchers.IO) { runCatching {
            if (n.kind == Note.Kind.DOCUMENT) app.brain2.capture.PdfPages.render(File(n.mediaPath!!), 0, 200)
            else app.brain2.pipeline.OcrWorker.loadBitmap(File(n.mediaPath!!), 200)
        }.getOrNull() }
    }
    val b = bmp
    if (b != null) Box(Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(t.fill)
        .border(1.dp, t.line, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
        // Paper (receipts, letters) is mostly white: inset it on a tinted tile so it reads as a thumbnail, not noise.
        // A receipt or letter: its top (the shop or sender) reads best; a photo: its middle.
        Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, alignment = if (paper) Alignment.TopCenter else Alignment.Center,
            modifier = Modifier.size(size - 10.dp).clip(RoundedCornerShape(8.dp)))
    }
    else IconDisc(kindIcon(n.kind), kindTint(n.kind, t), size)
}

fun kindTint(kind: String, t: Brain2Tokens) = when (kind) {
    Note.Kind.VOICE -> t.violet; Note.Kind.PHOTO -> t.amber; Note.Kind.SHARED -> t.mint; Note.Kind.DOCUMENT -> t.danger; else -> t.link
}

/** One note as a compact row: preview, title, one line of detail, time, and a status mark only when it needs attention. */
@Composable
fun NoteListRow(n: NoteRow, doc: DocTitle?, onClick: () -> Unit) {
    val t = LocalTokens.current
    val (title, rest) = listTitle(n, doc)
    val detail = when {
        doc != null -> rest
        rest.isNotBlank() -> rest.replace('\n', ' ')
        else -> kindLabel(n.kind)
    }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        NoteThumb(n, paper = doc != null && doc.type != app.brain2.core.data.NoteDoc.Type.PHOTO)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(timeOf(n), style = MaterialTheme.typography.labelSmall, color = t.faint)
            when (n.status) {
                Note.Status.PROCESSED -> {}
                Note.Status.FAILED -> Text("Retry", style = MaterialTheme.typography.labelSmall, color = t.danger)
                else -> CircularProgressIndicator(Modifier.padding(top = 4.dp).size(10.dp), strokeWidth = 1.5.dp)
            }
        }
    }
}

private fun NoteDocLabel(type: String) = app.brain2.core.data.NoteDoc.Type.label(type)

/** Rows grouped in one white card, with hairlines between them (the iOS grouped-list pattern). */
@Composable
fun NoteGroup(rows: List<NoteRow>, docs: Map<Long, DocTitle>, onOpen: (Long) -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().flatCard(t).padding(vertical = 4.dp)) {
        rows.forEachIndexed { i, n ->
            NoteListRow(n, docs[n.id]) { onOpen(n.id) }
            if (i < rows.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 74.dp).height(1.dp).background(t.line))
        }
    }
}

private enum class Filter(val label: String, val kinds: Set<String>?) {
    ALL("All", null), WRITTEN("Written", setOf(Note.Kind.TEXT, Note.Kind.SHARED)), VOICE("Voice", setOf(Note.Kind.VOICE)),
    PHOTOS("Photos", setOf(Note.Kind.PHOTO)), DOCUMENTS("Documents", setOf(Note.Kind.DOCUMENT)),
}

/** Notes: search, filter by kind, and every note as a compact row grouped by day. */
@Composable
fun NotesScreen(notes: List<NoteRow>, docs: Map<Long, DocTitle>, onOpen: (Long) -> Unit, onWrite: () -> Unit) {
    val t = LocalTokens.current
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    val shown = remember(notes, docs, query, filter) {
        val q = query.trim().lowercase()
        notes.filter { n -> (filter.kinds == null || n.kind in filter.kinds!!) &&
            (q.isEmpty() || n.text.lowercase().contains(q) || docs[n.id]?.title?.lowercase()?.contains(q) == true) }
    }
    val present = remember(notes) { notes.map { it.kind }.toSet() }
    LazyColumn(Modifier.fillMaxSize().pageWash(t, Fur.notes).statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notes", style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
                    Text("${notes.size} notes on this phone", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                }
                ActionPill(Icons.Outlined.Add, "New note", onWrite)
            }
            Row(Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(t.card).padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Search, null, tint = t.muted, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search your notes", style = MaterialTheme.typography.bodyLarge, color = t.faint)
                    BasicTextField(query, { query = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text),
                        cursorBrush = SolidColor(t.link), modifier = Modifier.fillMaxWidth())
                }
                if (query.isNotEmpty()) Icon(Icons.Outlined.Close, "Clear", tint = t.muted, modifier = Modifier.size(20.dp).clickable(role = Role.Button) { query = "" })
            }
            LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Filter.entries.filter { it.kinds == null || it.kinds.any { k -> k in present } }) { f ->
                    Text(f.label, style = MaterialTheme.typography.labelLarge, color = if (filter == f) t.inkLabel else t.text,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (filter == f) t.ink else t.card).clickable(role = Role.Button) { filter = f }
                            .padding(horizontal = 16.dp, vertical = 9.dp))
                }
            }
        }
        if (shown.isEmpty()) item {
            Text(if (query.isNotBlank()) "No notes mention “${query.trim()}”. Ask Brain2 instead: it also searches by meaning."
                else "Nothing here yet.", style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.padding(top = 28.dp))
        }
        shown.groupBy { it.noteDate }.forEach { (date, day) ->
            item(key = "h-$date") {
                Text(dayLabel(date), style = MaterialTheme.typography.titleSmall, color = t.muted, modifier = Modifier.padding(top = 22.dp, bottom = 8.dp, start = 4.dp))
            }
            item(key = "g-$date") { NoteGroup(day, docs, onOpen) }
        }
    }
}
