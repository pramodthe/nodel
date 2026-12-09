package app.nodel.retrieval

import org.junit.Assert.assertEquals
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
            // LFM3 without tools, 7 Dec, on Maya's notes: narrating a search it can't make, or saying memory doesn't say.
            "I need to check my memory for why you turned down the Leeds job. Looking through the recent conversation and your preferences:",
            "I need to find information about the deposit on the flat owned by Daniel's sister. Let me search my memory for relevant details.",
            "Priya's surname is not explicitly stated in the provided memory. However, there are several references to \"Priya\" and connections:",
            "There is no mention of a \"Dr. Okafor\" anywhere in the listed preferences.",
        ).forEach { assertTrue(it, AskEngine.declined(it)) }
    }

    @Test fun anAnswerIsNodel() {
        listOf("You live in Tokyo, which is in Japan.", "Your sister recommended Hotel Granvia.", "I see you work at Google now.",
            "Priya is your sister. I don't have her phone number, but I can look it up in your contacts.",
            "You turned down the Leeds job to stay near your friends and your neurologist [1].",
            "Rosa's number is 07700 900123 [2]. Her surname isn't mentioned in your notes.",
            // LFM3 on the phone, 7 Dec: a right answer that mentions what isn't stated, further on.
            "You paid Rosa £150 as her half of the holding deposit [2], and you also gave her your email for tenancy forms [8]. The total holding deposit needed is £300 split between you and Priya, but only £150 was explicitly stated as paid by you to Rosa [2][8].")
            .forEach { assertFalse(it, AskEngine.declined(it)) }
    }

    // LFM3 on the phone, 7 Dec, Maya's questions: what follows the answer is trimmed, the answer stays.
    @Test fun whatFollowsTheAnswerIsTrimmed() {
        assertEquals("You paid Rosa half of the holding deposit, £150 [1]. You also gave her your email [8][9].",
            AskEngine.tidy("You paid Rosa half of the holding deposit, £150 [1]. You also gave her your email [8][9]. [1] [4] [5] [6] [7] [8]"))
        assertEquals("The phone number for Rosa (Daniel's sister) is 07700 900123 [5][9].",
            AskEngine.tidy("The phone number for Rosa (Daniel's sister) is 07700 900123 [5][9]. [5] states \"Rosa's number is 07700 900123 — text\" [9] co"))
        assertEquals("You owe Jonah £60 [1], and he says he'll pay you back on payday, the 28th [1].",
            AskEngine.tidy("You owe Jonah £60 [1], and he says he'll pay you back on payday, the 28th [1]."))
        assertEquals("Nothing more [1].", AskEngine.tidy("[1] says nothing more."))   // led by what the source says, not by the source
    }

    // LFM3 on the phone, 7 Dec: a cited answer with a stray NOT_FOUND after it is the answer; reasoning to nothing isn't.
    @Test fun aStrayNotFoundAfterACitedAnswerIsDropped() {
        assertEquals("You paid Rosa £150 as her half of the holding deposit [2].",
            AskEngine.withoutStrayNotFound("You paid Rosa £150 as her half of the holding deposit [2].\n\nNOT_FOUND"))
        assertEquals(null, AskEngine.withoutStrayNotFound("[5] states Rosa's number is 07700 900123 and identifies her as Daniel's sister [5]. " +
            "It does not give a separate number for Daniel. Therefore, no source provides Daniel's sister's phone number.\n\nNOT_FOUND"))
        assertEquals(null, AskEngine.withoutStrayNotFound("NOT_FOUND [1]"))
        assertEquals(null, AskEngine.withoutStrayNotFound("Priya's surname isn't known. NOT_FOUND"))
    }

    // LFM3 read "in October" as a range around today, so the Kemp Town notes (15–27 October) were filtered out.
    @Test fun aMonthIsReadByARule() {
        val today = java.time.LocalDate.of(2026, 12, 7)
        fun r(q: String) = AskEngine.monthRange(q, today)?.let { "${it.first}..${it.second}" }
        assertEquals("2026-10-01..2026-10-31", r("What happened with the Kemp Town flat in October?"))
        assertEquals("2026-09-01..2026-09-30", r("What happened with Halcyon in September?"))
        assertEquals("2025-12-01..2025-12-31", r("What did I do in December 2025?"))
        assertEquals("2026-09-01..2026-12-07", r("What has Halcyon sent since September?"))
        assertEquals("2026-02-01..2026-02-28", r("What happened in February?"))
        assertEquals(null, r("May I ask what Rosa said?"))
        assertEquals(null, r("When is my next appointment?"))
    }

    // Maya's notes, 7 Dec: right answers to "why" give a reason; one that only says what's around it doesn't.
    @Test fun aWhyQuestionNeedsAReason() {
        assertTrue(AskEngine.givesReason("Why did I cancel my gym membership?", "You cancelled your gym because £34 a month and you've been twice since January [7]."))
        assertTrue(AskEngine.givesReason("Why did Priya want me to finish The Overstory?", "She lent you her copy, so you promised to finish it before her book club [7]."))
        assertFalse(AskEngine.givesReason("Why did Priya and Sam break up?", "You told Priya not to tell anyone yet about her breakup with Sam [7]. She asked you not to tell anyone, and you won't either [7]."))
        assertTrue(AskEngine.givesReason("Who is Sam?", "Sam is Priya's ex [2]."))
    }

    @Test fun anAnswerThatPointsAtItsSourceSaysWhatTheSourceSays() {
        assertEquals("Rosa's (Daniel's sister) number is 07700 900123 and she works nights [5].",
            AskEngine.tidy("[5] states Rosa's (Daniel's sister) number is 07700 900123 and she works nights [5]. " +
                "No other source gives Daniel's sister's phone number."))
        assertEquals("Rosa's number is 07700 900123 [5].", AskEngine.tidy("[5] states that Rosa's number is 07700 900123."))
        assertEquals("Rosa's number is 07700 900123 [5].", AskEngine.tidy("Rosa's number is 07700 900123 [5]. [3] mentions her flat."))
    }

    @Test fun theSentencesOfferedForAQuote() {
        val notes = listOf(1 to "Tom says the Leeds studio opening is confirmed for the 25th. He asked me to come up for the day and present it with Jonah.",
            2 to "Cancelled the gym. £34 a month and I've been twice since January.", 3 to "Neurologist appointment with Dr. Okafor. She increased the dose.")
        val c = AskEngine.candidates("Who asked me to come up to Leeds for the opening?", notes)
        // "He asked me…" comes with the sentence before it, which says who "he" is.
        assertTrue(c.any { it.second == "Tom says the Leeds studio opening is confirmed for the 25th. He asked me to come up for the day and present it with Jonah." })
        assertEquals(listOf(2 to "Cancelled the gym."), AskEngine.candidates("Why did I cancel my gym membership?", notes).take(1))
        assertEquals(listOf("Neurologist appointment with Dr. Okafor.", "She increased the dose."), AskEngine.sentences(notes[2].second))
        assertTrue(AskEngine.candidates("What is the capital of Peru?", notes).isEmpty())
    }

    @Test fun aSentenceWhoseDoerIsInTheOneBefore() {
        // "What did Tom do after my seizure?": the answer doesn't say "Tom", the sentence before it does.
        val n18 = listOf(10 to "Tom was really kind about Wednesday. Told me to take the rest of the week, no questions asked, and Jonah covered the Leeds launch call for me. Back on Monday.")
        assertTrue(AskEngine.candidates("What did Tom do after my seizure?", n18).any { it.second.startsWith("Tom was really kind about Wednesday. Told me to take the rest of the week") })
        // A subjectless sentence the writer did keeps to itself.
        assertEquals(listOf(2 to "Cancelled the gym."), AskEngine.candidates("Why did I cancel my gym membership?", listOf(2 to "Cancelled the gym. £34 a month.")).take(1))
    }

    @Test fun aWordsFormsAreOneWord() {
        // "Who did I message the morning after my seizure?" wasn't offered "Messaged Tom…": "messaged" and "message" differed.
        val seizure = listOf(9 to "Rough morning. Took my Keppra late, at 11 instead of 8. Messaged Tom that I'd be offline until tomorrow.")
        assertTrue(AskEngine.candidates("Who did I message the morning after my seizure?", seizure).any { it.second == "Messaged Tom that I'd be offline until tomorrow." })
        assertEquals(AskEngine.stems("called phoned decided cancelled"), AskEngine.stems("call phone decide cancel"))
        assertEquals(setOf("messag"), AskEngine.stems("messages"))
    }
}
