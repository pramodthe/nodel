package app.nodel.retrieval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Who-did-what lines from Maya's own notes. */
class WhoDidWhatTest {
    @Test fun aSentenceWithNoSubjectIsTheWriters() {
        assertEquals("You changed your mind about the Kemp Town flat. You rang Daniel to say yes after all.",
            WhoDidWhat.lines("Changed my mind about the Kemp Town flat. Priya and I are going to take it together. " +
                "Rang Daniel to say yes after all. He laughed and said he'd tell Rosa tonight."))
        assertEquals("Finally you finished The Overstory. You cried at the end, as promised.",
            WhoDidWhat.lines("Finally finished The Overstory. Cried at the end, as promised."))
        assertEquals("You rang mum about leeds she went quiet for ages then said do whatever makes you happy love but you could tell",
            WhoDidWhat.lines("rang mum about leeds she went quiet for ages then said do whatever makes you happy love but I could tell"))
    }

    @Test fun doneToTheWriterIsDoneByTheOneBefore() {
        assertEquals("Tom told you to take the rest of the week, no questions asked, and Jonah covered the Leeds launch call for you.",
            WhoDidWhat.lines("Tom was really kind about Wednesday. Told me to take the rest of the week, no questions asked, and Jonah covered the Leeds launch call for me. Back on Monday."))
    }

    @Test fun nothingWhenEverySentenceSaysWho() {
        assertNull(WhoDidWhat.lines("Tom pulled me into the small meeting room after stand-up. He wants me to lead the design team."))
        assertNull(WhoDidWhat.lines("Two late doses, both on Halcyon nights."))
    }
}
