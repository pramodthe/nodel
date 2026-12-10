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

    @Test fun thePromisesOwnVerbDoneWithOneWordInCommonKeepsIt() {
        val table = promise("t", "book a table at the Thai place on Mill Road", "", "2026-12-05", "2026-12-02", "I promised I'd book a table at the Thai place on Mill Road for Saturday.")
        val booked = Said("n", d("2026-12-03"), "Booked the table at Bangkok Kitchen for Saturday at 7.")
        assertTrue(FollowUpRules.decide(listOf(table), listOf(booked))["t"] is Decision.Kept)
    }

    @Test fun aDeadlineWithNoVerbDoesntChainTwoTasksTogether() {
        val deck = promise("p", "send the Leeds deck", "Tom", "2026-11-22", "2026-11-17", "Tom asked for the Leeds deck by Monday — I promised I'd send it Sunday night.")
        val asked = Item("d", Kind.DEADLINE, "Tom asked for the Leeds deck", "", "Tom", d("2026-11-23"), false, "n10", d("2026-11-17"), deck.sentence)
        val review = Item("r", Kind.DEADLINE, "review the Leeds case study", "", "Tom", d("2026-12-18"), false, "n99", d("2026-12-15"), "Told Tom I'd review the Leeds case study by Friday the 18th.")
        for (order in listOf(listOf(deck, asked, review), listOf(review, asked, deck))) {
            val decided = FollowUpRules.decide(order, emptyList())
            assertEquals(Decision.Ask(d("2026-12-19"), "Did you review the Leeds case study?"), decided["r"])
            assertEquals(Decision.Same("p"), decided["d"])
        }
    }

    @Test fun aQuestionLeavesOutMustAndTheMonthIsAWholeMonth() {
        val cards = Item("c", Kind.DEADLINE, "Must post the Christmas cards", "", "", d("2026-12-18"), false, "n", d("2026-12-13"), "Must post the Christmas cards by the 18th.")
        assertEquals(Decision.Ask(d("2026-12-19"), "Did you post the Christmas cards?"), FollowUpRules.decide(listOf(cards), emptyList())["c"])
        val october = promise("o", "finish the Overstory before her book club", "Pri", "2026-10-01", "2026-08-09", "She made me promise to finish it before her book club in October.")
        assertEquals(d("2026-11-01"), FollowUpRules.askOn(october))
    }

    @Test fun youInPlansWordsIsTheUser() {
        val mum = promise("m", "talk to Mum before you say anything to anyone", "Mum", null, "2026-03-02", "Need to talk to Mum before I say anything to anyone.")
        assertEquals("Did you talk to Mum before you say anything to anyone?", FollowUpRules.question(mum))
    }

    @Test fun aMessageWithoutAPromiseIsNoItem() {
        assertNull(FollowUpRules.message("m", d("2026-10-19"), "Daniel", "Thanks, but no to the Kemp Town flat"))
        assertEquals(d("2026-11-30"), FollowUpRules.message("m", d("2026-11-08"), "Aunt Carol", "I'll send the £50 by the 30th")!!.due)
    }

    // ---- edited notes

    private fun item(id: String, sentence: String, source: String = "note-37", kind: FollowUpRules.Kind = FollowUpRules.Kind.PROMISE) =
        FollowUpRules.Item(id, kind, "send the Leeds deck", "me", "Tom", LocalDate.of(2026, 11, 22), false, source, LocalDate.of(2026, 11, 17), sentence)

    @Test fun anEditedSentenceKeepsItsAnswer() {
        val old = FollowUpRules.Prior("old", "note-37", FollowUpRules.Kind.PROMISE,
            "Tom asked for the Leeds deck by Monday — I promised I'd send it Sunday night.")
        // A typo fixed, or a few words changed: the same promise.
        assertEquals(mapOf("new" to "old"), FollowUpRules.carried(listOf(old),
            listOf(item("new", "Tom asked for the Leeds deck by Monday — I promised I'd send it on Sunday evening."))))
        // Another promise in the same note, a promise in another note, or a deadline: not the same.
        assertEquals(emptyMap<String, String>(), FollowUpRules.carried(listOf(old), listOf(item("mum", "Also promised Mum I'd visit on the 29th."))))
        assertEquals(emptyMap<String, String>(), FollowUpRules.carried(listOf(old),
            listOf(item("elsewhere", "Tom asked for the Leeds deck by Monday — I promised I'd send it Sunday night.", source = "note-38"))))
        assertEquals(emptyMap<String, String>(), FollowUpRules.carried(listOf(old),
            listOf(item("deadline", "Tom asked for the Leeds deck by Monday — I promised I'd send it Sunday night.", kind = FollowUpRules.Kind.DEADLINE))))
    }

    @Test fun eachPriorGoesToTheClosestNewSentenceOnly() {
        val old = FollowUpRules.Prior("old", "note-37", FollowUpRules.Kind.PROMISE, "I promised I'd send Tom the Leeds deck Sunday night.")
        val carried = FollowUpRules.carried(listOf(old), listOf(
            item("near", "I promised I'd send Tom the Leeds deck on Sunday night."),
            item("far", "I promised I'd send Tom the slides.")))
        assertEquals(mapOf("near" to "old"), carried)
    }
}
