package app.nodel.personal

import app.nodel.personal.PersonalText.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalAskTest {
    private val known = listOf("Rosa", "Mum", "Seafront Dental Practice")
    private fun asked(q: String) = PersonalAsk.asked(q, known)

    @Test fun aQuestionSaysWhatKindOfDetail() {
        assertEquals(setOf(Kind.NUMBER, Kind.CONTACT), asked("What's my NHS number?")!!.kinds)
        assertTrue(Kind.SECRET in asked("What's the Wi-Fi password?")!!.kinds)
        assertTrue(Kind.EXPIRY in asked("When does my passport run out?")!!.kinds)
        assertTrue(Kind.MEDICAL in asked("What am I allergic to?")!!.kinds)
        assertEquals(setOf(Kind.CONTACT), asked("What's Rosa's email address?")!!.kinds)
        assertNull(asked("Who has my spare key?"))
        assertNull(asked("When's my next check-up at the dentist?"))
    }

    @Test fun whoseAndAboutWhat() {
        val a = asked("What's Rosa's phone number?")!!
        assertEquals(listOf("Rosa"), a.names); assertEquals(emptyList<String>(), a.topic)
        assertEquals(listOf("nhs"), asked("What's my NHS number?")!!.topic)
        assertEquals(listOf("bike", "frame"), asked("What's my bike's frame number?")!!.topic)
        assertEquals(listOf("emergency", "contact", "work"), asked("Who's my emergency contact at work?")!!.topic)
        val sister = asked("What's the phone number for Daniel's sister?")!!
        assertEquals(listOf("Daniel"), sister.names); assertEquals(listOf("sister"), sister.relations)
        assertEquals(listOf("Mum"), asked("What's my mum's mobile?")!!.names)
    }

    @Test fun aRequestIsNotAQuestion() {
        assertTrue(!PersonalAsk.isQuestion("Remind me to call the dentist tomorrow at 10."))
        assertTrue(!PersonalAsk.isQuestion("Call Rosa"))
        assertTrue(!PersonalAsk.isQuestion("Text Mum that I'm on my way"))
        assertTrue(PersonalAsk.isQuestion("Remind me of the bike lock code"))
        assertTrue(PersonalAsk.isQuestion("Can you remind me what my NHS number is?"))
        assertTrue(PersonalAsk.isQuestion("I need my NHS number for a form, what is it?"))
    }

    @Test fun stems() {
        assertTrue(PersonalAsk.same("dentist", "dental"))
        assertTrue(PersonalAsk.same("allergic", "allergy"))
        assertTrue(!PersonalAsk.same("contents", "contact"))
        assertTrue(!PersonalAsk.same("registration", "registered"))
    }
}
