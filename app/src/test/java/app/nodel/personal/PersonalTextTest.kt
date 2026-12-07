package app.nodel.personal

import app.nodel.personal.PersonalText.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PersonalTextTest {
    private fun one(text: String, document: Boolean = false) = PersonalText.details(text, document).single()

    @Test fun aNumberWithItsLabel() {
        val d = one("Registered properly with Preston Park Surgery. My NHS number is 999 123 4567 — writing it here because I can never find the letter.")
        assertEquals(Kind.NUMBER, d.kind); assertEquals("NHS number", d.label); assertEquals("999 123 4567", d.value); assertEquals(PersonalText.ME, d.whose)
        assertEquals("DN 5830 214", one("Turns out I'm happy. My donor number is DN 5830 214.").value)
        assertEquals("AB-1234", one("My membership no. is AB-1234 and it renews in spring.").value)
    }

    @Test fun aDocumentsLabelledLines() {
        val doc = "HARBOUR MUTUAL INSURANCE\nContents insurance: renewal confirmation\n\nPolicyholder: Maya Hart\nAddress: Flat 3, 41 Ditchling Rise, Brighton\n" +
            "Policy number: HM-55821-C\nCover from: 3 June 2026\nNext renewal: 3 June 2027\nPremium: £9.40 a month by direct debit\n\nClaims and questions: 01632 960 552"
        val all = PersonalText.details(doc, document = true)
        assertEquals(listOf(Kind.ADDRESS, Kind.NUMBER, Kind.EXPIRY, Kind.CONTACT), all.map { it.kind })
        assertEquals("HM-55821-C", all[1].value)
        assertEquals(LocalDate.of(2027, 6, 3), all[2].until)
        assertEquals(PersonalText.ISSUER, all[3].whose); assertEquals("01632 960 552", all[3].value)
        assertEquals("WTU 2741 9K", one("Frame number: WTU 2741 9K", document = true).value)
        assertEquals("KX4T9P", one("Booking reference: KX4T9P", document = true).value)
    }

    @Test fun nothingFromLinesThatHoldNoDetail() {
        val receipt = "PEDAL WORKS\nUnit 4, Circus Yard, Brighton\n21/06/2026 11:05\nHybrid bike, grey £420.00\nTOTAL £454.99\nPatient: Maya Hart\nDate of purchase: 14/11/2026\nQuantity: 56"
        assertTrue(PersonalText.details(receipt, document = true).isEmpty())
    }

    @Test fun someoneElsesNumber() {
        val d = one("Rosa's number is 07700 900123 — text, don't call, she works nights.")
        assertEquals(Kind.CONTACT, d.kind); assertEquals("Rosa", d.whose); assertEquals("07700 900123", d.value)
        val mum = one("Updated my emergency contact at work: Mum, on 07700 900456.")
        assertEquals("Mum", mum.whose); assertEquals("emergency contact at work", mum.label)
        assertEquals("Bob", one("Bob's mobile is 07700 900111.").whose)
    }

    @Test fun theUsersOwnEmail() {
        val d = one("Gave her my email, maya.example@example.com, for the tenancy forms.")
        assertEquals(PersonalText.ME, d.whose); assertEquals("maya.example@example.com", d.value)
    }

    @Test fun aDocumentsPhoneIsTheSenders() {
        val d = one("To change your appointment, call 01632 960 314", document = true)
        assertEquals(PersonalText.ISSUER, d.whose); assertEquals("01632 960 314", d.value)
    }

    @Test fun passwordsAndCodes() {
        val wifi = PersonalText.details("New router at the flat. The Wi-Fi is Hart-Home-5G, password tidal-orchid-58. Mrs Okoye at number 39 has the spare key.")
        assertEquals(listOf("Hart-Home-5G", "tidal-orchid-58"), wifi.map { it.value })
        assertEquals(listOf("Wi-Fi network", "Wi-Fi password"), wifi.map { it.label })
        val lock = one("picked up the new bike from pedal works changed the lock combination to four seven one nine the frame number is on the receipt")
        assertEquals("four seven one nine", lock.value); assertEquals("lock combination", lock.label)
        assertEquals("2580", one("The door code is 2580, don't tell anyone.").value)
    }

    @Test fun expiryWithWhatRunsOut() {
        val d = one("Passport renewal finally came through — the new one runs until 9 January 2036. Put it in the blue folder.")
        assertEquals(Kind.EXPIRY, d.kind); assertEquals("passport", d.label); assertEquals(LocalDate.of(2036, 1, 9), d.until)
        assertEquals("licence", one("My licence expires on 4 March 2031.").label)
        // No year: a hold, not an expiry.
        assertTrue(PersonalText.details("She'll hold it for me until the end of October.").isEmpty())
    }

    @Test fun addressesMedicalDetails() {
        assertEquals("Flat 2, 14 Marlow Terrace, Brighton", one("From 9 January my address will be Flat 2, 14 Marlow Terrace, Brighton. Need to tell the bank.").value)
        assertEquals("O negative", one("Turns out I'm O negative, so they were very pleased.").value)
        assertEquals("penicillin", one("Told HR I'm allergic to penicillin while I was at it.").value)
    }

    @Test fun moneyAndDatesAreNotDetails() {
        assertTrue(PersonalText.details("Lent Jonah £60 last Tuesday. He says he'll pay me back on payday, the 28th.").isEmpty())
        assertTrue(PersonalText.details("Sent Halcyon invoice #014 for the brand guidelines — £1,800, payment within 30 days.").isEmpty())
    }
}
