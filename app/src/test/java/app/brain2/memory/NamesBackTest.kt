package app.brain2.memory

import org.junit.Assert.assertEquals
import org.junit.Test

class NamesBackTest {
    private val tokens = mapOf("[PERSON_1]" to "Anna", "[PLACE_12]" to "Hotel Granvia")

    @Test fun bracketedTokens() {
        assertEquals("Anna recommended Hotel Granvia.", NamesBack.restore("[PERSON_1] recommended [PLACE_12].", tokens))
    }

    @Test fun tokensTheModelWroteWithoutBrackets() {
        assertEquals("""{"source": "Anna", "target": "Hotel Granvia"}""",
            NamesBack.restore("""{"source": "PERSON_1", "target": "PLACE_12"}""", tokens))
    }

    @Test fun unknownTokensAndRelationTypesAreLeftAlone() {
        assertEquals("""{"type": "SIBLING_OF", "x": "[ORG_3]", "y": "PERSON_10"}""",
            NamesBack.restore("""{"type": "SIBLING_OF", "x": "[ORG_3]", "y": "PERSON_10"}""", tokens))
    }

    @Test fun aQuoteGetsTheMessagesOwnSpellingOfAName() {
        val message = "Tom Reed is my new climbing partner. Tom works at Acme Bakery and Tom’s birthday is on 14 March."
        val sealed = "[NAME_1] is my new climbing partner. [NAME_1] works at [NAME_2] and [NAME_1]'s birthday is on 14 March."
        val tokens = mapOf("[NAME_1]" to "Tom Reed", "[NAME_2]" to "Acme Bakery")
        assertEquals(listOf("Tom Reed", "Tom", "Acme Bakery", "Tom"), NamesBack.spellings(sealed, message))
        assertEquals("""{"subject": "Tom Reed", "object": "Acme Bakery", "evidence": "Tom works at Acme Bakery"}""",
            NamesBack.restore("""{"subject": "[NAME_1]", "object": "[NAME_2]", "evidence": "[NAME_1] works at [NAME_2]"}""", tokens, sealed, message))
    }

    @Test fun aStringThatIsNotAQuoteGetsTheFullName() {
        val tokens = mapOf("[NAME_1]" to "Tom Reed")
        assertEquals("""{"evidence": "Tom Reed is nice"}""",
            NamesBack.restore("""{"evidence": "[NAME_1] is nice"}""", tokens, "Met [NAME_1] today.", "Met Tom today."))
        // Texts that can't be lined up fall back to the table.
        assertEquals("""{"evidence": "Met Tom Reed"}""",
            NamesBack.restore("""{"evidence": "Met [NAME_1]"}""", tokens, "Met [NAME_1] today.", "Something else entirely"))
    }
}
