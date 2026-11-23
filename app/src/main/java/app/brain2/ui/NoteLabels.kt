package app.brain2.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.brain2.data.Note
import app.brain2.data.NoteRow
import app.brain2.pipeline.DrainerStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun StatusLine(status: String, factCount: Int) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        when (status) {
            Note.Status.PROCESSED -> Text(
                if (factCount == 0) "Nothing to remember here" else "$factCount ${if (factCount == 1) "thing" else "things"} remembered, on this phone",
                style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            Note.Status.FAILED -> {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(14.dp), tint = c.error); Spacer(Modifier.width(4.dp))
                Text("Couldn't organise this note. Tap to retry.", style = MaterialTheme.typography.labelSmall, color = c.error)
            }
            Note.Status.PENDING_MODEL -> Text("Waiting for the on-device model", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            else -> {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp); Spacer(Modifier.width(6.dp))
                Text(if (status == Note.Status.PROCESSING) "Organising" else "Queued", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            }
        }
    }
}

fun kindIcon(kind: String) = when (kind) {
    Note.Kind.VOICE -> Icons.Outlined.Mic
    Note.Kind.SHARED -> Icons.Outlined.Share
    Note.Kind.PHOTO -> Icons.Outlined.PhotoCamera
    Note.Kind.DOCUMENT -> Icons.Outlined.Description
    else -> Icons.AutoMirrored.Outlined.Notes
}

fun kindLabel(kind: String) = when (kind) {
    Note.Kind.VOICE -> "Voice"; Note.Kind.SHARED -> "Shared"; Note.Kind.PHOTO -> "Photo"; Note.Kind.DOCUMENT -> "Document"; else -> "Note"
}

fun dayLabel(iso: String): String {
    val d = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    val today = LocalDate.now()
    return when (d) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEEE d MMMM" else "EEEE d MMMM yyyy", Locale.UK))
    }
}
