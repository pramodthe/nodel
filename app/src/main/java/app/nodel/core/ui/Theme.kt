package app.nodel.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodel.R

/*
 * Nodel's design system (v3): a light grey canvas (#F2F3F5), white cards with 28 dp corners and a soft shadow, ink
 * (#16181D) for text, pills and the current tab, one blue accent (#2F5BEA) for the assistant and links, and violet /
 * amber / mint / red for kinds of things. Colour goes on the page and in icons, never on a card. Inter throughout;
 * large two-tone headlines. Light only.
 */
data class NodelTokens(
    val canvas: Color = Color(0xFFF2F3F5),       // light grey page
    val card: Color = Color(0xFFFFFFFF),         // white cards, 28 dp corners, soft shadow
    val text: Color = Color(0xFF16181D),
    val muted: Color = Color(0xFF595E66),        // secondary text: 5.8:1 on the canvas
    val faint: Color = Color(0xFF696E76),        // quietest text that still passes 4.5:1 on the canvas
    val line: Color = Color(0xFFE1E4E9),         // hairlines: card edges and dividers, visible against the canvas
    val fill: Color = Color(0xFFF2F3F5),         // tiles and chips inside white cards
    val fill2: Color = Color(0xFFE6E8EC),
    val theirs: Color = Color(0xFFFFFFFF),       // the card for something Nodel asks you to check before it acts
    val mine: Color = Color(0xFF16181D),         // your lines in Live are ink
    val ink: Color = Color(0xFF16181D),          // solid pills, current tab
    val inkLabel: Color = Color.White,
    val link: Color = Color(0xFF2F5BEA),         // the accent: assistant, links, focus (4.9:1 on the canvas)
    val ok: Color = Color(0xFF177A43),
    val danger: Color = Color(0xFFC9302F),
    val dangerBg: Color = Color(0xFFFDECEC),
    val highlight: Color = Color(0xFFFFF1B8),    // the exact words of yours Nodel relied on
    val violet: Color = Color(0xFF8B5CF6),
    val amber: Color = Color(0xFFF59E0B),
    val mint: Color = Color(0xFF10B981),
)

/**
 * Where everything Nodel says in Ask starts: right of its 30 dp mark and an 8 dp gap. Cards without the mark (screens,
 * to-dos, documents) are indented by this, so Nodel's whole reply reads as one column with one left and one right edge.
 */
val ReplyIndent = 38.dp

/**
 * Ask's page: pink and lavender washed soft across the top, fading down into a warm white, so replies can sit on it
 * with nothing behind them.
 */
fun Modifier.askWash() = this.drawBehind {
    val base = Color(0xFFFAF9F8)
    drawRect(base)
    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFFECE6F3), base), endY = size.height * 0.48f))
    drawRect(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0xFFF3CFE2), Color(0x00F3CFE2)),
        center = androidx.compose.ui.geometry.Offset(0f, size.height * 0.14f), radius = size.width * 0.9f))
    drawRect(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0xFFD6DDF7), Color(0x00D6DDF7)),
        center = androidx.compose.ui.geometry.Offset(size.width, 0f), radius = size.width * 0.95f))
}

/** Corner radius for cards ("Apple-round"), and the soft card shadow. */
val CardRadius = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
fun Modifier.softCard(t: NodelTokens = NodelTokens()) = this
    .shadow(18.dp, CardRadius, ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D))
    .clip(CardRadius).background(t.card)

/**
 * The quiet surface: lists, settings, places to go. Flat white with a hairline and smaller corners, so the one raised
 * card on a screen (today's numbers, the thing to act on) is where the eye lands.
 */
val FlatRadius = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
fun Modifier.flatCard(t: NodelTokens = NodelTokens()) = this
    .clip(FlatRadius).background(t.card).border(1.dp, t.line, FlatRadius)

/**
 * The mascot's fur as washes. Each part of Nodel has its own colours, drawn soft across the top of its page, so the
 * colour tells you where you are. Only pages are washed: cards stay plain white, so they stand clear of the page.
 */
object Fur {
    val sky = Color(0xFF5AA9F8); val blue = Color(0xFF3D6BFF); val violet = Color(0xFF8B5CF6)
    val pink = Color(0xFFF472B6); val mint = Color(0xFF10B981); val amber = Color(0xFFF59E0B)
    val home = listOf(blue, violet, pink)
    val notes = listOf(sky, blue)
    val documents = listOf(mint, sky)
    val health = listOf(mint, sky)
    val todos = listOf(amber, pink)
    val memory = listOf(violet, blue)
    val reflect = listOf(blue, violet, mint)
    val you = listOf(violet, pink)
    val privacy = listOf(mint, blue)
    val welcome = listOf(sky, violet, pink, mint)
}

/** The page's background: the canvas, with its colours washed soft across the top and fading down into it. */
fun Modifier.pageWash(t: NodelTokens, colors: List<Color>, strength: Float = 0.22f) = this.drawBehind {
    drawRect(t.canvas)
    val h = minOf(size.height, 380.dp.toPx())
    drawRect(androidx.compose.ui.graphics.Brush.linearGradient(colors.map { it.copy(alpha = strength) },
        start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset(size.width, h * 0.7f)),
        size = androidx.compose.ui.geometry.Size(size.width, h))
    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(t.canvas.copy(alpha = 0f), t.canvas), startY = h * 0.25f, endY = h),
        size = androidx.compose.ui.geometry.Size(size.width, h))
}

/**
 * A card that answers your finger: it gives a little while pressed and springs back. Doesn't take the touch, so the
 * card's own tap (and the list's scroll) still work.
 */
fun Modifier.pressBounce() = this.composed {
    var pressed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val s by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.97f else 1f,
        androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 600f), label = "press")
    this.graphicsLayer { scaleX = s; scaleY = s }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false); pressed = true
            waitForUpOrCancellation(); pressed = false
        }
    }
}

val LocalTokens = staticCompositionLocalOf { NodelTokens() }

/** Nodel-specific marks used by older screens (kept for source compatibility). */
data class NodelInk(val highlighter: Color, val onHighlighter: Color, val margin: Color, val rule: Color)
val LocalNodelInk = staticCompositionLocalOf { NodelInk(Color(0xFFFFF0B3), Color(0xFF272727), Color(0xFFC22A3C), Color(0xFFEEEEF0)) }

private val T = NodelTokens()

private val Light = lightColorScheme(
    primary = T.ink, onPrimary = T.inkLabel,
    primaryContainer = Color(0xFFE6ECFF), onPrimaryContainer = T.text,
    secondary = Color(0xFF6F6F6F), onSecondary = Color.White,
    secondaryContainer = T.fill, onSecondaryContainer = T.text,
    tertiary = T.link, onTertiary = Color.White, tertiaryContainer = Color(0xFFE3F0FB), onTertiaryContainer = T.text,
    background = T.canvas, onBackground = T.text,
    surface = T.canvas, onSurface = T.text,
    surfaceVariant = T.fill, onSurfaceVariant = T.muted,
    surfaceContainerLowest = T.card, surfaceContainerLow = T.card,
    surfaceContainer = T.card, surfaceContainerHigh = T.fill, surfaceContainerHighest = T.fill2,
    outline = Color(0xFFD9D9DC), outlineVariant = T.line,
    error = T.danger, errorContainer = T.dangerBg, onErrorContainer = T.danger,
)

private fun inter(w: Int) = Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Inter = FontFamily(inter(400), inter(500), inter(600), inter(700))
/** Older screens refer to these names; everything is Inter now. */
val Literata = Inter
val Instrument = Inter

/** Type scale: 32/38 display, 26/32 and 22/28 headlines, 18/16/14 titles, 15/22 body, 14/20 secondary, 12/16 small. */
private val NodelType = Typography().let { t ->
    fun s(size: Int, line: Int, w: FontWeight = FontWeight.Normal, track: Double = 0.0) =
        TextStyle(fontFamily = Inter, fontWeight = w, fontSize = size.sp, lineHeight = line.sp, letterSpacing = (size * track).sp)
    t.copy(
        displayMedium = s(36, 42, FontWeight.Medium, -0.03),
        displaySmall = s(32, 38, FontWeight.Medium, -0.025),
        headlineMedium = s(26, 32, FontWeight.SemiBold, -0.02),
        headlineSmall = s(22, 28, FontWeight.SemiBold, -0.02),
        titleLarge = s(18, 24, FontWeight.SemiBold, -0.01),
        titleMedium = s(16, 22, FontWeight.SemiBold),
        titleSmall = s(14, 20, FontWeight.SemiBold),
        bodyLarge = s(15, 22),
        bodyMedium = s(14, 20),
        bodySmall = s(12, 16),
        labelLarge = s(14, 20, FontWeight.Medium),
        labelMedium = s(13, 16, FontWeight.Medium),
        labelSmall = s(11, 16, FontWeight.Medium),
    )
}

/** The user's own words (notes, quotes). */
val WordsStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)

@Composable
fun NodelTheme(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalTokens provides T) {
        MaterialTheme(colorScheme = Light, typography = NodelType, content = content)
    }
}

val MonoSmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
