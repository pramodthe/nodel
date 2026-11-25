package app.brain2.retrieval

import org.junit.Assert.assertEquals
import org.junit.Test

class ParseGroundingTest {
    @Test fun paddingWordsNotInTheQuestionAreDropped() {
        // Seen in B2: asked for "2 to 6" keywords, the parser padded a one-word question.
        assertEquals(listOf("sam"), AskEngine.grounded(listOf("sam", "who", "is", "diary", "identity"), "Who is Sam?"))
    }

    @Test fun namesAndPhrasesFromTheQuestionStay() {
        val q = "What did I buy at Lighthouse Home Store and how much did it cost?"
        assertEquals(listOf("buy", "Lighthouse Home Store", "cost"), AskEngine.grounded(listOf("buy", "Lighthouse Home Store", "cost", "receipt"), q))
        assertEquals(listOf("Dr. Okafor", "Mum"), AskEngine.grounded(listOf("Dr. Okafor", "Mum", "neurologist"), "When do I see Dr. Okafor about Mum's 60th?"))
    }
}
