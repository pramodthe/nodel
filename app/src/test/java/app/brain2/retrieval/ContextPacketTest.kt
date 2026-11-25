package app.brain2.retrieval

import org.junit.Assert.assertEquals
import org.junit.Test

class ContextPacketTest {
    @Test fun relationshipSentences() {
        assertEquals("Rosa is Daniel's sister", ContextPacket.sentence("Rosa", "family_of", "sister", "Daniel"))
        assertEquals("Mum is your mother", ContextPacket.sentence("Mum", "family_of", "mother", "You"))
        assertEquals("You and Priya are friends", ContextPacket.sentence("You", "friend_of", null, "Priya"))
        assertEquals("Gemma works at Halcyon", ContextPacket.sentence("Gemma", "works_at", null, "Halcyon"))
        assertEquals("Sam is Priya's ex-partner", ContextPacket.sentence("Sam", "ex_partner_of", null, "Priya"))
        assertEquals("You and Sam used to be partners", ContextPacket.sentence("You", "ex_partner_of", null, "Sam"))
    }
}
