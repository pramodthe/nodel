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
        assertEquals(null, LiveReplies.move("Play some dance music"))
        assertEquals(null, LiveReplies.move("When is the dance class?"))
    }
}
