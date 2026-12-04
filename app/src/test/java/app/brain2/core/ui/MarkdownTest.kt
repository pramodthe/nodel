package app.brain2.core.ui

import app.brain2.core.ui.Markdown.Piece
import org.junit.Assert.assertEquals
import org.junit.Test

/** Chat replies show Markdown styled: bullets, headings, bold, italic and code, without the marks. */
class MarkdownTest {
    @Test fun bulletsAndHeadings() {
        assertEquals("• **What kind of food?** (e.g. Italian)\n  • nested\n**Ideas**\n---",
            Markdown.blocks("* **What kind of food?** (e.g. Italian)\n  - nested\n## Ideas\n---"))
    }

    @Test fun inlineMarks() {
        assertEquals(listOf(Piece("Try "), Piece("lentil soup", bold = true), Piece(" or "), Piece("dal", italic = true), Piece(" with "),
            Piece("rice", code = true), Piece(".")), Markdown.pieces("Try **lentil soup** or *dal* with `rice`."))
    }

    @Test fun plainTextAndLoneStarsStay() {
        assertEquals(listOf(Piece("5 * 3 = 15, and a*b")), Markdown.pieces("5 * 3 = 15, and a*b"))
        assertEquals(listOf(Piece("No marks here.")), Markdown.pieces("No marks here."))
    }
}
