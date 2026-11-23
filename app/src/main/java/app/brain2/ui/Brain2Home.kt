package app.brain2.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.brain2.R
import app.brain2.data.Note
import app.brain2.data.NoteRow
import app.brain2.pipeline.DrainerStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---------------------------------------------------------------- mascot

/** Brain2's face: the furry mascot, floating gently with a soft glow; still when the system turns animations off. */
@Composable
fun Mascot(size: Dp, modifier: Modifier = Modifier, glow: Boolean = true, thinking: Boolean = false) {
    val ctx = LocalContext.current
    val still = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val tr = rememberInfiniteTransition(label = "mascot")
    val bob by tr.animateFloat(-1f, 1f, infiniteRepeatable(tween(if (thinking) 700 else 2200), RepeatMode.Reverse), label = "bob")
    val pulse by tr.animateFloat(0.85f, 1.1f, infiniteRepeatable(tween(if (thinking) 600 else 2600), RepeatMode.Reverse), label = "glow")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (glow) Box(Modifier.size(size * (if (still) 1f else pulse)).background(
            Brush.radialGradient(listOf(Color(0x553D6BFF), Color(0x338B5CF6), Color.Transparent)), CircleShape))
        Image(painterResource(R.drawable.mascot), "Brain2", contentScale = ContentScale.Fit,
            modifier = Modifier.size(size * 0.82f).offset(y = if (still) 0.dp else (size.value * 0.03f * bob).dp))
    }
}

// ---------------------------------------------------------------- nav

/** Floating white pill (Home · Notes · Memory · You) with the mascot as the assistant button. */
@Composable
fun Brain2NavBar(current: String, onTab: (String) -> Unit, onAssistant: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).shadow(20.dp, RoundedCornerShape(50), ambientColor = Color(0x14000000), spotColor = Color(0x2216181D))
            .clip(RoundedCornerShape(50)).background(t.card).padding(5.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            NavItem("Home", Icons.Outlined.Home, current == "timeline") { onTab("timeline") }
            NavItem("Notes", Icons.AutoMirrored.Outlined.Notes, current == "notes" || current == "detail") { onTab("notes") }
            NavItem("Memory", Icons.Outlined.Hub, current == "memory" || current == "entity") { onTab("memory") }
            NavItem("You", Icons.Outlined.Person, current == "settings") { onTab("settings") }
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.shadow(20.dp, CircleShape, ambientColor = Color(0x223D6BFF), spotColor = Color(0x553D6BFF)).size(60.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF5B8CFF), Color(0xFF8B5CF6))))
            .clickable(onClickLabel = "Talk to Brain2", onClick = onAssistant), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.mascot), "Talk to Brain2", modifier = Modifier.size(46.dp).offset(y = 3.dp))
        }
    }
}

@Composable
private fun NavItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(if (selected) t.ink else t.card).clickable(onClickLabel = label, onClick = onClick)
        .padding(horizontal = if (selected) 14.dp else 12.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, label, tint = if (selected) t.inkLabel else t.text, modifier = Modifier.size(22.dp))
        if (selected) { Spacer(Modifier.width(8.dp)); Text(label, style = MaterialTheme.typography.labelLarge, color = t.inkLabel) }
    }
}

// ---------------------------------------------------------------- shared bits

@Composable
fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.size(48.dp).clip(CircleShape).background(t.card).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = t.text, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null) Text(action, style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.clickable(onClick = onAction))
    }
}

/** A coloured icon circle, the way the references mark each kind of thing. */
@Composable
fun IconDisc(icon: ImageVector, tint: Color, size: Dp = 44.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.48f))
    }
}

fun noteTitle(text: String): Pair<String, String> {
    // A multi-page document's text starts with "Page 1": that is not a title.
    val t = text.trim().replace(Regex("^Page \\d+\\s*\\n"), "")
    val end = Regex("[.!?\\n]").find(t)?.range?.first?.takeIf { it in 12..90 } ?: minOf(t.length, 60)
    val title = t.take(end).trim().trimEnd(',', ';', ':')
    return title to t.drop(end).trimStart('.', '!', '?', ' ', '\n')
}

private fun kindTint(kind: String, t: Brain2Tokens) = when (kind) {
    Note.Kind.VOICE -> t.violet; Note.Kind.PHOTO -> t.amber; Note.Kind.SHARED -> t.mint; else -> t.link
}

// ---------------------------------------------------------------- home

/** Home: greeting, the assistant card, quick capture, today's brief, recent notes. */
@Composable
fun HomeScreen(
    notes: List<NoteRow>, outstanding: Int, drainer: DrainerStatus, factCount: Int, spans: Map<Long, List<IntRange>>,
    onOpen: (Long) -> Unit, onAssistant: () -> Unit, onSpeak: () -> Unit, onWrite: () -> Unit, onPhoto: () -> Unit,
    onAllNotes: () -> Unit, onLedger: () -> Unit, onMenu: Map<String, () -> Unit>, brief: @Composable () -> Unit,
) {
    val t = LocalTokens.current
    var menu by remember { mutableStateOf(false) }
    val now = LocalTime.now()
    val greet = when { now.hour < 12 -> "Good morning"; now.hour < 18 -> "Good afternoon"; else -> "Good evening" }
    LazyColumn(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(46.dp, glow = false) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(greet, style = MaterialTheme.typography.bodyMedium, color = t.muted)
                    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMM", Locale.UK)), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                }
                RoundButton(Icons.Outlined.Lock, "What left this phone", onLedger)
                Spacer(Modifier.width(8.dp))
                Box {
                    RoundButton(Icons.Outlined.MoreHoriz, "More") { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        onMenu.forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; action() }) }
                    }
                }
            }
            // Two-tone headline, the way the references carry weight.
            Text(buildAnnotatedString {
                append("Your life, ")
                withStyle(SpanStyle(color = t.faint)) { append("remembered and ") }
                append("private.")
            }, style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 26.dp, bottom = 22.dp))

            // The assistant card: tap to talk, mic to speak a note.
            Row(Modifier.fillMaxWidth().softCard(t).border(BorderStroke(1.5.dp, Brush.linearGradient(listOf(Color(0x663D6BFF), Color(0x558B5CF6), Color(0x2210B981)))), CardRadius)
                .clickable(onClick = onAssistant).padding(start = 12.dp, end = 14.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Mascot(64.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Ask Brain2", style = MaterialTheme.typography.titleMedium)
                    Text(if (outstanding > 0) "Organising $outstanding ${if (outstanding == 1) "note" else "notes"}…" else "Find, remind, plan. $factCount memories on this phone.",
                        style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2)
                }
                Box(Modifier.size(52.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF5B8CFF), Color(0xFF3D6BFF))))
                    .clickable(onClickLabel = "Speak a note", onClick = onSpeak), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Mic, "Speak a note", tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
            // Quick capture
            Row(Modifier.fillMaxWidth().padding(top = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickChip(Icons.Outlined.Edit, "Write a note", t.link, onWrite)
                QuickChip(Icons.Outlined.PhotoCamera, "Add a photo", t.amber, onPhoto)
                QuickChip(Icons.Outlined.Mic, "Speak", t.violet, onSpeak)
            }
        }
        item { brief() }
        if (notes.isNotEmpty()) {
            item { SectionHeader("Recent notes", "View all", onAllNotes) }
            notes.take(3).forEach { n -> item(key = n.id) { NoteCard(n, spans[n.id].orEmpty(), Modifier.padding(bottom = 12.dp)) { onOpen(n.id) } } }
        } else item {
            Column(Modifier.fillMaxWidth().padding(top = 20.dp).softCard(t).padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Say or write anything", style = MaterialTheme.typography.titleLarge)
                Text("No titles, no folders. Brain2 organises it on this phone, and you can ask about it later.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                onMenu["Load Maya's demo memory"]?.let { Text("Load Maya's demo memory", style = MaterialTheme.typography.labelLarge, color = t.link, modifier = Modifier.clickable(onClick = it)) }
            }
        }
    }
}

@Composable
private fun QuickChip(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(t.card).clickable(onClick = onClick).padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconDisc(icon, tint, 34.dp); Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** A note as a white card: kind, time, a title from its first sentence, the rest with Brain2's highlights. */
@Composable
fun NoteCard(n: NoteRow, spans: List<IntRange>, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    val (title, rest) = noteTitle(n.text)
    val shift = n.text.trim().length - rest.length
    Column(modifier.fillMaxWidth().softCard(t).clickable(onClick = onClick).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconDisc(kindIcon(n.kind), kindTint(n.kind, t), 36.dp)
            Spacer(Modifier.width(10.dp))
            Text("${kindLabel(n.kind)} · ${Instant.ofEpochMilli(n.createdAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", Locale.UK)).lowercase()}",
                style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.weight(1f))
            Icon(Icons.Outlined.ChevronRight, null, tint = t.faint, modifier = Modifier.size(20.dp))
        }
        n.mediaPath?.takeIf { n.kind == Note.Kind.PHOTO }?.let { PhotoView(it, maxHeight = 150.dp, maxSide = 512) }
        if (n.text.isBlank()) Text(if (n.kind == Note.Kind.PHOTO) "Reading the photo…" else "Transcribing…", style = MaterialTheme.typography.bodyLarge, color = t.muted)
        else {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (rest.isNotBlank()) HighlightedWords(rest, spans.map { (it.first - shift)..(it.last - shift) }.filter { it.last > 0 }, maxLines = 2,
                style = MaterialTheme.typography.bodyMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (n.status) {
                Note.Status.PROCESSED -> Pill(if (n.factCount == 0) "Nothing to remember" else "${n.factCount} remembered", t.fill, t.muted)
                Note.Status.FAILED -> Pill("Couldn't organise · tap to retry", t.dangerBg, t.danger)
                else -> { CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp); Spacer(Modifier.width(6.dp))
                    Text("Organising on this phone", style = MaterialTheme.typography.bodySmall, color = t.muted) }
            }
        }
    }
}

@Composable
fun Pill(text: String, bg: Color, fg: Color) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = fg, modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 12.dp, vertical = 6.dp))
}

// ---------------------------------------------------------------- notes

@Composable
fun NotesScreen(notes: List<NoteRow>, spans: Map<Long, List<IntRange>>, onOpen: (Long) -> Unit, onWrite: () -> Unit) {
    val t = LocalTokens.current
    LazyColumn(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notes", style = MaterialTheme.typography.displaySmall)
                    Text("${notes.size} notes, organised on this phone", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                }
                RoundButton(Icons.Outlined.Edit, "Write a note", onWrite)
            }
        }
        notes.groupBy { it.noteDate }.forEach { (date, day) ->
            item(key = "h-$date") { SectionHeader(dayLabel(date)) }
            day.forEach { n -> item(key = n.id) { NoteCard(n, spans[n.id].orEmpty(), Modifier.padding(bottom = 12.dp)) { onOpen(n.id) } } }
        }
    }
}
