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
 * amber / mint / red for kinds of things. Colour goes on the page and in icons, never on a card. Inter throughout, in
 * five sizes (see NodelType); three corner radii (28 cards, 16 inner tiles and fields, 8 small tags) and pills. Light only.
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
 * Where everything Nodel says in Ask starts: the page's own left edge, under Nodel's name ([app.nodel.chat.NodelName]),
 * so its reply and its cards share one left and one right edge with the user's messages.
 */
val ReplyIndent = 0.dp

/** Corner radius for cards ("Apple-round"), and the soft card shadow. */
val CardRadius = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
/** The soft shadow under a floating thing that isn't a card (Ask's box): [softCard]'s colours on any [shape]. */
fun Modifier.softShadow(shape: androidx.compose.ui.graphics.Shape, elevation: androidx.compose.ui.unit.Dp = 14.dp) =
    this.shadow(elevation, shape, ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D))

fun Modifier.softCard(t: NodelTokens = NodelTokens()) = this
    .shadow(18.dp, CardRadius, ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D))
    .clip(CardRadius).background(t.card)

/**
 * The quiet surface: lists, settings, places to go. Flat white with a hairline and smaller corners, so the one raised
 * card on a screen (today's numbers, the thing to act on) is where the eye lands.
 */
val FlatRadius = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
fun Modifier.flatCard(t: NodelTokens = NodelTokens()) = this
    .clip(FlatRadius).background(t.card).border(1.dp, t.line, FlatRadius)

/**
 * The mascot's fur colours. [page] is the one wash every page has, soft across its top; the single colours are for
 * small marks (an icon, a ring), never a card.
 */
object Fur {
    val sky = Color(0xFF5AA9F8); val blue = Color(0xFF3D6BFF); val violet = Color(0xFF8B5CF6)
    val pink = Color(0xFFF472B6); val mint = Color(0xFF10B981); val amber = Color(0xFFF59E0B)
    val page = listOf(blue, violet, pink)
}

/**
 * The page's background, the same on every page: the canvas, with the mascot's colours washed soft across the top and
 * fading down into it. (Each page used to have its own colours, and Ask a different base: it read as inconsistent.)
 */
fun Modifier.pageWash(t: NodelTokens) = this.drawBehind {
    val colors = Fur.page; val strength = 0.18f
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

/**
 * Type scale: five sizes. 22 for page titles and headline numbers, 16 for section and card titles, 14 for body, row
 * titles and buttons, 12 for secondary text, 11 for the smallest labels. Every style of a kind is the same size, so a
 * page title is 22 whatever its length. (The launcher's clock keeps Material's large numerals: `displayLarge`.)
 */
private val NodelType = Typography().let { t ->
    fun s(size: Int, line: Int, w: FontWeight = FontWeight.Normal, track: Double = 0.0) =
        TextStyle(fontFamily = Inter, fontWeight = w, fontSize = size.sp, lineHeight = line.sp, letterSpacing = (size * track).sp)
    val title = s(22, 28, FontWeight.SemiBold, -0.02)
    val section = s(16, 22, FontWeight.SemiBold, -0.01)
    t.copy(
        displayMedium = title, displaySmall = title, headlineLarge = title, headlineMedium = title, headlineSmall = title,
        titleLarge = section, titleMedium = section,
        titleSmall = s(14, 20, FontWeight.SemiBold),
        bodyLarge = s(14, 22),      // long text (a reply, a field): the body size with more room between lines
        bodyMedium = s(14, 20),
        bodySmall = s(12, 16),
        labelLarge = s(14, 20, FontWeight.Medium),
        labelMedium = s(12, 16, FontWeight.Medium),
        labelSmall = s(11, 16, FontWeight.Medium),
    )
}

/** The user's own words (notes, quotes). */
val WordsStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 22.sp)

/** A note being read or written: the one place text is larger than body, since it is read at length. */
val NoteStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 25.sp)

@Composable
fun NodelTheme(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalTokens provides T) {
        MaterialTheme(colorScheme = Light, typography = NodelType, content = content)
    }
}

val MonoSmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
