package app.brain2.extract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real cases from the Maya memory. */
class TracesTest {
    private val priya = 3L; private val overstory = 20L
    private fun f(id: Long, type: String, summary: String, date: String, note: Long, ents: Set<Long> = emptySet(), reason: String? = null, noteText: String = "") =
        Traces.F(id, type, summary, summary, date, note, ents, reason, noteText)

    @Test fun fulfilledPromises() {
        val owe = f(232, "Commitment", "Owe Priya £40 for concert tickets.", "2026-04-11", 15, setOf(priya))
        val paid = f(210, "Purchase", "Paid Priya back £40 for concert tickets.", "2026-11-02", 31, setOf(priya))
        assertTrue(Traces.fulfils(owe, paid))
        val finish = f(250, "Commitment", "Promise to finish The Overstory before the book club.", "2026-08-09", 22, setOf(overstory, priya))
        val finished = f(284, "Event", "Finished The Overstory and cried at the end.", "2026-11-19", 39, setOf(overstory))
        assertTrue(Traces.fulfils(finish, finished))
        val split = f(270, "Commitment", "Split a £300 holding deposit between the writer and Priya.", "2026-10-28", 30, setOf(priya))
        val half = Traces.F(271, "Purchase", "Paid Rosa half of the holding deposit, £150.", "Paid Rosa half of the holding deposit, £150. Paid Rosa my half of the holding deposit, £150.", "2026-11-04", 31, emptySet())
        assertTrue(Traces.fulfils(split, half))
    }

    @Test fun finishingTheBookDoesNotReturnIt() {
        val giveBack = f(211, "Commitment", "Need to return Priya's copy of The Overstory.", "2026-11-02", 31, setOf(overstory, priya))
        // The real quote says "as promised" — about crying, not about returning the book.
        val finished = Traces.F(284, "Event", "Finished The Overstory and cried at the end.",
            "Finished The Overstory and cried at the end. Finally finished The Overstory. Cried at the end, as promised.", "2026-11-19", 39, setOf(overstory))
        assertFalse(Traces.fulfils(giveBack, finished))
    }

    @Test fun decisionLedToConsequenceInTheSameNote() {
        val walk = f(239, "Decision", "Decided to walk to work instead of going to the gym.", "2026-05-19", 17, reason = "actually enjoy it")
        val cancel = f(240, "Purchase", "Cancelled gym membership costing £34 a month.", "2026-05-19", 17)
        assertTrue(Traces.ledTo(walk, cancel))
        val other = f(241, "Event", "Lunch with Priya at Bincho.", "2026-05-19", 17)
        assertFalse(Traces.ledTo(walk, other))
        // Seen on device: the drinks that prompted "considering splitting the flat" are its cause, not its consequence.
        val considering = f(262, "Decision", "Considering splitting the Kemp Town flat because the cost works out.", "2026-10-24", 28)
        val drinks = f(261, "Event", "Drinks with Priya after work; Priya is moving out of the flat shared with Sam.", "2026-10-24", 28)
        assertFalse(Traces.ledTo(considering, drinks))
    }
}
