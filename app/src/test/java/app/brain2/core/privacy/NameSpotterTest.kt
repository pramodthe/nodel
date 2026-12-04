package app.brain2.core.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import app.brain2.memory.scope
import org.junit.Test

class NameSpotterTest {
    private fun caps(s: String) = NameSpotter.capitalised(s).map { it.text }

    @Test fun namesInsideASentence() {
        assertEquals(listOf("Anna", "Hotel Granvia"), caps("My sister Anna booked the Hotel Granvia for us."))
    }

    @Test fun aSentenceStartAloneIsNotAName() {
        assertEquals(listOf("Acme", "Google"), caps("Big news: I left Acme last week and joined Google."))
    }

    @Test fun aRunThatOpensASentenceIsAName() {
        assertEquals(listOf("Kyoto Station"), caps("Kyoto Station is huge."))
    }

    @Test fun daysMonthsAndTheWriterAreLeftOut() {
        assertEquals(listOf("Tom"), caps("On Friday I saw Tom, and in March I'm away."))
    }

    @Test fun possessiveAndCommaSeparatedNames() {
        assertEquals(listOf("Anna", "Tom", "Priya"), caps("We went to Anna's with Tom, Priya and the kids."))
    }

    @Test fun nothingToFind() {
        assertTrue(caps("my hotel budget went up to 200 a night.").isEmpty())
    }

    @Test fun mergeKeepsTheModelsTypeAndAddsWhatItMissed() {
        val text = "Manchester is in England. My brother Tom lives there."
        val names = NameSpotter.merge(text, listOf("Manchester" to "place", "user" to "person", "Paris" to "place"))
        assertEquals(setOf("Manchester" to "place", "England" to "name", "Tom" to "name"), names.map { it.text to it.type }.toSet())
    }

    @Test fun ordinaryLowerCaseWordsFromTheModelAreDropped() {
        val text = "My sister anna is allergic to peanuts."
        val names = NameSpotter.merge(text, listOf("sister" to "person", "peanuts" to "other", "anna" to "person"))
        assertEquals(listOf("anna" to "person"), names.map { it.text to it.type })
    }

    @Test fun rolesAndKindsOfPlacesAreNotNames() {
        // Nano listed these as a place and a person on the phone (30 Nov); hidden, each became a token of its own.
        assertEquals(listOf("Anna" to "person"), NameSpotter.merge("What is near the museum my sister Anna suggested?",
            listOf("museum" to "place", "sister" to "person", "Anna" to "person")).map { it.text to it.type })
        assertEquals(emptyList<String>(), NameSpotter.merge("What did my manager ask me to do?", listOf("manager" to "person")).map { it.text })
        // A name typed in lower case is still a name.
        assertEquals(listOf("priya"), NameSpotter.merge("my manager priya called", listOf("manager" to "person", "priya" to "person")).map { it.text })
        // Names the book already holds by mistake are not hidden.
        val scope = CloudScope.build(listOf(NameSpotter.Name("museum", "place"), NameSpotter.Name("manager", "person"),
            NameSpotter.Name("Kyoto National Museum", "place")), emptyList())
        assertEquals(listOf("Kyoto National Museum"), scope.map { it.canonical })
        // Nor by memory's own model, which reads the name book directly.
        val book = app.brain2.memory.InMemoryNameBook()
        kotlinx.coroutines.runBlocking {
            book.add(listOf(NameSpotter.Name("museum", "place"), NameSpotter.Name("manager", "person"), NameSpotter.Name("Anna", "person")))
            assertEquals(listOf("Anna"), book.scope().map { it.canonical })
        }
    }

    @Test fun mergeIsLongestFirst() {
        val names = NameSpotter.merge("I met Dr Okafor at Riverside Clinic.", listOf("Okafor" to "person", "Riverside Clinic" to "org"))
        assertEquals("Riverside Clinic", names.first().text)
    }

    @Test fun ordinaryWordsAndFactLabelsAreNeverNames() {
        assertEquals(listOf("Tokyo", "Japan"), caps("- user RESIDES_AT Tokyo\n- Tokyo LOCATED_IN Japan\nAnd IN the end OF it"))
        assertEquals(emptyList<String>(), NameSpotter.merge("we met in town", listOf("in" to "place", "of" to "name")).map { it.text })
        assertEquals(false, NameSpotter.canBeName("IN"))
        assertEquals(true, NameSpotter.canBeName("UK"))
        assertEquals(false, NameSpotter.canBeName("IN Japan"))
        assertEquals(true, NameSpotter.canBeName("Bank of England"))
    }

    @Test fun aQuestionsOpeningWordsAreNeverAName() {
        listOf("Which country", "What time", "Where", "How much").forEach { assertEquals(it, false, NameSpotter.canBeName(it)) }
        assertEquals(true, NameSpotter.canBeName("Hotel Avenida"))
    }

    @Test fun aVerbOrGreetingThatOpensTheSentenceIsNotPartOfTheName() {
        assertEquals(listOf("Daniel", "Priya", "Jonah"), caps("Called Daniel about the flat. Texted Priya after. Lent Jonah my bike."))
        assertEquals(listOf("Maya"), caps("Hi Maya, how are you?"))
        assertEquals(listOf("Kyoto Station"), caps("Kyoto Station is huge."))
    }

    @Test fun aLongRunOfCapitalsIsAHeadingNotAName() {
        assertEquals(listOf("Sussex Pathology"), caps("Results from Sussex Pathology\nLiver Function Bilirubin Albumin Iron Studies Ferritin"))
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
        assertFalse("its everyday word isn't hidden on its own", "Blood" in Redactor.nameParts(listOf("Blood Sciences")))
        assertTrue(Redactor.nameParts(listOf("Sussex Pathology")).contains("Sussex"))
    }

    @Test fun aFormsLabelsAreNotNames() {
        listOf("PLACE", "EXPIRY", "SURNAME", "GIVEN NAMES", "PERSONAL ID", "PLACE OF BIRTH", "HOLDER'S SIGNATURE", "DATE OF EXPIRY")
            .forEach { assertFalse(it, NameSpotter.canBeName(it)) }
        assertTrue("a real name is still a name", NameSpotter.canBeName("Kemp Town"))
    }

    @Test fun aKnownPersonsEverydaySurnameIsStillHidden() {
        val sarah = ScopeEntity(1, "person", "Sarah Low", listOf("Sarah Low"))
        val sealed = CloudPayload.seal("Ask Dr Low about fasting.", listOf(sarah), ConsentLevel.ONE_ITEM)
        assertTrue(sealed is CloudPayload.Outcome.Sealed)
        assertFalse((sealed as CloudPayload.Outcome.Sealed).payload.text.contains("Low"))
    }

    @Test fun brain2sOwnTokensAreNeverTakenForAName() {
        // "PLACE" learned as a name by mistake must not break "[PLACE_1]" nor trip the leak check.
        val scope = listOf(ScopeEntity(1, "place", "Brighton", listOf("Brighton")), ScopeEntity(2, "name", "PLACE", listOf("PLACE")))
        val sealed = CloudPayload.seal("I live in Brighton. Place of birth: Poznan.", scope, ConsentLevel.ONE_ITEM)
        assertTrue(sealed is CloudPayload.Outcome.Sealed)
        val text = (sealed as CloudPayload.Outcome.Sealed).payload.text
        assertTrue(text, text.contains("[PLACE_1]")); assertFalse(text, text.contains("[[" ))
    }

    @Test fun aReadableWordIsntHiddenAsAPartButTheWholeNameIs() {
        val clinic = ScopeEntity(1, "org", "Brighton Fertility Clinic", listOf("Brighton Fertility Clinic"))
        val sealed = CloudPayload.seal("Scan at Brighton Fertility Clinic. Weather in Brighton?", listOf(clinic), ConsentLevel.ONE_ITEM,
            readable = listOf("Brighton")) as CloudPayload.Outcome.Sealed
        assertFalse(sealed.payload.text.contains("Fertility")); assertTrue(sealed.payload.text.contains("Weather in Brighton?"))
    }

    @Test fun aTokenStoredAsANameIsNeverOne() {
        assertFalse(NameSpotter.canBeName("[PLACE_13]"))
        // Memory stored "[PLACE_13]" as a place; with 13 places the request has a real [PLACE_13] token, which must pass.
        val scope = CloudScope.build(emptyList(), listOf(Triple("[PLACE_13]", "LOCATION", emptyList<String>())) +
            (1..13).map { Triple("Town$it", "LOCATION", emptyList<String>()) })
        val text = (1..13).joinToString(", ") { "Town$it" }
        assertTrue(CloudPayload.seal(text, scope, ConsentLevel.ONE_ITEM) is CloudPayload.Outcome.Sealed)
    }
}
