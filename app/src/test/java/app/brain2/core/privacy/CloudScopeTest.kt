package app.brain2.core.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudScopeTest {
    private val scope = CloudScope.build(
        spotted = listOf(NameSpotter.Name("Hotel Granvia", "name"), NameSpotter.Name("Anna", "name")),
        entities = listOf(
            Triple("Anna", "PERSON", listOf("sister", "Annie")), Triple("user", "PERSON", emptyList()),
            Triple("peanuts", "OBJECT", emptyList()), Triple("Dyson", "OBJECT", emptyList()), Triple("Hove", "LOCATION", emptyList()),
        ),
    )

    @Test fun peoplePlacesAndProperThingsAreHidden() {
        assertEquals(setOf("Anna", "Dyson", "Hove", "Hotel Granvia"), scope.map { it.canonical }.toSet())
        assertEquals("person", scope.single { it.canonical == "Anna" }.type)      // memory's type wins over the spotter's
        assertEquals("place", scope.single { it.canonical == "Hove" }.type)
    }

    @Test fun ordinaryWordsStayReadable() {
        assertTrue(scope.none { it.canonical == "peanuts" || it.canonical.equals("user", true) })
        assertEquals(listOf("Anna", "Annie"), scope.single { it.canonical == "Anna" }.aliases)   // "sister" is not a name
    }

    @Test fun longestFirstWithIdsOfTheirOwn() {
        assertEquals("Hotel Granvia", scope.first().canonical)
        assertEquals(scope.size, scope.map { it.id }.toSet().size)
        assertTrue(scope.all { it.id < 0 })
    }

    @Test fun theScopeHidesTheNamesInAPayload() {
        val sealed = CloudPayload.seal("Anna stayed at the Hotel Granvia and bought a Dyson in Hove with her sister.", scope, ConsentLevel.ONE_ITEM)
        val text = (sealed as CloudPayload.Outcome.Sealed).payload.text
        listOf("Anna", "Granvia", "Dyson", "Hove").forEach { assertFalse(it, text.contains(it)) }
        assertTrue(text.contains("sister"))
    }

    @Test fun aNameIsSpeltWithCapitalsAndTidied() {
        val scope = CloudScope.build(listOf(NameSpotter.Name("Aunt Carol", "person"), NameSpotter.Name("Called Daniel", "name")),
            listOf(Triple("aunt carol", "PERSON", emptyList())))
        assertEquals(listOf("Aunt Carol", "Daniel"), scope.map { it.canonical })
    }
}
