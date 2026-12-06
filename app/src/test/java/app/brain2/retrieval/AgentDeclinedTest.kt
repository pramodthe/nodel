package app.brain2.retrieval

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the memory agent found nothing, Ask searches the notes instead. */
class AgentDeclinedTest {
    @Test fun aNonAnswerIsRecognised() {
        listOf("", "I couldn't find that in my memory.", "I don't remember that.", "Sorry, I don't know.", "NOT_FOUND",
            "I do not have information about which country you live in.", "I don't have any record or memory of what you take every morning.",
            "There is no record of that.", "I don't have that in my memory. Could you remind me what you take every morning?",
            // LFM3 on the phone, 7 Dec, asked "Who is Priya?" with nobody of that name in memory.
            "I can look up who Priya is in your notes if you'd like. I don’t have that information right now. Let me know how else I can help!",
        ).forEach { assertTrue(it, AskEngine.declined(it)) }
    }

    @Test fun anAnswerIsBrain2() {
        listOf("You live in Tokyo, which is in Japan.", "Your sister recommended Hotel Granvia.", "I see you work at Google now.",
            "Priya is your sister. I don't have her phone number, but I can look it up in your contacts.")
            .forEach { assertFalse(it, AskEngine.declined(it)) }
    }
}
