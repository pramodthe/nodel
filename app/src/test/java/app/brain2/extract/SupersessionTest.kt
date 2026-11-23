package app.brain2.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Real chains from the Maya memory (testdata/maya): the flat (declined → considering → taken) and the deck (Sunday → Thursday). */
class SupersessionTest {
    private val flat = 50L; private val priya = 3L; private val tom = 7L
    private val declined = Supersession.F(259, "Decision", "Decided not to go for the Kemp Town flat due to financial constraints. Decided not to go for the Kemp Town flat.", "2026-10-19", setOf(flat), 27)
    private val considering = Supersession.F(262, "Decision", "Considering splitting the Kemp Town flat because the cost works out. if we split it it's five hundred and seventy five each which actually works", "2026-10-24", setOf(flat), 28,
        summary = "Considering splitting the Kemp Town flat because the cost works out.",
        noteText = "she asked if I'd think again about the kemp town flat. if we split it it's five hundred and seventy five each which actually works")
    // As extracted on device: linked only to Priya, quote from another sentence; the change cue is in the note text.
    private val taken = Supersession.F(264, "Decision", "Decided to take the Kemp Town flat together with Priya because living with a best friend is preferable to living alone. living with my best friend beats living alone anyway.", "2026-10-27", setOf(priya), 29,
        summary = "Decided to take the Kemp Town flat together with Priya because living with a best friend is preferable to living alone.",
        noteText = "Changed my mind about the Kemp Town flat. Priya and I are going to take it together — £575 each is fine, and living with my best friend beats living alone anyway.")
    private val deckSunday = Supersession.F(212, "Commitment", "Promise to send the Leeds deck by Sunday night. I promised I'd send it Sunday night", "2026-11-17", setOf(tom), 10)
    private val deckThursday = Supersession.F(215, "Commitment", "Promise to send the Leeds deck by Thursday night. I promised to send it Thursday night", "2026-11-20", setOf(tom), 40)

    @Test fun flatChain() {
        val p = Supersession.pairs(listOf(declined, considering, taken)).map { it.second.id to it.first.id }.toSet()
        assertEquals(setOf(259L to 264L, 262L to 264L), p)   // musing (262) does not replace the decision; taking it replaces both
    }

    @Test fun deckRescheduled() {
        assertEquals("rescheduled", Supersession.reason(deckSunday, deckThursday))
    }

    @Test fun unrelatedAndSameNoteAndEventsAreLeftAlone() {
        val leeds = Supersession.F(192, "Decision", "Decided to turn down the Leeds relocation due to family and career.", "2026-03-18", setOf(tom), 1)
        assertNull(Supersession.reason(leeds, taken))
        assertNull(Supersession.reason(declined, declined.copy(id = 999, date = "2026-10-20")))     // same note
        val e1 = Supersession.F(1, "Event", "Called Daniel about the flat", "2026-10-15", setOf(flat), 26)
        val e2 = Supersession.F(2, "Event", "Changed my mind, called Daniel about the flat again", "2026-10-20", setOf(flat), 27)
        assertNull(Supersession.reason(e1, e2))                                                  // events happened; not replaced
        assertNotNull(Supersession.reason(declined, taken))
        // Seen on device: same person only, different commitments; one accepted, one declined, different work.
        val invitations = Supersession.F(234, "Commitment", "Will design invitations for Mum's surprise lunch.", "2026-04-23", setOf(9L), 20)
        val visit = Supersession.F(217, "Commitment", "Visit Mum on the 29th.", "2026-11-21", setOf(9L), 41)
        assertNull(Supersession.reason(invitations, visit))
        val accepted = Supersession.F(202, "Decision", "Accepted another request from the Halcyon freelance project despite feeling drained.", "2026-09-14", setOf(11L), 21)
        val declinedWork = Supersession.F(204, "Decision", "Declined extra rebrand work due to fear but feeling lighter.", "2026-09-29", setOf(11L), 22)
        assertNull(Supersession.reason(accepted, declinedWork))
    }
}
