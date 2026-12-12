package app.nodel.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** With the camera on, a request about what's in view goes through Ask with the thing named ([LiveReplies]). */
class LiveCameraRequestTest {
    @Test fun `a request to act, not a question to describe`() {
        assertTrue(LiveReplies.asksToAct("I'm taking this medication for a few days. Can you add this on my note, please?"))
        assertTrue(LiveReplies.asksToAct("Remind me to buy this tomorrow"))
        assertTrue(LiveReplies.asksToAct("Remember this book"))
        assertFalse(LiveReplies.asksToAct("What is this?"))
        assertFalse(LiveReplies.asksToAct("What do you see on my camera?"))
        assertFalse(LiveReplies.asksToAct("Read this for me"))
    }

    @Test fun `the thing in view takes the place of the word pointing at it`() {
        assertEquals("I'm taking Kirkland Signature Daily Multi multivitamins for a few days. Can you add this on my note, please?",
            LiveReplies.withSeen("I'm taking this medication for a few days. Can you add this on my note, please?", "Kirkland Signature Daily Multi multivitamins."))
        assertEquals("Remind me to buy a green mug tomorrow", LiveReplies.withSeen("Remind me to buy this tomorrow", "a green mug"))
        assertEquals("Add it to my notes (it's a green mug).", LiveReplies.withSeen("Add it to my notes.", "It's a green mug"))
        assertEquals("Remember this", LiveReplies.withSeen("Remember this", " "))
    }

    @Test fun `asked to dance or wave, the mascot does`() {
        assertEquals(LiveReplies.Move.DANCE, LiveReplies.move("Dance for me."))
        assertEquals(LiveReplies.Move.DANCE, LiveReplies.move("Can you do a dance?"))
        assertEquals(LiveReplies.Move.WAVE, LiveReplies.move("Wave!"))
        assertEquals(LiveReplies.Move.SWAY, LiveReplies.move("Sway for me"))
        assertEquals(LiveReplies.Move.BOW, LiveReplies.move("Take a bow!"))
        assertEquals(LiveReplies.Move.SPIN, LiveReplies.move("Can you spin?"))
        assertEquals(LiveReplies.Move.SHAKE, LiveReplies.move("Shake your head"))
        assertEquals(LiveReplies.Move.BOW, LiveReplies.move("Take a bowl."))
        assertEquals(LiveReplies.Move.DANCE, LiveReplies.move("Dance with me."))
        assertEquals(LiveReplies.Move.NOD, LiveReplies.move("Nord."))
        assertEquals(listOf(LiveReplies.Move.BOW, LiveReplies.Move.SPIN, LiveReplies.Move.SHAKE, LiveReplies.Move.SHRUG),
            LiveReplies.moves("Take a bow, spin, not seek your head, surge."))
        assertEquals(listOf(LiveReplies.Move.DANCE, LiveReplies.Move.NOD), LiveReplies.moves("Dance and then nod"))
        assertEquals(emptyList<LiveReplies.Move>(), LiveReplies.moves("Turn off the light, then set a timer"))
        assertEquals(emptyList<LiveReplies.Move>(), LiveReplies.moves("Take a bowl of soup to Tom"))
        assertEquals(LiveReplies.Move.NOD, LiveReplies.reaction("Saved to your notes."))
        assertEquals(LiveReplies.Move.NOD, LiveReplies.reaction("Reminder set: call Mum, tomorrow at 9 am."))
        assertEquals(LiveReplies.Move.SHAKE, LiveReplies.reaction("Your notes don't mention Tom."))
        assertEquals(LiveReplies.Move.SHRUG, LiveReplies.reaction(LiveReplies.DIDNT_CATCH))
        assertEquals(null, LiveReplies.reaction("On Thursday 17 December: Dinner with Priya at 7:30 pm."))
        assertEquals(null, LiveReplies.move("Play some dance music"))
        assertTrue(LiveReplies.thanks("Thank you."))
        assertTrue(LiveReplies.thanks("Thanks a lot"))
        assertFalse(LiveReplies.thanks("Thomas called"))
        assertEquals(null, LiveReplies.move("When is the dance class?"))
    }

    @Test fun `half heard is said so, and what is understood is answered`() {
        assertTrue(LiveReplies.fragment("Mid Friday and Thursday evening."))
        assertTrue(LiveReplies.fragment("Table for the list"))
        listOf("Thank you.", "Hello.", "I'm tired", "Pharmacies near me", "Turn off the light", "When am I seeing Priya?", "And Tom?",
            "Tom called about the deck", "Remind me to call Mum", "What is on my to-do list")
            .forEach { assertFalse(it, LiveReplies.fragment(it)) }
        assertTrue(LiveReplies.wantsRepeat("What?"))
        assertTrue(LiveReplies.wantsRepeat("Sorry?"))
        assertTrue(LiveReplies.wantsRepeat("Say that again"))
        assertFalse(LiveReplies.wantsRepeat("What is this?"))
    }
}
