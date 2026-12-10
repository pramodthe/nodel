package app.nodel.home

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.nodel.core.ui.CardRadius
import app.nodel.core.ui.Fur
import app.nodel.core.ui.LocalTokens
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- one way in

/**
 * The front door: one box for everything. Say or type anything (something to keep, a question, a thing for the phone
 * to do) or add a photo; Nodel works out where it goes. Sits at the top of Home.
 */
@Composable
fun TellBox(hint: String, onSend: (String) -> Unit, onListen: () -> Unit, photos: PhotoTaker, onDraftChange: (String) -> Unit = {}) {
    val t = LocalTokens.current
    var draft by rememberSaveable { mutableStateOf("") }
    fun send() { val s = draft.trim(); if (s.isNotEmpty()) { draft = ""; onSend(s) } }
    // The one dark, bold thing on the screen: the way in. Everything else on Home is light.
    // Ink, with the mascot's colours glowing out from behind it (violet under the mascot, blue and pink at the far corner).
    Column(Modifier.fillMaxWidth().shadow(22.dp, CardRadius, ambientColor = Color(0x333D6BFF), spotColor = Color(0x448B5CF6))
        .clip(CardRadius).background(t.ink).drawBehind {
            drawRect(Brush.radialGradient(listOf(Fur.violet.copy(alpha = 0.55f), Color.Transparent), center = Offset(36.dp.toPx(), 34.dp.toPx()), radius = 150.dp.toPx()))
            drawRect(Brush.radialGradient(listOf(Fur.blue.copy(alpha = 0.45f), Color.Transparent), center = Offset(size.width, size.height), radius = 190.dp.toPx()))
            drawRect(Brush.radialGradient(listOf(Fur.pink.copy(alpha = 0.22f), Color.Transparent), center = Offset(size.width * 0.62f, 0f), radius = 120.dp.toPx()))
        }
        .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mascot(54.dp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f).heightIn(min = 28.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) Text("Tell Nodel anything…", style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.92f))
                BasicTextField(draft, { draft = it; onDraftChange(it) }, Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.titleLarge.copy(color = Color.White),
                    cursorBrush = SolidColor(Color.White), maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.62f), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            AttachButton(photos, onDark = true)
            Spacer(Modifier.width(8.dp))
            if (draft.isBlank()) RoundTool(Icons.Outlined.Mic, "Speak to Nodel", onDark = true, onClick = onListen)
            else RoundTool(Icons.Outlined.ArrowUpward, "Send", solid = true, onDark = true) { send() }
        }
    }
}

@Composable
fun RoundTool(icon: ImageVector, label: String, size: Dp = 40.dp, solid: Boolean = false, active: Boolean = false, onDark: Boolean = false, onClick: () -> Unit) {
    val t = LocalTokens.current
    // On the dark box: translucent white discs, and a white one for Send.
    val bg = when { onDark && solid -> Color.White; onDark -> Color.White.copy(alpha = 0.14f); solid -> t.ink; active -> t.link; else -> t.fill }
    val fg = when { onDark && solid -> t.ink; onDark -> Color.White; solid || active -> t.inkLabel; else -> t.text }
    Box(Modifier.size(size).clip(CircleShape).background(bg).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = fg, modifier = Modifier.size(20.dp))
    }
}


/** Camera, photo library or a file. Every photo goes through the same on-phone sorting. */
class PhotoTaker(val camera: () -> Unit, val gallery: () -> Unit, val file: () -> Unit)

@Composable
fun rememberPhotoTaker(onPhoto: (File) -> Unit, onFile: (Uri, String?) -> Unit): PhotoTaker {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Saveable: the camera app can push Nodel out of memory while it's open.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending?.let(::File); pending = null
        if (f != null) { if (ok && f.length() > 0) onPhoto(f) else f.delete() }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val f = newPhoto(ctx)
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } } }.isSuccess
            }
            if (ok) onPhoto(f) else f.delete()
        }
    }
    val doc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) onFile(uri, ctx.contentResolver.getType(uri))
    }
    return remember {
        PhotoTaker(
            camera = { val f = newPhoto(ctx); pending = f.absolutePath; camera.launch(FileProvider.getUriForFile(ctx, "app.nodel.files", f)) },
            gallery = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            file = { doc.launch(arrayOf("application/pdf", "image/*")) },
        )
    }
}

private fun newPhoto(ctx: android.content.Context) = File(File(ctx.filesDir, "photos").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.jpg")

@Composable
fun AttachButton(photos: PhotoTaker, size: Dp = 40.dp, onDark: Boolean = false, icon: ImageVector = Icons.Outlined.PhotoCamera) {
    var menu by remember { mutableStateOf(false) }
    Box {
        RoundTool(icon, "Add a photo", size, onDark = onDark) { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Take a photo") }, leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null) }, onClick = { menu = false; photos.camera() })
            DropdownMenuItem(text = { Text("Choose a photo") }, leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null) }, onClick = { menu = false; photos.gallery() })
            DropdownMenuItem(text = { Text("Add a document") }, leadingIcon = { Icon(Icons.Outlined.Description, null) }, onClick = { menu = false; photos.file() })
        }
    }
}

// ---------------------------------------------------------------- "Nodel it"


@Composable
fun TellChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(t.fill).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = t.text, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
