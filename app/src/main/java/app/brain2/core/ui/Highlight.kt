package app.brain2.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow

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
