package app.brain2.retrieval

import app.brain2.core.data.NoteDoc.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class DocFactsTest {
    private val today = LocalDate.of(2026, 12, 7)
    private val now = today.atTime(10, 0)
    private fun doc(type: String, merchant: String?, total: String?, date: String, appt: LocalDateTime? = null) =
        FoundDoc(1, "photo", type, "", date, null, merchant, total, appt, null, emptyList(), "", "")

    @Test fun amountAndTimeQuestionsAboutAKindOfDocument() {
        val bill = DocFacts.asks("How much was the energy bill?", today)!!
        assertEquals(DocFacts.Detail.AMOUNT, bill.detail)
        assertEquals(setOf(Type.INVOICE), bill.query.types)
        assertEquals(listOf("energy"), bill.query.about)
        val train = DocFacts.asks("When is my train?", today)!!
        assertEquals(DocFacts.Detail.WHEN, train.detail)
        assertEquals(setOf(Type.TICKET), train.query.types)
        assertEquals(DocFacts.Detail.AMOUNT, DocFacts.asks("What did the Argos receipt come to in total?", today)!!.detail)
    }

    @Test fun otherQuestionsAreLeftToTheAgents() {
        assertNull("no detail asked", DocFacts.asks("Show me the receipt for the kettle", today))
        assertNull("no kind of document", DocFacts.asks("When is my dentist appointment?", today))
        assertNull("no kind of document", DocFacts.asks("How much did I spend on coffee?", today))
        assertNull("a photo isn't a kind of document", DocFacts.asks("When did I take that photo?", today))
    }

    @Test fun answersFromTheDocumentsFields() {
        val bill = DocFacts.asks("How much was the energy bill?", today)!!
        assertEquals("Your Octopus Energy bill from 10 November 2026 came to £84.20.",
            DocFacts.answer(bill, doc(Type.INVOICE, "Octopus Energy", "£84.20", "2026-11-10"), null, now))
        assertNull("no total printed", DocFacts.answer(bill, doc(Type.INVOICE, "Octopus Energy", null, "2026-11-10"), null, now))
        val train = DocFacts.asks("When is my train?", today)!!
        assertEquals("Your Southern ticket is for Saturday 12 December at 08:12.",
            DocFacts.answer(train, doc(Type.TICKET, "SOUTHERN", null, "2026-12-12"), LocalDateTime.of(2026, 12, 12, 8, 12), now))
        assertEquals("Your Southern ticket was for Friday 27 November at 08:12, which has passed.",
            DocFacts.answer(train, doc(Type.TICKET, "SOUTHERN", null, "2026-11-27"), LocalDateTime.of(2026, 11, 27, 8, 12), now))
        assertEquals("Your Southern ticket is dated 27 November 2026.",
            DocFacts.answer(train, doc(Type.TICKET, "SOUTHERN", null, "2026-11-27"), null, now))
    }
}
