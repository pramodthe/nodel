package app.brain2.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** A "maybe the same" question reads in plain words. */
class SameTextTest {
    private val relations = setOf("WORKS_AT", "SIBLING_OF", "RESIDES_AT", "WANTS_TO_BE", "LIKES")

    @Test fun factsReadPlainly() {
        assertEquals("Tom Baker works at Acme", SameText.readable("Tom Baker WORKS_AT Acme", relations))
        assertEquals("Ben lives in Leeds", SameText.readable("Ben RESIDES_AT Leeds", relations))
        assertEquals("sibling of you", SameText.readable("SIBLING_OF user", relations))
        assertEquals("Acme", SameText.readable("Acme", relations))
    }

    @Test fun namesInCapitalsStay() {
        assertEquals("you want to be AI researcher", SameText.readable("user WANTS_TO_BE AI researcher", relations))
        assertEquals("IBM likes NASA", SameText.readable("IBM LIKES NASA", relations))
    }

    @Test fun whatTheyAre() {
        assertEquals("person", SameText.what("PERSON"))
        assertEquals("place", SameText.what("location"))
        assertEquals("thing", SameText.what("OBJECT"))
    }
}
