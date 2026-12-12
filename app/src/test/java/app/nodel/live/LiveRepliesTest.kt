package app.nodel.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test fun datesAndTimesAreSaidAsPeopleSayThem() {
        val today = java.time.LocalDate.of(2026, 12, 12)
        assertEquals("Dinner with Priya on Thursday 17 December at 7:30 pm.",
            LiveReplies.spokenTimes("Dinner with Priya on Thursday 17 December 2026 at 19:30.", today))
        assertEquals("Your train is at 9:15 am on 15 December.", LiveReplies.spokenTimes("Your train is at 09:15 on 2026-12-15.", today))
        assertEquals("The review is on 12 March 2028 at 10:30.", LiveReplies.spokenTimes("The review is on 12 March 2028 at 10:30.", today))
        assertEquals("Meet at 7:30pm, then 12:30 am.", LiveReplies.spokenTimes("Meet at 7:30pm, then 00:30.", today))
        assertEquals("From 5 pm to 9:30 pm", LiveReplies.spokenTimes("From 17:00 to 21:30", today))
    }

    @Test fun noToDosAndWhatTheDocumentsHaveAreSaid() {
        assertEquals("You have no open to-dos. Coming up in your documents: Fri 4 Dec, 9:15am, Blood test.",
            LiveReplies.forSpeech("You have no open to-dos.\nComing up in your documents:\n• Fri 4 Dec, 9:15am · Blood test"))
    }

    @Test fun aBulletedListIsSaidAsASentence() {
        assertEquals("Coming up: Tue 15 Dec, 8:12am, Departure; Tue 19 Jan, 10:40am, Check-up; and Fri 12 Mar, 10:30am, Review.",
            LiveReplies.forSpeech("Coming up:\n• Tue 15 Dec, 8:12am · Departure (from a document)\n• Tue 19 Jan, 10:40am · Check-up (from a document)\n" +
                "• Fri 12 Mar, 10:30am · Review (from a document)"))
        assertEquals("Priya is your friend.", LiveReplies.forSpeech("Priya is your friend."))
    }

    @Test fun theCalendarIsSaidWithItsTimes() {
        val now = java.time.LocalDateTime.of(2026, 12, 12, 10, 0)
        val dinner = app.nodel.agent.device.CalEvent("Dinner with Priya", java.time.LocalDateTime.of(2026, 12, 17, 19, 30),
            java.time.LocalDateTime.of(2026, 12, 17, 21, 30), false, "Priya's")
        assertEquals("On Thursday 17 December: Dinner with Priya at 7:30 pm, at Priya's.", LiveReplies.events(listOf(dinner), now))
        val call = app.nodel.agent.device.CalEvent("Halcyon review call", java.time.LocalDateTime.of(2026, 12, 14, 15, 0),
            java.time.LocalDateTime.of(2026, 12, 14, 15, 45), false, null)
        assertEquals("On Monday 14 December: Halcyon review call at 3 pm.", LiveReplies.events(listOf(call), now))
        assertEquals("Tomorrow you're free from 5 pm to 7:30 pm and from 9:30 pm to 10 pm.", LiveReplies.free(listOf(
            java.time.LocalDateTime.of(2026, 12, 13, 17, 0) to java.time.LocalDateTime.of(2026, 12, 13, 19, 30),
            java.time.LocalDateTime.of(2026, 12, 13, 21, 30) to java.time.LocalDateTime.of(2026, 12, 13, 22, 0)), now))
    }

    @Test fun aLongAnswerIsSaidInTwoSentencesOrOneClause() {
        val today = java.time.LocalDate.of(2026, 12, 12)
        val said = LiveReplies.forSpeech("You have three upcoming events with Priya: dinner on Thursday 17 December 2026 at 19:30 at Priya's, moving " +
            "into the Kemp Town flat on Saturday 9 January 2027 at 10:00, and her birthday drinks on Friday 22 January 2027 at 20:00 at the Bee's Mouth.", today)
        assertTrue(said, said.startsWith("You have three upcoming events with Priya: dinner on Thursday 17 December at 7:30 pm at Priya's"))
        assertTrue(said, said.endsWith(" The rest is on the Ask screen.") && said.length < 240)
        assertEquals("One. Two. The rest is on the Ask screen.", LiveReplies.forSpeech("One. Two. Three."))
        assertEquals("It's at 10. Bring the forms.", LiveReplies.forSpeech("It's at 10. Bring the forms."))
    }

    @Test fun aWhoIsAnswerSaysWhoTheyAreAndLeavesTheFactsOnScreen() {
        val turn = app.nodel.chat.Turn("Who is Priya?").apply {
            pastReply = "Priya is your friend.\n• Priya knows you: “Priya is my best friend”\n• Priya lent you"
        }
        assertEquals("Priya is your friend. The rest is on the Ask screen.", LiveReplies.spoken(turn))
        val plain = app.nodel.chat.Turn("When is my train?").apply { pastReply = "Your train was on Friday at 08:12." }
        assertEquals("Your train was on Friday at 08:12.", LiveReplies.spoken(plain))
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

    @Test fun whatLiveLeavesUnansweredBeforeAskingD1() {
        assertEquals("no words", LiveReplies.ignored("  ", asked = false))
        // Hindi, Chinese, Russian written in their own script: no word in English letters.
        assertEquals("no English letters", LiveReplies.ignored("我们今天晚上吃什么？", asked = false))
        assertEquals("no English letters", LiveReplies.ignored("Я забыла купить хлеб.", asked = false))
        assertEquals("only filler words", LiveReplies.ignored("Yes. Yes. So", asked = false))
        assertNull(LiveReplies.ignored("Yes", asked = true))
        assertNull(LiveReplies.ignored("Who is Priya?", asked = false))
        assertEquals(2, LiveReplies.wordCount("Call mom"))
        assertEquals(0, LiveReplies.wordCount("我们今天"))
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
