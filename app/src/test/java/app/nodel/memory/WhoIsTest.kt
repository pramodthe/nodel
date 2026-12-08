package app.nodel.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/** "Who is …?" answered from the graph. */
class WhoIsTest {
    private val people = listOf(WhoIs.Person("Priya", listOf("best friend")), WhoIs.Person("Paid Priya", emptyList()),
        WhoIs.Person("Daniel", emptyList()))

    @Test fun whoIsQuestionsGiveTheName() {
        assertEquals("Priya", WhoIs.asks("Who is Priya?"))
        assertEquals("Aunt Carol", WhoIs.asks("who's Aunt Carol"))
        assertEquals("Daniel", WhoIs.asks("Tell me about Daniel"))
        assertNull(WhoIs.asks("How much does Jonah owe me?"))
    }

    @Test fun aPersonMatchesByNameAliasOrTidiedName() {
        assertEquals(listOf("Priya", "Paid Priya"), WhoIs.matches("priya", people).map { it.name })
        assertEquals(listOf("Priya"), WhoIs.matches("best friend", people).map { it.name })
        assertEquals(emptyList<WhoIs.Person>(), WhoIs.matches("Sofia", people))
        assertEquals(listOf("Dr. Okafor"), WhoIs.matches("Dr Okafor", listOf(WhoIs.Person("Dr. Okafor", emptyList()))).map { it.name })
    }

    @Test fun theAnswerQuotesTheWords() {
        val facts = listOf(WhoIs.Fact("Priya", "KNOWS", "user", "Priya is my best friend"),
            WhoIs.Fact("Paid Priya", "LENT", "user", null), WhoIs.Fact("Daniel", "FRIEND_OF", "Priya", "Her friend Daniel joined us"),
            WhoIs.Fact("Tom", "WORKS_AT", "Northlight", "Tom"))
        val who = WhoIs.matches("Priya", people)
        assertEquals("Priya: your best friend.\n• Priya knows you: “Priya is my best friend”\n• Priya lent you\n• Daniel friend of Priya: “Her friend Daniel joined us”",
            WhoIs.answer("Priya", who, facts))
        // The same fact twice (once from "Paid Priya") is one line, and a relation word learned as a person says nothing.
        val twice = facts + WhoIs.Fact("Paid Priya", "KNOWS", "user", null) + WhoIs.Fact("sister", "SIBLING_OF", "Priya", null)
        assertEquals(WhoIs.answer("Priya", who, facts), WhoIs.answer("Priya", who, twice))
        assertNull(WhoIs.answer("Daniel", WhoIs.matches("Daniel", people), emptyList()))
    }

    @Test fun theProfileHoldsWhatTheCardShows() {
        val facts = listOf(WhoIs.Fact("Priya", "KNOWS", "user", "Priya is my best friend"), WhoIs.Fact("Paid Priya", "LENT", "user", null))
        val who = WhoIs.matches("Priya", people)
        val p = WhoIs.profile("Priya", who, facts)!!
        assertEquals("Priya", p.name)
        assertEquals(listOf("best friend"), p.also)
        assertEquals(listOf("Priya knows you" to "Priya is my best friend", "Priya lent you" to null), p.lines)
        assertEquals(0, p.more)
        assertEquals(WhoIs.answer("Priya", who, facts), WhoIs.text(p))
        // With a sentence from the notes, the card opens with it, not with the name before it ("Priya. Priya is…").
        assertEquals("Priya is your friend.\n• Priya knows you: “Priya is my best friend”\n• Priya lent you",
            WhoIs.text(p.copy(summary = "Priya is your friend.")))
        assertNull(WhoIs.profile("Sofia", emptyList(), facts))
        // Seven facts: four lines and three more.
        val many = (1..7).map { WhoIs.Fact("Priya", "MET_$it", "user", null) }
        assertEquals(3, WhoIs.profile("Priya", who, many)!!.more)
    }

    @Test fun lowerCaseNamesFromVoiceNotesGetCapitals() {
        assertEquals("Aunt Carol", WhoIs.display("aunt carol", "PERSON"))
        assertEquals("Hove", WhoIs.display("hove", "LOCATION"))
        assertEquals("daniel's gig", WhoIs.display("daniel's gig", "EVENT"))
    }

    // Maya's re-learned memory, 7 Dec: what Daniel is to the user comes first; "plans to visit Bond Street" only fills in.
    @Test fun tiesComeFirstAndVagueFactsOnlyFillIn() {
        // Names as NoteMemory passes them: a voice note's "daniel" already reads "Daniel".
        val who = listOf(WhoIs.Person("Daniel", emptyList()))
        val facts = listOf(WhoIs.Fact("Daniel", "PLANS_TO_VISIT", "Bond Street", "Coffee at the Bond Street café with Priya."),
            WhoIs.Fact("Daniel", "LIKES", "user", "Rang Daniel to say yes after all."),
            WhoIs.Fact("Rosa", "SIBLING_OF", "Daniel", "His sister is called Rosa."),
            WhoIs.Fact("Daniel", "KNOWS", "Priya", "Her friend Daniel joined us."))
        val p = WhoIs.profile("Daniel", who, facts)!!
        assertEquals(listOf("Rosa sibling of Daniel", "Daniel knows Priya"), p.lines.map { it.first })
        assertEquals(2, p.more)
    }

    // LFM3 on the Mac over Maya's notes, 7 Dec: the first sentence is kept when it is about the person.
    @Test fun theCardKeepsTheFirstSentenceAboutThePerson() {
        assertEquals("Rosa is Daniel's sister.", WhoIsModel.firstSentence("Rosa is Daniel's sister, according to source [1]. She works nights [3].", "Rosa"))
        assertEquals("Aunt Carol is Mum's younger sister.", WhoIsModel.firstSentence("Aunt Carol is Mum's younger sister [2][3]. She rang about Mum's sixtieth [1].", "Aunt Carol"))
        assertEquals(null, WhoIsModel.firstSentence("Sam is a person in the diary entries, but there is no source that describes Sam as a friend.", "Sam"))
        assertEquals(null, WhoIsModel.firstSentence("You are Gemma, your contact at Halcyon [2].", "Gemma"))
        assertEquals(null, WhoIsModel.firstSentence("NOT_FOUND", "Sam"))
        // The notes' and the letter's ways of writing the card's "Dr Okafor".
        assertEquals("Dr. Okafor is your neurologist.", WhoIsModel.firstSentence("Dr. Okafor is your neurologist [1][3].", "Dr Okafor"))
        assertEquals("Dr A. Okafor is your neurologist.", WhoIsModel.firstSentence("Dr A. Okafor is your neurologist [1].", "Dr Okafor"))
    }

    @Test fun aNoteNamesSomeoneWhateverItsDotsAndInitials() {
        assertTrue(WhoIsModel.names("Neurologist appointment with Dr. Okafor.", "Dr Okafor"))
        assertTrue(WhoIsModel.names("Thank you for attending your annual review with Dr A. Okafor.", "Dr Okafor"))
        assertTrue(WhoIsModel.names("Letter from Dr. Okafor's clinic", "Dr Okafor"))
        assertTrue(WhoIsModel.names("aunt carol rang about mum's sixtieth", "Aunt Carol"))
        assertTrue(!WhoIsModel.names("Tomorrow I'll call the clinic", "Tom"))
        assertTrue(!WhoIsModel.names("Carol rang", "Aunt Carol"))
    }

    @Test fun aGuessedTieInTheDiarysWordsIsDroppedToo() {
        assertEquals(null, WhoIsModel.withoutGuessedTie("Tom is my friend.", "Tom", listOf("Tom pulled me into the small meeting room after stand-up.")))
        assertEquals("Gemma is a contact at Halcyon who handles brand guidelines for their new tea range.",
            WhoIsModel.firstSentence("Gemma is a contact at Halcyon who handles brand guidelines for their new tea range, as noted in [1] and [2]. " +
                "She appears organised. NOT_FOUND", "Gemma"))
        assertEquals("Sam is a person mentioned in the sources; he asked how Priya was doing and was involved with her breakup.",
            WhoIsModel.firstSentence("Sam is a person mentioned in the sources; he asked how Priya was doing and was involved with her breakup [2]. He…", "Sam"))
        // A run-on sentence stops at the last comma before 120 characters.
        assertEquals("Priya is a person who bought concert tickets for you and themselves.",
            WhoIsModel.firstSentence("Priya is a person who bought concert tickets for the user and themselves [1], talked about her breakup with Sam and asked " +
                "the user not to tell anyone yet [2], ran into Sam at the station and was told she was doing fine [3]. She lent you a book [4].", "Priya"))
    }

    @Test fun aTieToTheUserIsKeptOnlyIfANoteStatesIt() {
        val daniel = listOf("Coffee at the Bond Street café with Priya. Her friend Daniel joined us — he's a sound engineer, really funny.",
            "Priya and I are going to take it together, and living with my best friend beats living alone anyway. Rang Daniel to say yes.")
        assertEquals("Daniel is a sound engineer who has a sister named Rosa.",
            WhoIsModel.withoutGuessedTie("Daniel is your friend, a sound engineer who has a sister named Rosa.", "Daniel", daniel))
        assertEquals("Priya is your friend.", WhoIsModel.withoutGuessedTie("Priya is your friend.", "Priya", daniel))
        assertEquals(null, WhoIsModel.withoutGuessedTie("Tom is your manager.", "Tom", listOf("Tom pulled me into the meeting room.")))
        assertEquals("Aunt Carol is Mum's younger sister.", WhoIsModel.withoutGuessedTie("Aunt Carol is Mum's younger sister.", "Aunt Carol", emptyList()))
    }
}
