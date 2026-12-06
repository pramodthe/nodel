package app.brain2.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveRepliesTest {
    @Test fun aReplyIsSaidWithoutCitationsOrMarkdown() {
        assertEquals("Priya recommended the Grand Hotel.", LiveReplies.forSpeech("**Priya** recommended the Grand Hotel [1, 2]."))
        assertEquals("Done.", LiveReplies.forSpeech("  [3] "))
    }

    @Test fun aLongReplyIsCutAfterASentenceWithAPointerToTheRest() {
        val long = (1..12).joinToString(" ") { "This is sentence number $it of a long answer." }
        val said = LiveReplies.forSpeech(long)
        assertTrue(said, said.length <= LiveReplies.MAX_CHARS + 40)
        assertTrue(said, said.endsWith("The rest is on the Ask screen."))
        assertTrue(said, said.startsWith("This is sentence number 1 of a long answer."))
    }

    @Test fun repliesAreSpokenASentenceAtATime() {
        assertEquals(listOf("Okay.", "Playing music now!", "Anything else?"), LiveReplies.sentences("Okay. Playing music now! Anything else?"))
        assertEquals(listOf("No end mark"), LiveReplies.sentences("No end mark"))
    }

    @Test fun questionsAboutWhatTheCameraSeesGoToThePicture() {
        assertTrue(LiveReplies.asksAboutWhatItSees("What is this?"))
        assertTrue(LiveReplies.asksAboutWhatItSees("Can you read this label"))
        assertTrue(LiveReplies.asksAboutWhatItSees("What colour is the car in front of me"))
        assertFalse(LiveReplies.asksAboutWhatItSees("Play some music"))
        assertFalse(LiveReplies.asksAboutWhatItSees("Who is Priya?"))
    }
}
