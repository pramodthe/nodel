package app.nodel.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MoneyTextTest {
    @Test fun aBillsDueDateLine() {
        assertEquals(java.time.LocalDate.of(2026, 12, 1), MoneyText.due("Amount due: £84.20\nDue date: 1 December 2026", java.time.LocalDate.of(2026, 11, 10)))
    }

    @Test fun amountsAreReadWithTheirSentence() {
        val a = MoneyText.amounts("Sent Halcyon invoice #014 for the brand guidelines — £1,800, payment within 30 days. Gemma says they loved it.")
        assertEquals(1, a.size)
        assertEquals(1800.0, a[0].value, 0.001)
        assertTrue(a[0].sentence.startsWith("Sent Halcyon invoice #014"))
        assertEquals(12.99, MoneyText.amounts("Bought Priya a thank-you book at Fernhill Books, £12.99, to give her.")[0].value, 0.001)
        // A receipt's lines are sentences of their own.
        assertEquals(2, MoneyText.amounts("LIGHTHOUSE HOME STORE\nDesk lamp, sage green   £24.00\nTOTAL   £24.00").size)
        assertEquals("Cancelled the gym.", MoneyText.amounts("Cancelled the gym. £34 a month and I've been twice.")[0].before)
    }

    @Test fun anInvoiceNumberAPeriodAndACancellation() {
        assertEquals("017", MoneyText.invoiceNumber("Sent Gemma all 24 icons and invoice #017 for £950"))
        assertEquals("014", MoneyText.invoiceNumber("Sent Halcyon invoice #014 for the brand guidelines"))
        assertNull(MoneyText.invoiceNumber("Agreed 24 icons for £950, due 31 October."))
        assertEquals("month", MoneyText.period("£34 a month and I've been twice since January."))
        assertEquals("month", MoneyText.period("The Kemp Town flat is £1,150 a month"))
        assertNull(MoneyText.period("£575 each is fine"))
        assertTrue(MoneyText.cancelled("Cancelled the gym. £34 a month"))
        assertFalse(MoneyText.cancelled("Paid Rosa my half of the holding deposit"))
    }

    @Test fun dueDatesAreReadAgainstTheNotesDate() {
        assertEquals(LocalDate.of(2026, 11, 14), MoneyText.due("invoice #017 for £950, payment within 14 days.", LocalDate.of(2026, 10, 31)))
        assertEquals(LocalDate.of(2026, 11, 6), MoneyText.due("a £300 holding deposit by 6 November", LocalDate.of(2026, 10, 28)))
        assertEquals(LocalDate.of(2026, 10, 31), MoneyText.due("Agreed 24 icons for £950, due 31 October.", LocalDate.of(2026, 10, 5)))
        assertEquals(LocalDate.of(2026, 11, 28), MoneyText.due("He says he'll pay me back on payday, the 28th.", LocalDate.of(2026, 11, 9)))
        assertNull(MoneyText.due("Halcyon paid the £1,800!", LocalDate.of(2026, 7, 28)))
    }

    @Test fun aWarrantysYears() {
        assertEquals(2, MoneyText.warrantyYears("LIGHTHOUSE HOME STORE\n2-YEAR WARRANTY\nProduct: Desk lamp"))
        assertNull(MoneyText.warrantyYears("Keep this card with your proof of purchase."))
    }
}
