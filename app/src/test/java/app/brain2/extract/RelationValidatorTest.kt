package app.brain2.extract

import app.brain2.ai.Extraction
import app.brain2.ai.XRelation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Task 39.2: relationships are grounded, vocabulary-checked, normalised, and anchored to "me". */
class RelationValidatorTest {
    private val note = "Called Daniel about the flat. His sister is called Rosa. Tom, my manager, wants the deck. My contact there is Gemma at Halcyon."
    private fun v(vararg r: XRelation) = Validator.validate(note, "2026-10-15", Extraction(relations = r.toList())).relations

    @Test fun groundedFamilyRelation() {
        val r = v(XRelation("Rosa", "family_of", "sister", "Daniel", "His sister is called Rosa")).single()
        assertEquals("Rosa", r.subject); assertEquals("family_of", r.predicate); assertEquals("sister", r.qualifier); assertEquals("Daniel", r.obj)
    }

    @Test fun synonymsNormaliseAndInverseSwaps() {
        assertEquals("manages", v(XRelation("Tom", "boss_of", null, "me", "Tom, my manager")).single().predicate)
        val inv = v(XRelation("me", "reports_to", null, "Tom", "Tom, my manager")).single()
        assertEquals("Tom", inv.subject); assertEquals(Validator.ME, inv.obj)
        val fam = v(XRelation("Rosa", "sister_of", null, "Daniel", "His sister is called Rosa")).single()
        assertEquals("family_of", fam.predicate); assertEquals("sister", fam.qualifier)
        assertEquals("works_at", v(XRelation("Gemma", "works_for", null, "Halcyon", "My contact there is Gemma at Halcyon")).single().predicate)
    }

    @Test fun pronounEndpointsAreDropped() {
        assertTrue(v(XRelation("Rosa", "family_of", "sister", "His", "His sister is called Rosa")).none { it.obj == "His" })
    }

    @Test fun endpointsMustBeNamedNearTheQuote() {
        fun w(text: String, r: XRelation) = Validator.validate(text, "2026-10-15", Extraction(relations = listOf(r))).relations
        // Seen on device: Tom is named a sentence earlier, and "all my friends" isn't about him.
        assertTrue(w("Tom wanted an answer by Friday. Reasons — all my friends are here.",
            XRelation("Tom", "friend_of", null, "me", "all my friends are here")).none { it.subject == "Tom" })
        // A pronoun ("there", "her") points back to a name in the sentence before.
        assertEquals("Halcyon", w("Signed my first contract with Halcyon. My contact there is Gemma.",
            XRelation("Gemma", "works_at", null, "Halcyon", "My contact there is Gemma")).single().obj)
    }

    @Test fun quoteClippedBeforeMyTakesItBack() {
        val t = "Priya and I are taking it together, and living with my best friend beats living alone."
        val r = Validator.validate(t, "2026-10-15", Extraction(relations = listOf(XRelation("me", "friend_of", null, "Priya", "best friend")))).relations
        assertEquals("my best friend", r.single { it.predicate == "friend_of" }.quote)
    }

    @Test fun writerVariantsMapToMe() {
        assertEquals(Validator.ME, v(XRelation("Tom", "manages", null, "the writer", "Tom, my manager")).single().obj)
    }

    @Test fun rejectsUnknownPredicateUngroundedQuoteAndInventedNames() {
        assertTrue(v(XRelation("Tom", "likes", null, "me", "Tom, my manager")).isEmpty())
        assertTrue(v(XRelation("Tom", "manages", null, "me", "Tom is my boss since 2020")).isEmpty())
        assertTrue(v(XRelation("Priya", "friend_of", null, "me", "Tom, my manager")).isEmpty())
    }

    @Test fun relationEndpointsBecomeEntities() {
        val res = Validator.validate(note, "2026-10-15", Extraction(relations = listOf(XRelation("Rosa", "family_of", "sister", "Daniel", "His sister is called Rosa"))))
        assertTrue(res.entities.any { it.name == "Rosa" && it.type == "person" })
        assertTrue(res.entities.any { it.name == "Daniel" })
    }

    @Test fun normalizePredicateTable() {
        assertEquals(Triple("family_of", "aunt", false), Validator.normalizePredicate("aunt_of", null))
        assertEquals(Triple("manages", null, true), Validator.normalizePredicate("managed_by", null))
        assertNull(Validator.normalizePredicate("admires", null))
    }
}
