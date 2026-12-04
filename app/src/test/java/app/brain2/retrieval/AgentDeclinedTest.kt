package app.brain2.retrieval

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the memory agent found nothing, Ask searches the notes instead. */
class AgentDeclinedTest {
    @Test fun aNonAnswerIsRecognised() {
        listOf("", "I couldn't find that in my memory.", "I don't remember that.", "Sorry, I don't know.", "NOT_FOUND",
            "I do not have information about which country you live in.", "I don't have any record or memory of what you take every morning.",
            "There is no record of that.", "I don't have that in my memory. Could you remind me what you take every morning?").forEach { assertTrue(it, AskEngine.declined(it)) }
    }

    @Test fun anAnswerIsBrain2() {
        listOf("You live in Tokyo, which is in Japan.", "Your sister recommended Hotel Granvia.", "I see you work at Google now.")
            .forEach { assertFalse(it, AskEngine.declined(it)) }
    }
}
