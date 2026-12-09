package app.nodel.retrieval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VerifierNamesTest {
    private val n27 = "[8] (2026-10-19) \"Decided not to go for the Kemp Town flat. £1,150 a month on my own is more than half my take-home pay. Texted Daniel to say thanks, but no.\""
    private val n22 = "[3] (2026-10-14) \"Coffee at the Bond Street café with Priya. Her friend Daniel joined us — he's a sound engineer, really funny.\""

    @Test fun aNameTheCitedNoteDoesntWriteIsCaught() {
        val r = Verifier.unnamed("Priya's surname is Maya [8].", mapOf(8 to n27, 3 to n22), "What is Priya's surname?")
        assertEquals(listOf("Priya's surname is Maya [8]." to listOf("Maya")), r)
    }

    @Test fun aNameOnlyInsideAnEmailAddressIsntWritten() {
        val note27 = "[8] (2026-10-28) \"Rosa's number is 07700 900123 — text, don't call, she works nights. Gave her my email, maya.example@example.com, for the tenancy forms.\""
        assertEquals(listOf("Priya's surname is Maya [8]." to listOf("Maya")), Verifier.unnamed("Priya's surname is Maya [8].", mapOf(8 to note27), "What is Priya's surname?"))
    }

    @Test fun aShortFormInTheNoteWritesTheName() {
        // Plans' held-out set: "…as you promised Priya [6]" was left out; the note says "Sunday lunch at Pri's".
        val n22 = "[6] (2026-08-09) \"Sunday lunch at Pri's. She lent me her copy of The Overstory and made me promise to finish it before her book club in October.\""
        assertTrue(Verifier.unnamed("You need to finish The Overstory before her book club in October, as you promised Priya [6].", mapOf(6 to n22), "When do I need to finish The Overstory by?").isEmpty())
        // A different name still isn't written by it.
        assertEquals(listOf("Rosa"), Verifier.unnamed("You borrowed The Overstory from Rosa [6].", mapOf(6 to n22), "Who lent me The Overstory?").single().second)
    }

    @Test fun aSentencesFirstWordIsntAName() {
        val note = "[1] \"Rang Daniel to say yes after all. Priya and I are going to take the Kemp Town flat together.\""
        assertTrue(Verifier.unnamed("Later you changed your mind: Priya and you are taking the Kemp Town flat together [1].", mapOf(1 to note), "What happened with the flat?").isEmpty())
    }

    @Test fun namesFromTheNotesTheQuestionOrMemoryAreFine() {
        assertTrue(Verifier.unnamed("Daniel is a sound engineer you met with Priya at the Bond Street café [3].", mapOf(3 to n22), "Who is Daniel?").isEmpty())
        assertTrue(Verifier.unnamed("You decided against the Kemp Town flat on 19 October [8].", mapOf(8 to n27), "What did I decide about the flat?").isEmpty())
        // "aunt carol" in a voice note is Aunt Carol; a linked name memory gave the model counts.
        assertTrue(Verifier.unnamed("Aunt Carol is hosting it [1].", mapOf(1 to "[1] \"aunt carol rang about mum's sixtieth\""), "Who is hosting?").isEmpty())
        assertTrue(Verifier.unnamed("His sister is Rosa [8].", mapOf(8 to n27), "Who is Daniel's sister?\nMemory links the people in the question to: Rosa.").isEmpty())
    }
}
