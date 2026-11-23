package app.brain2.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.brain2.AppGraph
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/** The four tabs of the bottom bar (Home, Notes, Memory, You); the assistant is the round mascot button beside it. */
val TABS_MAIN = listOf("timeline", "notes", "memory", "settings")

/** Capture: one place for the three ways in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureSheet(graph: AppGraph, onDismiss: () -> Unit, onSpeak: () -> Unit, onWrite: () -> Unit, onPhoto: (Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending
        if (ok && f != null) scope.launch { onPhoto(graph.notes.addPhotoFile(f, LocalDate.now())) } else f?.delete()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch { onPhoto(graph.notes.addPhoto(uri, LocalDate.now())) }
    }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch { onPhoto(graph.notes.addFile(uri, ctx.contentResolver.getType(uri), LocalDate.now())) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = LocalTokens.current.card) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            Text("Keep something", style = MaterialTheme.typography.headlineSmall)
            Text("No titles, no folders. Brain2 organises it on this phone.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            CaptureRow(Icons.Outlined.Mic, "Speak", "Say it; Brain2 writes it down") { onDismiss(); onSpeak() }
            CaptureRow(Icons.AutoMirrored.Outlined.Notes, "Write", "A thought, a promise, what happened") { onDismiss(); onWrite() }
            CaptureRow(Icons.Outlined.PhotoCamera, "Take a photo", "A receipt, a letter, a whiteboard") {
                val f = File(File(ctx.filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.jpg")
                pending = f; camera.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f))
            }
            CaptureRow(Icons.Outlined.PhotoLibrary, "Choose a photo", "From your gallery") {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            CaptureRow(Icons.Outlined.Description, "Add a document", "A PDF or a scan: a letter, a bill, a ticket") {
                docPicker.launch(arrayOf("application/pdf", "image/*"))
            }
        }
    }
}

@Composable
private fun CaptureRow(icon: ImageVector, title: String, hint: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(LocalTokens.current.theirs), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = LocalTokens.current.text, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

/** The user's own words, with the exact phrases Brain2 relied on highlighted. */
@Composable
fun HighlightedWords(text: String, spans: List<IntRange>, modifier: Modifier = Modifier, style: TextStyle = WordsStyle, maxLines: Int = Int.MAX_VALUE) {
    val ink = LocalBrain2Ink.current
    val annotated = remember(text, spans, ink) { highlight(text, spans, SpanStyle(background = ink.highlighter, color = ink.onHighlighter)) }
    Text(annotated, modifier, style = style, color = MaterialTheme.colorScheme.onSurface, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

fun highlight(text: String, spans: List<IntRange>, mark: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(text)
    // Merge overlapping spans so marks read as single strokes.
    spans.map { it.first.coerceIn(0, text.length)..it.last.coerceIn(0, text.length) }.filter { it.last > it.first }
        .sortedBy { it.first }.fold(mutableListOf<IntRange>()) { acc, r ->
            val last = acc.lastOrNull()
            if (last != null && r.first <= last.last) acc[acc.lastIndex] = last.first..maxOf(last.last, r.last) else acc += r
            acc
        }.forEach { addStyle(mark, it.first, it.last) }
}
