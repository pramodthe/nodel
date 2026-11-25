package app.brain2.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test fun adjectiveRoleWithMumAsOwner() {
        val r = RelationRules.extract("Aunt Carol, Mum's younger sister, wants to throw Mum a lunch.", listOf("Carol", "Mum"))
        assertTrue(r.toString(), r.any { it.subject == "Carol" && it.predicate == "family_of" && it.qualifier == "sister" && it.obj == "Mum" })
        assertTrue("Mum is never the subject of a sibling rule", r.none { it.subject == "Mum" && it.qualifier == "sister" })
    }

    @Test fun familyTitleCountsAsTheWritersOwn() {
        // Stored relations from "aunt carol rang" were deleted by maintenance for lacking "my".
        assertTrue(RelationRules.supported("family_of", "aunt carol", "carol", "person", Validator.ME, "person"))
        assertTrue(RelationRules.supported("family_of", "Aunt Carol", "Aunt Carol", "person", Validator.ME, "person"))
        assertFalse("another person's aunt", RelationRules.supported("family_of", "her aunt", "Carol", "person", Validator.ME, "person"))
        assertFalse("only family_of", RelationRules.supported("friend_of", "Aunt Carol", "Carol", "person", Validator.ME, "person"))
    }

    @Test fun nearQuote() {
        val t = "Tom wanted an answer by Friday. Reasons — all my friends are here. Pri came over. She lent me her copy."
        fun near(q: String, n: String) = t.indexOf(q).let { RelationRules.nearQuote(t, it, it + q.length, n) }
        assertFalse(near("all my friends are here", "Tom"))
        assertTrue(near("her copy", "Pri"))
        assertTrue(near("Tom wanted", "Tom"))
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

    // ---- relrules.v5: receipt header → located_in; wider works_at evidence (examples outside the bench notes)

    @Test fun receiptHeaderGivesShopLocatedInTown() {
        val text = "CORNER BOOKS\n15 Kings Parade, Cambridge\n02/12/2026 16:05\nPaperback   £9.99\nTOTAL   £9.99"
        val r = RelationRules.extract(text, emptyList()).single { it.predicate == "located_in" }
        assertEquals("CORNER BOOKS", r.subject); assertEquals("Cambridge", r.obj)
        assertEquals("org", r.subjectType); assertEquals("place", r.objectType)
        assertEquals(r.quote, text.substring(r.start, r.end))
    }

    @Test fun addressInProseIsNotAReceipt() {
        val text = "Met Sam for lunch.\n12 Bond Street, Brighton was packed."
        assertTrue(RelationRules.extract(text, listOf("Sam")).none { it.predicate == "located_in" })
        assertTrue(RelationRules.extract("Lunch at 12 Bond Street, Brighton with Sam", listOf("Sam")).none { it.predicate == "located_in" })
    }

    @Test fun ruleEndpointsKeepTheirTypes() {
        val note = "CORNER BOOKS\n15 Kings Parade, Cambridge\nTOTAL £9.99"
        val v = Validator.validate(note, "2026-12-02", app.brain2.ai.Extraction(facts = listOf(
            app.brain2.ai.XFact(type = "Purchase", summary = "Bought a paperback", quote = "TOTAL £9.99", confidence = "high"))))
        assertEquals("org", v.entities.single { it.name == "CORNER BOOKS" }.type)
        assertEquals("place", v.entities.single { it.name == "Cambridge" }.type)
        assertTrue(v.relations.any { it.subject == "CORNER BOOKS" && it.predicate == "located_in" && it.obj == "Cambridge" })
    }

    @Test fun worksAtAcceptsStartedAtAndRuns() {
        assertTrue(RelationRules.supported("works_at", "Jo has just started at Fenwick Labs", "Jo", "person", "Fenwick Labs", "org"))
        assertTrue(RelationRules.supported("works_at", "Raj, who runs the kitchen at Olive & Co", "Raj", "person", "Olive & Co", "org"))
        assertTrue(RelationRules.supported("works_at", "Sol heads the legal team at Arden", "Sol", "person", "Arden", "org"))
        assertFalse(RelationRules.supported("works_at", "Raj and I had coffee near Olive & Co", "Raj", "person", "Olive & Co", "org"))
    }

    // ---- relrules.v6: possessive pronoun with a single antecedent; qualifier must be what the quote states

    @Test fun pronounFriendAndSiblingLinkToTheOnePersonNamedBefore() {
        val r = RelationRules.extract("Lunch with Omar at the market. His sister Lina came too.", listOf("Omar", "Lina"))
        assertTrue(r.any { it.subject == "Lina" && it.predicate == "family_of" && it.qualifier == "sister" && it.obj == "Omar" })
        val f = RelationRules.extract("Walked the dog with Tess. Her friend Ben joined us at the park.", listOf("Tess", "Ben"))
        assertTrue(f.any { it.subject == "Ben" && it.predicate == "friend_of" && it.obj == "Tess" })
    }

    @Test fun pronounRuleSaysNothingWhenTheOwnerIsAmbiguousOrMissing() {
        assertTrue(RelationRules.extract("Drinks with Omar and Kofi. His friend Ben joined later.", listOf("Omar", "Kofi", "Ben"))
            .none { it.subject == "Ben" })
        assertTrue(RelationRules.extract("Her friend Ben joined later.", listOf("Ben")).none { it.subject == "Ben" })
    }

    @Test fun qualifierMustBeTheRoleTheQuoteStates() {
        assertEquals("brother", RelationRules.qualifierFromQuote("Omar's older brother", "uncle", "Omar"))   // stated relative to the object
        assertNull(RelationRules.qualifierFromQuote("Omar's older brother", "uncle"))                // not stated, not about the object: drop
        assertNull(RelationRules.qualifierFromQuote("Mum's younger sister", "mother", Validator.ME))   // seen on device: must not become "sister"
        assertEquals("sister", RelationRules.qualifierFromQuote("Omar's sister", null))                 // a missing role is filled
        assertEquals("aunt", RelationRules.qualifierFromQuote("Aunt Jo", "aunt"))
        assertEquals("mother", RelationRules.qualifierFromQuote("Mum", "mother"))
        assertNull(RelationRules.qualifierFromQuote("my mum and her sister", "aunt"))                  // two roles, neither is aunt
        // the role relative to the object wins over a title: Jo is Dad's sister, and "aunt" is her role to the writer
        assertEquals("sister", RelationRules.qualifierFromQuote("Aunt Jo, Dad's older sister", "aunt", "Dad"))
        assertEquals("cousin", RelationRules.qualifierFromQuote("my cousin Ines", "sister", Validator.ME))
        assertEquals("aunt", RelationRules.qualifierFromQuote("Aunt Jo", "aunt", Validator.ME))
    }
}
