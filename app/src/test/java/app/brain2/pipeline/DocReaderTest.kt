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

    @Test fun theNextAppointmentOfALetterAndATicketAsB16WritesThem() {
        // B16's clinic letter (two pages, read in order) and train ticket, on the night of 7 December 2026.
        val now = LocalDateTime.of(2026, 12, 7, 0, 30)
        val letter = "Fernhill Neurology Clinic\nRoyal Sussex County Hospital · NHS Trust\n18 November 2026\nDear Ms Maya Hart,\n" +
            "Thank you for attending your annual review with Dr A. Okafor.\nPlease attend:\nBlood test: Thursday 17 December 2026 at 9:15\n" +
            "Outpatients, Level 2, Barry Building\nPlease continue levetiracetam (Keppra) 500 mg twice daily.\n" +
            "Next review: 17 March 2027 at 10:30 with Dr A. Okafor.\nYours sincerely,\nOutpatients team"
        val a = DocReader.appointment(letter, LocalDate.of(2026, 11, 18), now)!!
        assertEquals("the first one ahead, not the review after it", LocalDateTime.of(2026, 12, 17, 9, 15), a.at)
        val ticket = "SOUTHERN\ne-ticket\nBrighton → London Victoria\nOff-Peak Return · Adult\nValid on 12 December 2026\n" +
            "Departure: Saturday 12 December 2026 08:12\nCoach C · Seat 42\nBooking reference: KX4T9P"
        assertEquals(LocalDateTime.of(2026, 12, 12, 8, 12), DocReader.appointment(ticket, LocalDate.of(2026, 11, 21), now)!!.at)
    }

    @Test fun totalsFromTheTotalLineOrTheSumOfThePrices() {
        // Prices read as a column after the names, as text recognition read a Waitrose receipt.
        val column = "WAITROSE & PARTNERS\nSourdough loaf\nFree range eggs x12\nOat milk\nCherry tomatoes\nTOTAL\nVISA ****4417\n" +
            "17/10/2026\n£2.80\n£1.90\n£3.95\n£2.10\n£10.75"
        assertEquals("£10.75", DocReader.total(column))
        assertEquals("£7.54", DocReader.total("Milk £1.15\nBread £1.40\nSubtotal £2.55\nTOTAL £7.54\nCASH £10.00\nCHANGE £2.46"))
        assertEquals("unclear: left to the model", null, DocReader.total("Tea £1.20\nCake £2.40\nTOTAL\nCASH £5.00"))
        assertEquals("no total word", null, DocReader.total("Room 2.50\n£1.00 £2.00 £3.00"))
    }

    @Test fun merchantAndTitleStayOnOneLine() {
        // As LFM3 copied them in B16 on 7 Dec, across a line break of the recognised text.
        assertEquals("SOUTHERN", DocReader.merchant("SOUTHERN\ne-ticket"))
        assertEquals("Fernhill Neurology Clinic", DocReader.merchant(" Fernhill Neurology Clinic\nRoyal Sussex County Hospital NHS Trust"))
        assertEquals("BOOTS PHARMACY", DocReader.merchant("BOOTS PHARMACY | North Street, Brighton"))
        assertEquals(null, DocReader.merchant("null"))
        assertEquals(null, DocReader.merchant(" \n "))
        assertEquals("Ticket from SOUTHERN", DocReader.title("ticket", null, DocReader.merchant("SOUTHERN\ne-ticket"), ""))
        assertEquals("Ticket from SOUTHERN e-ticket", DocReader.title("ticket", "Ticket from SOUTHERN\ne-ticket.", null, ""))
    }

    @Test fun printedDates() {
        assertEquals("2026-11-22", DocReader.printedDate(receipt))
        assertEquals("2026-11-18", DocReader.printedDate(clinic))
    }
}
