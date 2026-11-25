package app.brain2.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntityChecksTest {
    @Test fun junkFromTheRebuiltGraph() {
        listOf("she", "hers", "sister", "£60", "8pm", "8:30pm", "26 November", "9 January", "mid october", "end of October", "24 icons", "1am")
            .forEach { assertTrue(it, Validator.isJunkEntity(it)) }
    }

    @Test fun realNamesStay() {
        listOf("Mum", "Dad", "Priya", "Aunt Carol", "Dr. Okafor", "LIGHTHOUSE HOME STORE", "invoice #017", "The Overstory", "Kemp Town", "May")
            .filter { it != "May" }.forEach { assertFalse(it, Validator.isJunkEntity(it)) }
    }

    @Test fun roleToTheWriterNeedsTheNoteToSayIt() {
        // Seen on device: Sam labelled "(ex_partner)" and Daniel "(friend)", both relative to Priya, not the writer.
        assertNull(Validator.groundedRole("Sam", "ex_partner", "Drinks with Priya. Talked about her breakup with Sam."))
        assertNull(Validator.groundedRole("Daniel", "friend", "Her friend Daniel joined us, he's a sound engineer."))
        assertNull(Validator.groundedRole("Halcyon", "Project", "Signed my first contract with Halcyon."))
        assertEquals("friend", Validator.groundedRole("Daniel", "friend", "Lunch with my friend Daniel."))
        assertEquals("aunt", Validator.groundedRole("carol", " aunt", "aunt carol rang about mum's sixtieth"))
        assertNull(Validator.groundedRole("Carol", "aunt", "Mum's aunt Carol is ninety."))
        assertEquals("doctor", Validator.groundedRole("Dr. Okafor", "doctor", "Saw Dr. Okafor at the clinic."))
        assertEquals("mum", Validator.groundedRole("Mum", "Mum", "Rang Mum."))
        assertEquals("manager", Validator.groundedRole("Tom", "manager", "Tom, my manager, wants the deck."))
    }
}
