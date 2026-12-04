package app.brain2.core.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * Light Markdown for chat replies: models (Gemini Nano especially) write it even when asked for plain text.
 *
 * Handles what replies use: bullet lines ("* item", "- item"), headings ("## Title"), **bold**, *italic* and `code`.
 * Anything else stays as written.
 */
object Markdown {
    /** One run of text and how it looks. */
    data class Piece(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false)

    private val BULLET = Regex("^(\\s*)[*+-]\\s+")
    private val HEADING = Regex("^#{1,6}\\s+")
    private val INLINE = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|(?<![*\\w])\\*(?![\\s*])(.+?)(?<![\\s*])\\*(?![*\\w])|`([^`]+)`")

    /**
     * Return [text] with its line marks made plain: "* item" becomes "• item", "## Title" becomes "**Title**".
     *
     * @param text A reply, e.g. "* **Rice** with beans".
     * @return e.g. "• **Rice** with beans"; inline marks are left for [pieces].
     */
    fun blocks(text: String): String = text.lines().joinToString("\n") { line ->
        val bullet = BULLET.find(line)
        when {
            bullet != null -> bullet.groupValues[1] + "• " + line.substring(bullet.range.last + 1)
            HEADING.containsMatchIn(line) -> "**" + line.replace(HEADING, "").trim() + "**"
            else -> line
        }
    }

    /**
     * Split [text] into runs, with the **bold**, *italic* and `code` marks removed.
     *
     * @param text One line or more, e.g. "Try **lentil soup** or *dal*.".
     * @return The runs in order, e.g. "Try ", "lentil soup" (bold), " or ", "dal" (italic), ".". One plain run if no marks.
     */
    fun pieces(text: String): List<Piece> {
        val out = mutableListOf<Piece>()
        var last = 0
        INLINE.findAll(text).forEach { m ->
            if (m.range.first > last) out += Piece(text.substring(last, m.range.first))
            val (b1, b2, it1, code) = m.destructured
            out += when {
                b1.isNotEmpty() || b2.isNotEmpty() -> Piece(b1.ifEmpty { b2 }, bold = true)
                it1.isNotEmpty() -> Piece(it1, italic = true)
                else -> Piece(code, code = true)
            }
            last = m.range.last + 1
        }
        if (last < text.length) out += Piece(text.substring(last))
        return out
    }

    /** Append [text] with its inline marks styled (see [pieces]). */
    fun AnnotatedString.Builder.appendMarkdown(text: String) = pieces(text).forEach { p ->
        val style = SpanStyle(fontWeight = if (p.bold) FontWeight.SemiBold else null, fontStyle = if (p.italic) FontStyle.Italic else null,
            fontFamily = if (p.code) FontFamily.Monospace else null)
        if (p.bold || p.italic || p.code) withStyle(style) { append(p.text) } else append(p.text)
    }
}
