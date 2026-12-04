package app.brain2.retrieval

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A follow-up is searched together with the question before it. */
class FollowUpTest {
    @Test fun followUps() {
        listOf("And what about her?", "Why?", "When was that?", "What did she pay back?", "How much was it?", "Anything else?", "Who else was there")
            .forEach { assertTrue(it, FollowUp.isFollowUp(it)) }
    }

    @Test fun standaloneQuestions() {
        listOf("What did I spend money on in October at the supermarket?", "Who is Dr Okafor and when is my next appointment with her clinic?")
            .forEach { assertFalse(it, FollowUp.isFollowUp(it)) }
    }
}
