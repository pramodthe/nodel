package app.brain2.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelationRulesTest {
    @Test fun rejectsInventedRelationsSeenOnDevice() {
        // From B10.1 run 1: "me partner_of Mum", "Halcyon friend_of me", "me owns Lighthouse Home Store" (receipt line)
        assertFalse(RelationRules.supported("partner_of", "Mum would be four hours away", "me", "person", "Mum", "person"))
        assertFalse(RelationRules.supported("friend_of", "Signed my first freelance contract with Halcyon", "Halcyon", "org", "me", "person"))
        assertFalse(RelationRules.supported("colleague_of", "Tom wanted an answer by Friday", "me", "person", "Tom", "person"))
    }

    @Test fun keepsSupportedRelations() {
        assertTrue(RelationRules.supported("family_of", "His sister is called Rosa", "Rosa", "person", "Daniel", "person"))
        assertTrue(RelationRules.supported("works_at", "My contact there is Gemma", "Gemma", "person", "Halcyon", "org"))
        assertTrue(RelationRules.supported("friend_of", "Her friend Daniel joined us", "Daniel", "person", "Priya", "person"))
    }

    @Test fun deterministicPatterns() {
        val r = RelationRules.extract("Called Daniel about the flat. Daniel's sister is called Rosa. Visit Mum on the 29th. Tom, my manager, wants it.",
            listOf("Daniel", "Rosa", "Tom"))
        assertTrue(r.any { it.subject == "Rosa" && it.predicate == "family_of" && it.qualifier == "sister" && it.obj == "Daniel" })
        assertTrue(r.any { it.subject == "Mum" && it.qualifier == "mother" && it.obj == Validator.ME })
        assertTrue(r.any { it.subject == "Tom" && it.predicate == "manages" && it.obj == Validator.ME })
        r.forEach { assertEquals(it.quote, "Called Daniel about the flat. Daniel's sister is called Rosa. Visit Mum on the 29th. Tom, my manager, wants it.".substring(it.start, it.end)) }
    }

    @Test fun myFriendPattern() {
        val r = RelationRules.extract("Coffee with my friend Priya.", listOf("Priya"))
        assertEquals("friend_of", r.single().predicate)
    }

    @Test fun relationsToMeNeedFirstPerson() {
        assertFalse(RelationRules.supported("friend_of", "Her friend Daniel joined us", "Daniel", "person", "me", "person"))
        assertTrue(RelationRules.supported("friend_of", "my friend Daniel joined us", "Daniel", "person", "me", "person"))
    }

    @Test fun worksAtNeedsEmploymentWording() {
        assertFalse(RelationRules.supported("works_at", "the Leeds launch work", "me", "person", "Leeds launch work", "unknown"))
        assertTrue(RelationRules.supported("works_at", "My contact there is Gemma", "Gemma", "person", "Halcyon", "org"))
    }

    @Test fun auntAndQualifiers() {
        val r = RelationRules.extract("Aunt Carol rang about Mum's lunch.", emptyList())
        assertTrue(r.any { it.subject == "Aunt Carol" && it.qualifier == "aunt" && it.obj == Validator.ME })
        assertEquals("sister", RelationRules.normalizeQualifier("younger sister"))
    }
}
