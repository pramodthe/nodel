package app.brain2.memory

import app.brain2.core.privacy.CloudScope
import app.brain2.core.privacy.Countries
import app.brain2.core.privacy.NameSpotter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone reads a message a sentence at a time; countries are not hidden from the cloud. */
class PhoneExtractionTest {
    @Test fun oneSentenceAtATime() {
        assertEquals(listOf("My hotel budget is $150 a night.", "I'm allergic to peanuts."),
            PhoneExtraction.pieces("My hotel budget is $150 a night. I'm allergic to peanuts."))
        assertEquals(listOf("I live in Tokyo, which is in the USA."), PhoneExtraction.pieces("I live in Tokyo, which is in the USA."))
        // A long note is read in at most 8 pieces.
        val note = (1..20).joinToString(" ") { "Line $it." }
        val pieces = PhoneExtraction.pieces(note)
        assertTrue(pieces.size <= PhoneExtraction.MAX_PIECES)
        assertEquals(note, pieces.joinToString(" "))
    }

    @Test fun theReadingsAreMerged() {
        val budget = MemExtraction(preferences = listOf(MemPreference("budget", "hotel budget is $150 a night", evidence = "My hotel budget is $150 a night")),
            entities = listOf(MemEntity("user", "PERSON")))
        val peanuts = MemExtraction(preferences = listOf(MemPreference("diet_health", "allergic to peanuts", evidence = "I'm allergic to peanuts")),
            entities = listOf(MemEntity("user", "PERSON"), MemEntity("peanuts", "OBJECT")))
        val both = PhoneExtraction.merge(listOf(budget, peanuts))
        assertEquals(listOf("hotel budget is $150 a night", "allergic to peanuts"), both.preferences.map { it.preference })
        assertEquals(listOf("user", "peanuts"), both.entities.map { it.name })
    }

    @Test fun countriesAreNotHidden() {
        listOf("Japan", "USA", "the United Kingdom", "United States", "Australia", "UK").forEach { assertTrue(it, Countries.isCountry(it)) }
        listOf("Tokyo", "Sydney", "Kyoto Station", "Anna", "Acme").forEach { assertFalse(it, Countries.isCountry(it)) }
        val scope = CloudScope.build(listOf(NameSpotter.Name("Japan", "place")), listOf(Triple("Tokyo", "LOCATION", emptyList()),
            Triple("USA", "LOCATION", emptyList()), Triple("Japan", "LOCATION", emptyList())))
        assertEquals(listOf("Tokyo"), scope.map { it.canonical })
    }
}
