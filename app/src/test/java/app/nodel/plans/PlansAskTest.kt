package app.nodel.plans

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlansAskTest {
    @Test fun aVoiceNotesSpokenNumberIsTheSameWord() {
        assertTrue("60" in PlansAsk.stems("what do i need to do for mum's 60th"))
        assertTrue("60" in PlansAsk.stems("aunt carol rang about mum's sixtieth the lunch is sunday"))
    }

    @Test fun wordsLoseTheirEndingsAndPronounsDontCount() {
        assertEquals(setOf("present", "deck"), PlansAsk.stems("who am i presenting the deck with"))
        assertEquals(setOf("giv", "thank", "book"), PlansAsk.stems("when am i giving priya her thank-you book").minus("priya"))
    }
}
