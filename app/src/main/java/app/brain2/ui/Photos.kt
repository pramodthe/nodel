package app.brain2.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.brain2.AppGraph
import app.brain2.pipeline.OcrWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** Photo capture (R13.1): camera into private storage, or the system photo picker (no storage permission needed). */
@Composable
fun PhotoButton(graph: AppGraph, onCreated: (Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending
        if (ok && f != null) scope.launch { onCreated(graph.notes.addPhotoFile(f, LocalDate.now())) } else f?.delete()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch { onCreated(graph.notes.addPhoto(uri, LocalDate.now())) }
    }
    SmallFloatingActionButton(onClick = { menu = true }, containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
        Icon(Icons.Outlined.PhotoCamera, "Add a photo")
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Take a photo") }, leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null) }, onClick = {
                menu = false
                val f = File(File(ctx.filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.jpg")
                pending = f
                camera.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f))
            })
            DropdownMenuItem(text = { Text("Choose from gallery") }, leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null) }, onClick = {
                menu = false
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            })
        }
    }
}

@Composable
fun PhotoView(path: String, maxHeight: Dp = 320.dp, maxSide: Int = 1024) {
    val bmp by produceState<android.graphics.Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { runCatching { OcrWorker.loadBitmap(File(path), maxSide) }.getOrNull() }
    }
    bmp?.let {
        Image(it.asImageBitmap(), contentDescription = "Photo", contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight).clip(MaterialTheme.shapes.medium))
    }
}
