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

    @Test fun anAmountSaidInWords() {
        val a = MoneyText.amounts("aunt carol rang about mum's sixtieth everyone's chipping in fifty pounds for a spa weekend for mum").single()
        assertEquals(50.0, a.value, 0.001)
        assertEquals("fifty pounds", a.written)
        assertEquals(575, MoneyText.said("five hundred and seventy five"))
        assertEquals(100, MoneyText.said("a hundred"))
        assertEquals(25, MoneyText.said("twenty-five"))
        assertEquals(null, MoneyText.said("a"))
        // Words alone aren't money, and "a pound coin" names no amount.
        assertTrue(MoneyText.amounts("it's five hundred and seventy five each which actually works").isEmpty())
        assertTrue(MoneyText.hasAmount("I owe Sam twenty quid"))
        assertTrue(!MoneyText.hasAmount("found a pound coin"))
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

    private fun purposes(text: String) = MoneyText.amounts(text).map { MoneyText.purpose(it) }

    @Test fun whatAnAmountWasForInMayasNotes() {
        assertEquals(listOf("the concert tickets"), purposes("Paid Priya back the £40 for the concert tickets. Finally."))
        assertEquals(listOf("his train back to Leeds"), purposes("Lent Jonah £60 last Tuesday for his train back to Leeds — his card got blocked."))
        assertEquals(listOf("holding deposit"), purposes("She needs references and a £300 holding deposit by 6 November, split between me and Priya."))
        assertEquals(listOf("into savings"), purposes("Cleared the credit card and put the last £400 into savings."))
        assertEquals(listOf("a thank-you book"), purposes("Bought Priya a thank-you book at Fernhill Books, £12.99, to give her along with hers on Saturday."))
        assertEquals(listOf("my half of the holding deposit"), purposes("Paid Rosa my half of the holding deposit, £150. Priya paid hers yesterday."))
        assertEquals(listOf("the gym"), purposes("Cancelled the gym. £34 a month and I've been twice since January."))
        assertEquals(listOf("the brand guidelines"), purposes("Sent Halcyon invoice #014 for the brand guidelines — £1,800, payment within 30 days."))
        assertEquals(listOf("The Kemp Town flat"), purposes("The Kemp Town flat is £1,150 a month, available from 9 January."))
        assertEquals(listOf("fixed fee"), purposes("£1,800 fixed fee, delivery end of June."))
        assertEquals(listOf("24 icons"), purposes("Agreed 24 icons for £950, due 31 October."))
        assertEquals(listOf<String?>(null), purposes("Halcyon paid the £1,800!"))
        assertEquals(listOf<String?>(null), purposes("£1,150 a month on my own is more than half my take-home pay and I'd have nothing left."))
        assertEquals(listOf<String?>(null), purposes("Priya and I are going to take it together — £575 each is fine."))
    }

    @Test fun whatAnAmountWasForInOtherWords() {
        assertEquals(listOf("a new kettle"), purposes("Spent £45 on a new kettle at Argos."))
        assertEquals(listOf("fixing the boiler"), purposes("Paid the plumber £120 for fixing the boiler."))
        assertEquals(listOf("Spotify"), purposes("£9.99 a month for Spotify, cancelled it today."))
        assertEquals(listOf("Rent"), purposes("Rent is £800 a month."))
        assertEquals(listOf("the cinema"), purposes("Owe Sam £20 for the cinema."))
    }
}
