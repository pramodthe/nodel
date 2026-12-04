package app.brain2.memory.adk

import app.brain2.memory.HealthGuard
import io.github.pramodthe.relatememory.memory.Message
import org.junit.Assert.assertEquals
import org.junit.Test

/** The chat summary leaves out what must not reach the cloud, and comes back one sentence per line. */
class SummarizeConversationToolTest {
    private fun msg(id: String, role: String, text: String) = Message(id, role, text, 0)

    @Test fun healthMessagesAreLeftOut() {
        val chat = listOf(msg("a", "user", "hi I like apple"), msg("b", "assistant", "Apples are great!"),
            msg("c", "user", "I had a headache this morning."), msg("d", "assistant", "I hope you feel better soon!"),
            msg("e", "user", "I take ibuprofen when my knee hurts."))
        assertEquals(setOf("c", "e"), SummarizeConversationTool.private(chat, HealthGuard.WORDS_ONLY))
    }

    @Test fun oneSentencePerLine() {
        assertEquals("You talked about ramen.\nYou like apples!\nWhat next?",
            SummarizeConversationTool.lines("You talked about ramen. You like apples!  What next?"))
    }
}
