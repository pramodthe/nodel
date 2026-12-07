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

    @Test fun fillerWordsAreNotForNodel() {
        assertTrue(LiveReplies.onlyFiller("Yes. Yes. So"))
        assertTrue(LiveReplies.onlyFiller("Um, okay…"))
        assertTrue(LiveReplies.onlyFiller("Uh-huh. Right."))
        assertTrue(LiveReplies.onlyFiller(""))
        assertFalse(LiveReplies.onlyFiller("Yes, remind me at six"))
        assertFalse(LiveReplies.onlyFiller("Thank you"))
        assertFalse(LiveReplies.onlyFiller("Who is Priya?"))
    }

    @Test fun aFewWordsThatAreNeitherAQuestionNorARequestWereHeardWrong() {
        assertTrue(LiveReplies.heardWrong("Tomma flight"))
        assertTrue(LiveReplies.heardWrong("Purple monkey dishwasher."))
        assertFalse(LiveReplies.heardWrong("Turn off the light."))
        assertFalse(LiveReplies.heardWrong("Who is Priya?"))
        assertFalse(LiveReplies.heardWrong("Rosa's birthday?"))
        assertFalse(LiveReplies.heardWrong("What's Tom's number"))
        assertFalse(LiveReplies.heardWrong("My sister's flat in Lisbon"))
        assertFalse(LiveReplies.heardWrong("The flat Priya wanted in Kemp Town"))
    }

    @Test fun questionsAboutWhatTheCameraSeesGoToThePicture() {
        assertTrue(LiveReplies.asksAboutWhatItSees("What is this?"))
        assertTrue(LiveReplies.asksAboutWhatItSees("Can you read this label"))
        assertTrue(LiveReplies.asksAboutWhatItSees("What colour is the car in front of me"))
        assertFalse(LiveReplies.asksAboutWhatItSees("Play some music"))
        assertFalse(LiveReplies.asksAboutWhatItSees("Who is Priya?"))
    }
}
