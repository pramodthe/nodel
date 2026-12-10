package app.nodel.agent.loop

import app.nodel.agent.loop.FollowUpRules.Decision
import app.nodel.agent.loop.FollowUpRules.Item
import app.nodel.agent.loop.FollowUpRules.Kind
import app.nodel.agent.loop.FollowUpRules.Said
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** What the follow-up rules promise, on Maya's own sentences. */
class FollowUpRulesTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun promise(id: String, what: String, person: String, due: String?, written: String, sentence: String, by: String = "me") =
        Item(id, Kind.PROMISE, what, by, person, due?.let(::d), false, "n-$id", d(written), sentence)

    @Test fun herOwnPromiseIsAskedTheDayAfterItWasDue() {
        val leeds = promise("p", "send the Leeds deck", "Tom", "2026-11-22", "2026-11-17", "Tom asked for the Leeds deck by Monday — I promised I'd send it Sunday night.")
        assertEquals(Decision.Ask(d("2026-11-23"), "Did you send the Leeds deck to Tom?"), FollowUpRules.decide(listOf(leeds), emptyList())["p"])
    }

    @Test fun someoneElsesPromiseIsNeverAsked() {
        val jonah = promise("p", "pay you back on payday", "me", "2026-11-28", "2026-11-09", "He says he'll pay me back on payday, the 28th.", by = "Jonah")
        assertTrue(FollowUpRules.decide(listOf(jonah), emptyList())["p"] is Decision.Skip)
    }

    @Test fun aLaterNoteInTheFirstPersonShowsItDone() {
        val deposit = Item("d", Kind.DEADLINE, "She needs references and a £300 holding deposit by , split between you and", "", "Priya",
            d("2026-11-06"), false, "n30", d("2026-10-28"), "She needs references and a £300 holding deposit by 6 November, split between me and Priya.")
        val paid = Said("n31", d("2026-11-04"), "Paid Rosa my half of the holding deposit, £150.")
        assertEquals(Decision.Kept("n31", d("2026-11-04"), paid.text), FollowUpRules.decide(listOf(deposit), listOf(paid))["d"])
    }

    @Test fun someoneElseDoingItIsNotEvidence() {
        // "She paid for both" is Priya paying, not Maya paying her back.
        val payBack = FollowUpRules.message("m", d("2026-04-11"), "Priya", "Thanks for the tickets, I'll pay you back")!!
        val sheePaid = Said("n14", d("2026-04-11"), "She paid for both on her card, so I owe her £40.")
        assertEquals(Decision.Ask(d("2026-04-18"), "Did you pay Priya back?"), FollowUpRules.decide(listOf(payBack), listOf(sheePaid))["m"])
    }

    @Test fun twoItemsAboutTheSameThingAreAskedOnce() {
        val april = promise("a", "design the invitations", "Aunt Carol", null, "2026-04-23", "I said I'd design the invitations.")
        val november = Item("n", Kind.DEADLINE, "get the invitations done", "", "Aunt Carol", d("2026-11-15"), false, "n34", d("2026-11-08"),
            "I need to send carol the money by the thirtieth and get the invitations done this week")
        val decided = FollowUpRules.decide(listOf(april, november), emptyList())
        assertEquals(Decision.Same("n"), decided["a"])
        assertEquals(Decision.Ask(d("2026-11-16"), "Did you get the invitations done?"), decided["n"])
    }

    @Test fun differentTasksForTheSamePersonStayApart() {
        val finish = promise("f", "finish the Overstory before her book club", "Pri", "2026-10-01", "2026-08-09", "She lent me her copy and made me promise to finish it before her book club in October.")
            .copy(month = true)
        val give = promise("r", "return her copy of The Overstory", "Priya", null, "2026-11-02", "Also need to return her copy of The Overstory.")
        val decided = FollowUpRules.decide(listOf(finish, give), emptyList())
        assertEquals(Decision.Ask(d("2026-11-01"), "Did you finish the Overstory before Pri's book club?"), decided["f"])
        assertEquals(Decision.Ask(d("2026-11-09"), "Did you return Priya's copy of The Overstory?"), decided["r"])
    }

    @Test fun habitsVagueWordsAndDocumentsAreNotAsked() {
        val items = listOf(
            promise("h", "walk to work along the seafront instead", "", null, "2026-05-19", "I'll walk to work along the seafront instead."),
            promise("v", "think about it", "Northlight", null, "2026-03-02", "I said I'd think about it."),
            Item("t", Kind.DEADLINE, "Departure", "", "", d("2026-11-27"), false, "doc:ticket", d("2026-11-27"), "Departure: Friday 27 November 2026 08:12"),
        )
        assertTrue(FollowUpRules.decide(items, emptyList()).values.all { it is Decision.Skip })
    }

    @Test fun aSentenceThatSaysItWasDoneIsKept() {
        val called = promise("c", "Called Daniel about the flat like", "Daniel", null, "2026-10-15", "Called Daniel about the flat like I said I would.")
        assertTrue(FollowUpRules.decide(listOf(called), emptyList())["c"] is Decision.Kept)
    }

    @Test fun aMessageWithoutAPromiseIsNoItem() {
        assertNull(FollowUpRules.message("m", d("2026-10-19"), "Daniel", "Thanks, but no to the Kemp Town flat"))
        assertEquals(d("2026-11-30"), FollowUpRules.message("m", d("2026-11-08"), "Aunt Carol", "I'll send the £50 by the 30th")!!.due)
    }
}
