package app.brain2.core.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NameSpotterTest {
    @Test fun ordinaryWordsAndFactLabelsAreNeverNames() {
        assertEquals(false, NameSpotter.canBeName("IN"))
        assertEquals(true, NameSpotter.canBeName("UK"))
        assertEquals(false, NameSpotter.canBeName("IN Japan"))
        assertEquals(true, NameSpotter.canBeName("Bank of England"))
    }

    @Test fun aQuestionsOpeningWordsAreNeverAName() {
        listOf("Which country", "What time", "Where", "How much").forEach { assertEquals(it, false, NameSpotter.canBeName(it)) }
        assertEquals(true, NameSpotter.canBeName("Hotel Avenida"))
    }

    @Test fun namesStoredByAnOlderRuleAreTidied() {
        assertEquals("Daniel", NameSpotter.tidy("Called Daniel"))
        assertEquals("Maya Hart", NameSpotter.tidy("Maya Hart collected"))
        assertEquals(null, NameSpotter.tidy("Hi"))
        assertEquals(null, NameSpotter.tidy("Oct"))
        assertEquals(null, NameSpotter.tidy("Desk"))
        assertEquals(null, NameSpotter.tidy("Hydroxy Total Cholesterol LDL Cholesterol HDL Cholesterol HbA1c"))
        assertEquals("Aunt Carol", NameSpotter.tidy("Aunt Carol"))
    }

    @Test fun aPhraseThatOpensASentenceIsNotAName() {
        assertEquals(null, NameSpotter.tidy("Desk lamp"))
        assertEquals(null, NameSpotter.tidy("Kettle 1.7L stainless"))
        assertEquals("Bank of England", NameSpotter.tidy("Bank of England"))
        assertEquals("Anna smith", NameSpotter.tidy("Anna smith", "person"))
    }

    @Test fun anEverydayWordAloneIsNeverAName() {
        assertFalse(NameSpotter.canBeName("Blood"))
        assertFalse(NameSpotter.canBeName("Please"))
        assertFalse("a card or a travel word isn't a name", NameSpotter.canBeName("VISA"))
        assertTrue("a first name that is also a word stays a name", NameSpotter.canBeName("Grace"))
        assertTrue("a surname that is also a word stays a name", NameSpotter.canBeName("Ward"))
        assertTrue("a name made of words stays a name", NameSpotter.canBeName("Blood Sciences"))
        assertFalse("its everyday word isn't hidden on its own", "Blood" in NameSpotter.nameParts(listOf("Blood Sciences")))
        assertTrue(NameSpotter.nameParts(listOf("Sussex Pathology")).contains("Sussex"))
    }

    @Test fun aFormsLabelsAreNotNames() {
        listOf("PLACE", "EXPIRY", "SURNAME", "GIVEN NAMES", "PERSONAL ID", "PLACE OF BIRTH", "HOLDER'S SIGNATURE", "DATE OF EXPIRY")
            .forEach { assertFalse(it, NameSpotter.canBeName(it)) }
        assertTrue("a real name is still a name", NameSpotter.canBeName("Kemp Town"))
    }

    @Test fun aTokenStoredAsANameIsNeverOne() {
        assertFalse(NameSpotter.canBeName("[PLACE_13]"))
    }
}
