package app.brain2.graph

import app.brain2.ai.Prompts
import app.brain2.extract.Validator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OntologyTest {
    @Test fun promptVocabularyMatchesOntology() {
        // The extraction prompt is versioned text (changing it re-runs extraction over every note), so a test keeps it in step.
        val prompt = Prompts.extract("2026-01-01", "x")
        Ontology.PREDICATES.forEach { assertTrue("prompt is missing predicate $it", prompt.contains(it)) }
        val listed = Regex("\\b[a-z]+(?:_[a-z]+)*_(?:of|at|in)\\b|\\bmanages\\b|\\bowns\\b").findAll(prompt).map { it.value }.toSet()
        assertTrue("prompt lists predicates the ontology lacks: ${listed - Ontology.PREDICATES}", (listed - Ontology.PREDICATES).isEmpty())
    }

    @Test fun domainAndRange() {
        assertFalse(Ontology.allows("friend_of", "org", "person"))        // Halcyon cannot be a friend
        assertTrue(Ontology.allows("works_at", "person", "org"))
        assertFalse(Ontology.allows("works_at", "person", "person"))
        assertTrue(Ontology.allows("client_of", "org", "person"))
        assertTrue(Ontology.allows("lives_in", "person", null))           // unknown type is not held against it
    }

    @Test fun rangeEntailmentTypesUnknownEndpoints() {
        assertEquals(Ontology.Cls.ORGANIZATION, Ontology.inferClass("works_at", asSubject = false))
        assertEquals(Ontology.Cls.PERSON, Ontology.inferClass("client_of", asSubject = false))
        assertEquals(Ontology.Cls.PLACE, Ontology.inferClass("lives_in", asSubject = false))
    }

    @Test fun relateSchemaHasIdentityConstraintsAndIndexes() {
        val ddl = Ontology.ddl()
        listOf("Meta" to "key", Ontology.ENTITY_LABEL to "id", "Fact" to "id", "Note" to "id").forEach { (label, prop) ->
            assertTrue("missing uniqueness on $label.$prop",
                ddl.any { it.startsWith("CREATE CONSTRAINT") && it.contains("(n:$label)") && it.contains("n.$prop IS UNIQUE") })
        }
        Ontology.Cls.entries.forEach { c -> assertTrue("missing index on ${c.table}.id", ddl.any { it.contains("FOR (n:${c.table}) ON (n.id)") }) }
        assertTrue("schema must be idempotent", ddl.all { "IF NOT EXISTS" in it })
        assertFalse("no table DDL", ddl.any { "TABLE" in it })
    }

    @Test fun guardEnforcesDomainAndRangeLikeTheOldTypedTables() {
        // Typed edges must stay inside the ontology's domain × range.
        assertNull(Ontology.guard("works_at", Ontology.Cls.PERSON, Ontology.Cls.ORGANIZATION))
        assertNotNull(Ontology.guard("works_at", Ontology.Cls.ORGANIZATION, Ontology.Cls.ORGANIZATION))
        assertNotNull(Ontology.guard("friend_of", Ontology.Cls.ORGANIZATION, Ontology.Cls.PERSON))
        assertNotNull(Ontology.guard("not_a_predicate", Ontology.Cls.PERSON, Ontology.Cls.PERSON))
        // Every pair the old tables allowed is still allowed, and every other pair is refused.
        Ontology.relations.forEach { r ->
            Ontology.Cls.entries.forEach { s ->
                Ontology.Cls.entries.forEach { o ->
                    assertEquals("${r.id}: $s -> $o", s in r.domain && o in r.range, Ontology.guard(r.id, s, o) == null)
                }
            }
        }
    }

    @Test fun synonymsAndInversesComeFromOntology() {
        assertEquals(Triple("manages", null, true), Validator.normalizePredicate("reports_to", null))
        assertEquals(Triple("family_of", "mother", false), Validator.normalizePredicate("mum_of", null))
        assertEquals("works_at", Validator.normalizePredicate("employed_by", null)?.first)
    }
}
