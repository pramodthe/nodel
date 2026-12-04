package app.brain2.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FactTextTest {
    @Test fun theWriterIsYou() {
        assertEquals("Split a £300 deposit between you and Theo.", FactText.clean("Split a £300 deposit between the writer and Theo."))
        assertEquals("You do not know the answer.", FactText.clean("Writer does not know the answer."))
        assertEquals("Your bike was stolen.", FactText.clean("The writer's bike was stolen."))
        assertEquals("Lent you £20.", FactText.clean("Lent the user £20."))
        assertEquals("Ghostwriter booked.", FactText.clean("Ghostwriter booked."))
    }

    @Test fun emptyFactsAreNotShown() {
        assertTrue(FactText.isEmpty("No specific event mentioned."))
        assertTrue(FactText.isEmpty("Writer does not know something."))
        assertFalse(FactText.isEmpty("Went swimming."))
    }

    @Test fun aQuoteThatRepeatsTheSummaryIsSkipped() {
        assertTrue(FactText.quoteAddsNothing("Paid Theo back £40 for concert tickets.", "Paid Theo back the £40 for the concert tickets. Finally."))
        assertFalse(FactText.quoteAddsNothing("Decided to take the flat.", "living with my best friend beats living alone anyway"))
    }

    @Test fun answersAndCardsReadAsPlainText() {
        assertEquals("You spent £10.75 at Waitrose & partners on 17 Oct [3].", FactText.answer("You spent £10.75 at WAITROSE & partners on 2026-10-17 [3].", 2026))
        assertEquals("Paid on 3 Jan 2025.", FactText.answer("Paid on 2025-01-03.", 2026))
        assertEquals("NHS letter", FactText.answer("NHS letter", 2026))
        assertEquals("Things to do this week", FactText.sentence("Things To Do This Week"))
        assertEquals("Open with Priya", FactText.sentence("Open With Priya").replace("with", "with"))
    }

    @Test fun promisesAndPurchasesReadAsItems() {
        assertEquals("Send the deck by Friday", FactText.promise("Promise to send the deck by Friday."))
        assertEquals("Repeat medication on 18/12", FactText.promise("Commitment to repeat medication on 18/12."))
        assertEquals("Desk lamp", FactText.item("Purchase of a desk lamp"))
        assertTrue(FactText.isReceiptTotal("Total cost of purchases at LIGHTHOUSE HOME STORE was £28.49."))
        assertFalse(FactText.isReceiptTotal("Paid Theo back £40 for concert tickets."))
    }
}
