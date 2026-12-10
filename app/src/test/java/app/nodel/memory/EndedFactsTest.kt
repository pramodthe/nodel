package app.nodel.memory

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which of d1's "no longer true" answers may end a fact ([LfmExtraction.endable]), on the sentences of Maya's notes it got wrong. */
class EndedFactsTest {
    private fun f(a: String, type: String, b: String) = Triple(a, type, b)

    @Test fun theMessageMustNameBothSides() {
        // A note about a flat doesn't end wanting to work at Halcyon.
        assertFalse(LfmExtraction.endable(f("user", "WANTS_TO_WORK_AT", "Halcyon"),
            "Decided not to go for the Kemp Town flat. £1,150 a month on my own is more than half my take-home pay.", correction = false))
        assertFalse(LfmExtraction.endable(f("user", "WANTS_TO_WORK_AT", "Northlight"),
            "Gemma came back after I turned down the rebrand. They still want the website icons, just the icons.", correction = false))
        // A real ending names both.
        assertTrue(LfmExtraction.endable(f("user", "RESIDES_AT", "Hove"), "I moved out of Hove last week.", correction = false))
        assertTrue(LfmExtraction.endable(f("user", "WANTS_TO_WORK_AT", "Halcyon"), "I don't want to work at Halcyon any more.", correction = false))
    }

    @Test fun aLastingFactEndsOnlyAsACorrection() {
        val breakup = "Long walk on the Downs with Priya. Talked about her breakup with Sam."
        assertFalse(LfmExtraction.endable(f("Sam", "KNOWS", "user"), breakup, correction = false))
        assertTrue(LfmExtraction.endable(f("Tom", "SIBLING_OF", "user"), "Tom was never my brother, he's my cousin.", correction = true))
        assertFalse(LfmExtraction.endable(f("Tom", "SIBLING_OF", "user"), "Tom and I don't talk much now.", correction = false))
    }
}
