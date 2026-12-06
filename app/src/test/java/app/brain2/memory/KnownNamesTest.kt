package app.brain2.memory

import org.junit.Assert.assertEquals
import org.junit.Test

class KnownNamesTest {
    @Test fun namesAndProperAliasesAreKept() {
        assertEquals(listOf("Anna", "Annie", "Riverside Clinic"), KnownNames.from(listOf(
            Triple("Anna", "PERSON", listOf("sister", "Annie")),
            Triple("Riverside Clinic", "ORGANIZATION", emptyList()))))
    }

    @Test fun roleWordsAndCountriesNameNobody() {
        assertEquals(emptyList<String>(), KnownNames.from(listOf(
            Triple("sister", "PERSON", emptyList()), Triple("manager", "PERSON", emptyList()), Triple("Japan", "LOCATION", emptyList()))))
    }

    @Test fun aNameIsKeptOnceWhateverItsCase() {
        assertEquals(listOf("Kyoto"), KnownNames.from(listOf(Triple("Kyoto", "LOCATION", listOf("KYOTO")), Triple("kyoto", "LOCATION", emptyList()))))
    }
}
