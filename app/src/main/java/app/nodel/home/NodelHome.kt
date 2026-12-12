package app.nodel.home

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.height
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.nodel.R
import app.nodel.core.data.Note
import app.nodel.core.data.NoteRow
import app.nodel.core.ui.HighlightedWords
import app.nodel.core.ui.IconDisc
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.softCard
import app.nodel.notes.PhotoView
import app.nodel.notes.kindIcon
import app.nodel.notes.kindLabel
import app.nodel.notes.kindTint
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The four tabs of the bottom bar (Home, Notes, Health, You); the assistant is the round mascot button beside it. */
val TABS_MAIN = listOf("timeline", "notes", "health", "settings")

// ---------------------------------------------------------------- mascot

/**
 * Nodel's mascot, a small robot astronaut (`art/mascot/`). Larger than 40 dp: the whole mascot, breathing and blinking
 * (its looping idle animation, or "think" while [thinking]) over a soft glow; the still picture when the system turns
 * animations off. 40 dp or less (beside a reply, in a pill): its head on the logo's disc ([MascotHead]), which reads at
 * that size where the whole mascot would be a smudge.
 */
@Composable
fun Mascot(size: Dp, modifier: Modifier = Modifier, glow: Boolean = true, thinking: Boolean = false) {
    if (size <= 40.dp) { MascotHead(size, modifier); return }
    val ctx = LocalContext.current
    val still = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val pulse by rememberInfiniteTransition(label = "mascot")
        .animateFloat(0.85f, 1.1f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "glow")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (glow) Box(Modifier.size(size * (if (still) 1f else pulse)).background(
            Brush.radialGradient(listOf(Color(0x553D6BFF), Color(0x33F2A9BE), Color.Transparent)), CircleShape))
        val body = Modifier.size(size * 0.86f)
        if (still) Image(painterResource(R.drawable.mascot), "Nodel", contentScale = ContentScale.Fit, modifier = body)
        else MascotClip(if (thinking) R.drawable.mascot_anim_think else R.drawable.mascot_anim_idle, body)
    }
}

/** Nodel's head on the logo's disc, as on the app icon: Ask's mark beside a reply, the Ask button, small avatars. */
@Composable
fun MascotHead(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(LogoDisc), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.mascot_avatar), "Nodel", contentScale = ContentScale.Fit, modifier = Modifier.size(size * 0.86f))
    }
}

/** The disc behind Nodel's head: sky blue into pink, the app icon's background. */
private val LogoDisc = Brush.linearGradient(listOf(Color(0xFF63AEF5), Color(0xFFF2A9BE)))

// One of the mascot's animated WebPs, looping. ImageDecoder gives an AnimatedImageDrawable, which decodes a frame at a
// time; it is stopped when it leaves the screen.
@Composable
private fun MascotClip(@androidx.annotation.DrawableRes clip: Int, modifier: Modifier) {
    val resources = LocalContext.current.resources
    val drawable = remember(clip) {
        android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(resources, clip))
    }
    DisposableEffect(drawable) {
        val animated = drawable as? android.graphics.drawable.AnimatedImageDrawable
        animated?.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
        animated?.start()
        onDispose { animated?.stop() }
    }
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { android.widget.ImageView(it).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; contentDescription = "Nodel" } },
        update = { it.setImageDrawable(drawable) }, modifier = modifier)
}

// ---------------------------------------------------------------- nav

/**
 * The bottom bar: four tabs in a white pill, each with its name under its icon, and Ask beside it on the right — Nodel's head on
 * the logo's disc, ringed in white. Ask opens its own page, so it sits apart from the tabs.
 */
@Composable
fun NodelNavBar(current: String, onTab: (String) -> Unit, onAssistant: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).shadow(20.dp, RoundedCornerShape(50), ambientColor = Color(0x14000000), spotColor = Color(0x2216181D))
            .clip(RoundedCornerShape(50)).background(t.card).padding(5.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            NavItem("Home", Icons.Outlined.Home, current == "timeline") { onTab("timeline") }
            NavItem("Notes", Icons.AutoMirrored.Outlined.Notes, current == "notes") { onTab("notes") }
            NavItem("Health", Icons.Outlined.FavoriteBorder, current == "health") { onTab("health") }
            NavItem("You", Icons.Outlined.Person, current == "settings") { onTab("settings") }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.clickable(role = Role.Button, onClickLabel = "Ask Nodel", onClick = onAssistant), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.shadow(16.dp, CircleShape, ambientColor = Color(0x223D6BFF), spotColor = Color(0x553D6BFF)).size(56.dp).clip(CircleShape)
                .background(Color.White).padding(3.dp), contentAlignment = Alignment.Center) {
                MascotHead(50.dp)
            }
            Text("Ask", style = MaterialTheme.typography.labelSmall, color = t.text, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/**
 * A tab. The current one is an ink pill with its icon and name side by side; the others are their icon alone, a little
 * narrower, with the name read out by TalkBack. (Every tab labelled under its icon read as a busier bar.)
 */
@Composable
private fun androidx.compose.foundation.layout.RowScope.NavItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    val bg by androidx.compose.animation.animateColorAsState(if (selected) t.ink else t.card, tween(220), label = "tab")
    val fg by androidx.compose.animation.animateColorAsState(if (selected) t.inkLabel else t.text, tween(220), label = "tabLabel")
    val width by androidx.compose.animation.core.animateFloatAsState(if (selected) 1.9f else 1f, tween(220), label = "tabWidth")
    Row(Modifier.weight(width).height(48.dp).clip(RoundedCornerShape(50)).background(bg)
        .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
        .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = fg, modifier = Modifier.requiredSize(22.dp))
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, softWrap = false)
        }
    }
}

private val ABBREV = Regex("(?i)(?:^|\\s)(?:dr|mr|mrs|ms|mx|prof|st|no|vs|etc|e\\.g|i\\.e|approx|appt|dept|est|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)$")

/** Where sentences end: . ! ? or a line break, but not the full stop of an abbreviation or a decimal number ("Dr.", "2.5"). */
private fun sentenceEnds(t: String): Sequence<Int> = Regex("[.!?\\n]").findAll(t).map { it.range.first }.filter { i ->
    t[i] != '.' || (!ABBREV.containsMatchIn(t.substring(0, i)) && !(i > 0 && t[i - 1].isDigit() && i + 1 < t.length && t[i + 1].isDigit()))
}

/**
 * A title short enough for one line of a list (about 28 characters): the first sentence if it fits, else words up to
 * the limit, never ending on "and" / "the"; the rest of the note follows as the second line.
 */
fun shortNoteTitle(text: String, max: Int = 26): Pair<String, String> {
    val t = text.trim().replace(Regex("^Page \\d+\\s*\\n"), "").replace(Regex("\\s+"), " ")
    val sentence = sentenceEnds(t).firstOrNull { it in 6..max }
    var end = sentence ?: if (t.length <= max) t.length else t.lastIndexOf(' ', max).takeIf { it >= 12 } ?: max
    var title = t.take(end).trim().trimEnd(',', ';', ':', '-')
    if (sentence == null && end < t.length) {
        val weak = Regex("\\s+(?:and|or|but|the|a|an|to|of|for|with|at|in|on|is|was|my|her|his|their|our|that|so)$", RegexOption.IGNORE_CASE)
        while (weak.containsMatchIn(title)) title = title.replace(weak, "")
        end = title.length
    }
    return title.replaceFirstChar { it.uppercase() } to t.drop(end).trimStart('.', '!', '?', ' ').trim()
}

fun noteTitle(text: String): Pair<String, String> {
    // A multi-page document's text starts with "Page 1": that is not a title.
    val t = text.trim().replace(Regex("^Page \\d+\\s*\\n"), "")
    // The first sentence end that makes a title of 12–90 characters ("Mum called." is too short; take the next one);
    // otherwise cut at a word boundary, never inside a word ("…visit on t" / "he 29th.").
    val end = sentenceEnds(t).firstOrNull { it in 12..90 }
        ?: if (t.length <= 60) t.length else t.lastIndexOf(' ', 60).takeIf { it >= 20 } ?: 60
    val title = t.take(end).trim().trimEnd(',', ';', ':').replaceFirstChar { it.uppercase() }
    return title to t.drop(end).trimStart('.', '!', '?', ' ', '\n')
}


// ---------------------------------------------------------------- home

/** A note as a white card: kind, time, a title from its first sentence, the rest with Nodel's highlights. */
@Composable
fun NoteCard(n: NoteRow, spans: List<IntRange>, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    val (title, rest) = noteTitle(n.text)
    val shift = n.text.trim().length - rest.length
    Column(modifier.fillMaxWidth().softCard(t).clickable(role = Role.Button, onClick = onClick).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                Note.Status.PROCESSED -> Pill("Organised", t.fill, t.muted)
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

