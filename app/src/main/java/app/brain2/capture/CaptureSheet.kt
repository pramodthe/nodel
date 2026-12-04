package app.brain2.capture

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.brain2.AppGraph
import app.brain2.core.ui.LocalTokens
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.launch

/** Capture: one place for the three ways in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureSheet(graph: AppGraph, onDismiss: () -> Unit, onSpeak: () -> Unit, onWrite: () -> Unit, onPhoto: (Long) -> Unit, onMeal: () -> Unit = {}) {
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
    // Opens at full height: all six ways in are visible at once, none hidden under the system buttons.
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = LocalTokens.current.card,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 12.dp)) {
            Text("Keep something", style = MaterialTheme.typography.headlineSmall)
            Text("No titles, no folders. Brain2 organises it on this phone.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            CaptureRow(Icons.Outlined.Mic, "Speak", "Say it; Brain2 writes it down") { onDismiss(); onSpeak() }
            CaptureRow(Icons.AutoMirrored.Outlined.Notes, "Write", "A thought, a promise, what happened") { onDismiss(); onWrite() }
            CaptureRow(Icons.Outlined.PhotoCamera, "Take a photo", "A receipt, a letter, a whiteboard") {
                val f = File(File(ctx.filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.jpg")
                pending = f; camera.launch(FileProvider.getUriForFile(ctx, "app.brain2.files", f))
            }
            CaptureRow(Icons.Outlined.PhotoLibrary, "Choose a photo", "From your gallery") {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            CaptureRow(Icons.Outlined.Restaurant, "Log a meal", "Snap your plate or say what you ate; Brain2 estimates the calories") { onMeal() }
            CaptureRow(Icons.Outlined.Description, "Add a document", "A PDF or a scan: a letter, a bill, a ticket") {
                docPicker.launch(arrayOf("application/pdf", "image/*"))
            }
        }
    }
}

@Composable
private fun CaptureRow(icon: ImageVector, title: String, hint: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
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
