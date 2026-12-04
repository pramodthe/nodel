package app.brain2.memory

import org.junit.Assert.assertEquals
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
        assertNull(WhoIs.profile("Sofia", emptyList(), facts))
        // Seven facts: six lines and one more.
        val many = (1..7).map { WhoIs.Fact("Priya", "MET_$it", "user", null) }
        assertEquals(1, WhoIs.profile("Priya", who, many)!!.more)
    }

    @Test fun lowerCaseNamesFromVoiceNotesGetCapitals() {
        assertEquals("Aunt Carol", WhoIs.display("aunt carol", "PERSON"))
        assertEquals("Hove", WhoIs.display("hove", "LOCATION"))
        assertEquals("daniel's gig", WhoIs.display("daniel's gig", "EVENT"))
    }
}
