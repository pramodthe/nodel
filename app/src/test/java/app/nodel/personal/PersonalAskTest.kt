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

    @Test fun anEmailSentIsAMessageNotAnAddress() {
        assertNull(asked("How did I feel when I sent the email turning down Leeds?"))
        assertNull(asked("What did Gemma say when I replied to her email?"))
        assertEquals(setOf(Kind.CONTACT), asked("What email did I give Rosa?")!!.kinds)
        assertEquals(setOf(Kind.CONTACT), asked("What's my work email?")!!.kinds)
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

    @Test fun whoGotItIsNotWhatItIsAbout() {
        val a = asked("What email did I give Rosa?")!!
        assertTrue(a.names.isEmpty())
        assertEquals(listOf("email"), a.topic)
    }

    @Test fun twoDetailsAskedTogether() {
        assertEquals(listOf("What's my blood type?", "What's my donor number?"), PersonalAsk.details("What's my blood type and my donor number?"))
        assertEquals(listOf("What's the Wi-Fi network?", "What's the Wi-Fi password?"), PersonalAsk.details("What's the Wi-Fi network and password?"))
        assertEquals(listOf("What's my NHS number?", "What's my blood group?"), PersonalAsk.details("What's my NHS number and blood group?"))
        assertEquals(null, PersonalAsk.details("What's my NHS number?"))
        assertEquals(null, PersonalAsk.details("What did I buy at Marks and Spencer?"))
    }

    @Test fun aLeadInIsNotWhatIsAsked() {
        assertEquals("what frame number do I give the police?", PersonalAsk.afterLeadIn("If my bike gets stolen, what frame number do I give the police?"))
        assertEquals("what's my NHS number?", PersonalAsk.afterLeadIn("I'm at the surgery reception, what's my NHS number?"))
        // The part after the comma asks for no detail: the whole question is kept.
        assertEquals("I need my NHS number for a form, what is it?", PersonalAsk.afterLeadIn("I need my NHS number for a form, what is it?"))
        assertEquals("frame", PersonalAsk.detailName("what frame number do I give the police?"))
        assertEquals("nhs", PersonalAsk.detailName("what's my NHS number?"))
        assertEquals(null, PersonalAsk.detailName("What's Rosa's phone number?"))
    }

    @Test fun aRequestIsNotAQuestion() {
        assertTrue(!app.nodel.agent.RouterRules.isQuestion("Remind me to call the dentist tomorrow at 10."))
        assertTrue(!app.nodel.agent.RouterRules.isQuestion("Call Rosa"))
        assertTrue(!app.nodel.agent.RouterRules.isQuestion("Text Mum that I'm on my way"))
        assertTrue(app.nodel.agent.RouterRules.isQuestion("Remind me of the bike lock code"))
        assertTrue(app.nodel.agent.RouterRules.isQuestion("Can you remind me what my NHS number is?"))
        assertTrue(app.nodel.agent.RouterRules.isQuestion("I need my NHS number for a form, what is it?"))
        // A request asked as a question, a reminder with a time first, and a statement.
        assertTrue(!app.nodel.agent.RouterRules.isQuestion("Can you call Rosa?"))
        assertTrue(!app.nodel.agent.RouterRules.isQuestion("Remind me tomorrow at 8am to take the Keppra refill to the pharmacy"))
        assertTrue(!app.nodel.agent.RouterRules.isQuestion("I've paid Priya back for the concert"))
        assertTrue(app.nodel.agent.RouterRules.isQuestion("Have I settled up with Priya for the tickets"))
    }

    @Test fun stems() {
        assertTrue(PersonalAsk.same("dentist", "dental"))
        assertTrue(PersonalAsk.same("allergic", "allergy"))
        assertTrue(!PersonalAsk.same("contents", "contact"))
        assertTrue(!PersonalAsk.same("registration", "registered"))
    }
}
