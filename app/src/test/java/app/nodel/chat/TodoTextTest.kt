package app.nodel.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** The to-dos said in voice mode ([TodoText]). */
class TodoTextTest {
    @Test fun `none, one, a few, and many`() {
        assertEquals("You have no to-dos.", TodoText.say(emptyList()))
        assertEquals("You have one to-do: call the bank.", TodoText.say(listOf("Call the bank.")))
        assertEquals("You have 2 to-dos: call the bank and send Tom the deck.", TodoText.say(listOf("Call the bank", "Send Tom the deck")))
        assertEquals("You have 5 to-dos: a, b, c, and 2 more.", TodoText.say(listOf("A", "B", "C", "D", "E")))
    }
}
