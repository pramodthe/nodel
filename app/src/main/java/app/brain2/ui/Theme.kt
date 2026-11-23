package app.brain2.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.background
import app.brain2.R

/*
 * Brain2's design system (v3): a light grey canvas (#F2F3F5), white cards with 28 dp corners and a soft shadow, ink
 * (#16181D) for text, pills and the current tab, one blue accent (#3D6BFF) for the assistant and links, and violet /
 * amber / mint / red for kinds of things. Inter throughout; large two-tone headlines. Light only.
 */
data class Brain2Tokens(
    val canvas: Color = Color(0xFFF2F3F5),       // light grey page
    val card: Color = Color(0xFFFFFFFF),         // white cards, 28 dp corners, soft shadow
    val text: Color = Color(0xFF16181D),
    val muted: Color = Color(0xFF6B7078),
    val faint: Color = Color(0xFFA0A4AB),
    val line: Color = Color(0xFFECEEF1),
    val fill: Color = Color(0xFFF2F3F5),         // tiles and chips inside white cards
    val fill2: Color = Color(0xFFE6E8EC),
    val theirs: Color = Color(0xFFFFFFFF),       // Brain2's bubbles are white cards
    val mine: Color = Color(0xFF16181D),         // your bubbles are ink
    val ink: Color = Color(0xFF16181D),          // solid pills, current tab
    val inkLabel: Color = Color.White,
    val link: Color = Color(0xFF3D6BFF),         // the accent: assistant, links, focus
    val ok: Color = Color(0xFF1F9D55),
    val danger: Color = Color(0xFFE5484D),
    val dangerBg: Color = Color(0xFFFDECEC),
    val highlight: Color = Color(0xFFFFF1B8),    // the exact words of yours Brain2 relied on
    val violet: Color = Color(0xFF8B5CF6),
    val amber: Color = Color(0xFFF59E0B),
    val mint: Color = Color(0xFF10B981),
)

/** Corner radius for cards ("Apple-round"), and the soft card shadow. */
val CardRadius = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
fun Modifier.softCard(t: Brain2Tokens = Brain2Tokens()) = this
    .shadow(18.dp, CardRadius, ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D))
    .clip(CardRadius).background(t.card)

val LocalTokens = staticCompositionLocalOf { Brain2Tokens() }

/** Brain2-specific marks used by older screens (retained for source compatibility). */
data class Brain2Ink(val highlighter: Color, val onHighlighter: Color, val margin: Color, val rule: Color)
val LocalBrain2Ink = staticCompositionLocalOf { Brain2Ink(Color(0xFFFFF0B3), Color(0xFF272727), Color(0xFFC22A3C), Color(0xFFEEEEF0)) }

private val T = Brain2Tokens()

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
private val Brain2Type = Typography().let { t ->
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
fun Brain2Theme(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalTokens provides T) {
        MaterialTheme(colorScheme = Light, typography = Brain2Type, content = content)
    }
}

/** Accent per fact type — used for type labels in note detail. */
fun factColor(type: String, dark: Boolean): Color = when (type) {
    "Event" -> Color(0xFF1473C8)
    "Decision" -> Color(0xFF8A6A00)
    "Commitment" -> Color(0xFFC22A3C)
    "Instruction" -> Color(0xFF6B4BA1)
    "Feeling" -> Color(0xFFA0407A)
    "Purchase" -> Color(0xFF1F9D55)
    else -> Color(0xFF6F6F6F)
}

val MonoSmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
