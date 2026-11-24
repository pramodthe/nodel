package app.brain2.extract

import app.brain2.extract.EntityResolver.Alias
import app.brain2.extract.EntityResolver.Resolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntityResolverTest {
    private val known = listOf(
        Alias(1, "person", "dr okafor"),
        Alias(2, "person", "priya"),
        Alias(3, "org", "halcyon"),
        Alias(4, "person", "rel:mum"),
    )

    @Test fun normalisesTitlesPossessivesAndPunctuation() {
        assertEquals("dr okafor", EntityResolver.normalize("Dr. Okafor's"))
        assertEquals("overstory", EntityResolver.normalize("The Overstory"))
    }

    @Test fun exactAliasResolvesToExisting() {
        val r = EntityResolver(known).resolve("Priya", "person")
        assertEquals(Resolution.Existing(2, "priya"), r)
    }

    @Test fun relationshipWordsShareOneEntity() {
        val r = EntityResolver(known)
        assertEquals(4L, (r.resolve("Mum", "person") as Resolution.Existing).entityId)
        assertEquals(4L, (r.resolve("my mom", "person") as Resolution.Existing).entityId)
    }

    @Test fun newRelationshipCreatesCanonicalName() {
        val r = EntityResolver(emptyList()).resolve("Mum", "person") as Resolution.New
        assertEquals("Mum", r.canonical); assertEquals("rel:mum", r.normalized)
    }

    @Test fun surnameOnlyAndTyposAreFuzzy() {
        val r = EntityResolver(known)
        assertEquals(1L, (r.resolve("Okafor", "person") as Resolution.Fuzzy).entityId)
        assertEquals(2L, (r.resolve("Priyah", "person") as Resolution.Fuzzy).entityId)
    }

    @Test fun rememberedDifferentDecisionBlocksFuzzy() {
        val r = EntityResolver(known, differentPairs = setOf("okafor" to "dr okafor"))
        assertTrue(r.resolve("Okafor", "person") is Resolution.New)
    }

    @Test fun unrelatedNameIsNew() {
        val r = EntityResolver(known).resolve("Daniel", "person") as Resolution.New
        assertEquals("Daniel", r.canonical)
    }

    @Test fun mentionsAddedDuringARunResolveLaterInTheSameNote() {
        val r = EntityResolver(emptyList())
        val first = r.resolve("Tom", "person") as Resolution.New
        r.add(Alias(9, "person", first.normalized))
        assertEquals(Resolution.Existing(9, "tom"), r.resolve("Tom", "person"))
    }

    @Test fun threeLetterNicknameLinksToTheOnlyMatchingPerson() {
        assertEquals(2L, (EntityResolver(known).resolve("Pri", "person") as Resolution.Fuzzy).entityId)
        val two = known + Alias(7, "person", "prisha")
        assertTrue(EntityResolver(two).resolve("Pri", "person") is Resolution.New)
    }

    @Test fun shortNamesAreNeverFuzzy() {
        val r = EntityResolver(listOf(Alias(5, "person", "tom")))
        assertTrue(r.resolve("Tim", "person") is Resolution.New)
    }

    @Test fun sharedWordDoesNotMergePlacesOrOrganisations() {
        val r = EntityResolver(listOf(EntityResolver.Alias(1, "place", "42 western road brighton"), EntityResolver.Alias(2, "thing", "leeds studio"),
            EntityResolver.Alias(3, "person", "dr okafor")))
        assertTrue(r.resolve("Brighton", "place") is EntityResolver.Resolution.New)
        assertTrue(r.resolve("Leeds", "place") is EntityResolver.Resolution.New)
        assertTrue(r.resolve("Okafor", "person") is EntityResolver.Resolution.Fuzzy)   // surname-only still links people
    }
}
