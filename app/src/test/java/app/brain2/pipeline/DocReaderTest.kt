package app.brain2.pipeline

import app.brain2.core.data.NoteDoc.Type
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocReaderTest {
    private val receipt = "ARGOS\nBrighton Churchill Square\nKettle 1.7L stainless   £32.00\nTOTAL £32.00\nVISA CONTACTLESS\nThank you for shopping with us\n22/11/2026"
    private val clinic = "Fernhill Neurology Clinic\nNHS Trust\n18 November 2026\nDear Ms Maya Hart,\nFollowing your review with Dr A. Okafor, please attend:\n" +
        "Blood test: Friday 4 December 2026 at 9:15\nContinue levetiracetam 500 mg twice daily.\nYours sincerely,\nOutpatients team"

    @Test fun typesFromCueWords() {
        assertEquals(Type.RECEIPT, DocReader.guess(receipt).type); assertTrue(DocReader.guess(receipt).confident)
        assertEquals(Type.MEDICAL, DocReader.guess(clinic).type)
        assertEquals(Type.PRESCRIPTION, DocReader.guess("PRESCRIPTION\nBoots Pharmacy\nLevetiracetam 500 mg tablets\nTake one twice daily\nDispensed 20/11/2026").type)
        assertEquals(Type.TICKET, DocReader.guess("Southern Rail e-ticket\nBrighton to London Victoria\nDeparture 08:12\nCoach C Seat 42").type)
        assertEquals(Type.INVOICE, DocReader.guess("Octopus Energy\nInvoice 4471\nAmount due £84.20\nDue date 1 December 2026").type)
        assertEquals(Type.WARRANTY, DocReader.guess("Lighthouse Home Store\n2-year warranty\nModel no LH-200 Serial number 99812").type)
        assertEquals(Type.PHOTO, DocReader.guess("(photo with no readable text)").type)
        assertFalse(DocReader.guess("Shopping list: eggs, milk").confident)
    }

    @Test fun modelBreaksTiesOnlyWhenRulesAreUnsure() {
        assertEquals(Type.RECEIPT, DocReader.decide(DocReader.guess(receipt), "letter"))
        assertEquals(Type.TICKET, DocReader.decide(DocReader.Guess(Type.OTHER, 1, false), "ticket"))
        assertEquals(Type.OTHER, DocReader.decide(DocReader.Guess(Type.OTHER, 0, false), null))
    }

    @Test fun captionBeatsTheModelsTypeFieldWhenRulesAreUnsure() {
        assertEquals(Type.RECEIPT, DocReader.decide(DocReader.Guess(Type.RECEIPT, 2, false), "invoice", "Receipt for groceries from a supermarket"))
        assertEquals(Type.MEDICAL, DocReader.decide(DocReader.Guess(Type.OTHER, 0, false), "other", "Clinic letter about a blood test"))
        // Prices alone (OCR can lose the £ sign) make a till slip a confident receipt.
        assertTrue(DocReader.guess("CO-OP\nMilk 1.20\nBread 1.45\nApples 2.30\nTOTAL 4.95\nCash").confident)
    }

    @Test fun appointmentsAcrossLinesAndOnlyInTheFuture() {
        val now = LocalDateTime.of(2026, 11, 22, 18, 0)
        val a = DocReader.appointment(clinic, LocalDate.of(2026, 11, 18), now)!!
        assertEquals(LocalDateTime.of(2026, 12, 4, 9, 15), a.at); assertEquals("Blood test", a.what)
        val split = DocReader.appointment("Your next appointment:\nWednesday 3 December 2026, 14.30", LocalDate.of(2026, 11, 18), now)!!
        assertEquals(LocalDateTime.of(2026, 12, 3, 14, 30), split.at)
        assertNull(DocReader.appointment("Appointment: 2 November 2026 at 10:00", LocalDate.of(2026, 10, 20), now))
    }

    @Test fun printedDates() {
        assertEquals("2026-11-22", DocReader.printedDate(receipt))
        assertEquals("2026-11-18", DocReader.printedDate(clinic))
    }
}
