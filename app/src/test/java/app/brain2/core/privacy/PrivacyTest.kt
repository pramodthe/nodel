package app.brain2.core.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Task 12.5: redaction, PII scrubbing, rehydration, leak assertions, and the CloudPayload gate. */
class PrivacyTest {
    private val scope = listOf(
        ScopeEntity(1, "person", "Priya", listOf("Priya", "Pri"), "best friend"),
        ScopeEntity(2, "person", "Dr. Okafor", listOf("Dr. Okafor", "Okafor")),
        ScopeEntity(3, "place", "Kemp Town", listOf("Kemp Town")),
        ScopeEntity(4, "org", "Halcyon", listOf("Halcyon")),
    )

    @Test fun aliasesBecomeStableTokensLongestFirst() {
        val r = Redactor.redact("Pri and Priya met Dr. Okafor in Kemp Town. Okafor's advice was good.", scope)
        assertEquals("[PERSON_1] (best friend) and [PERSON_1] met [PERSON_2] in [PLACE_1]. [PERSON_2]'s advice was good.", r.text)
        assertEquals("Priya", r.map.tokens["[PERSON_1]"])
    }

    @Test fun relationshipLabelsAreRedactedToo() {
        val sc = listOf(ScopeEntity(1, "person", "Tom", listOf("Tom"), "Jonah's manager"), ScopeEntity(2, "person", "Jonah", listOf("Jonah")))
        val r = Redactor.redact("Tom wants the deck.", sc)
        assertFalse(r.text.contains("Jonah"))
        assertEquals("[PERSON_1] ([PERSON_2]'s manager) wants the deck.", r.text)
    }

    @Test fun matchesWholeWordsOnly() {
        val r = Redactor.redact("Halcyonic is not Halcyon. Priyanka is someone else.", scope)
        assertEquals("Halcyonic is not [ORG_1]. Priyanka is someone else.", r.text)
    }

    @Test fun piiIsScrubbed() {
        val t = PiiScanner.scrub("Call 07700 900123 or mail maya.example@example.com, see https://x.example/a, card ****4471, flat at 12 Sussex Street, BN2 1AB, ref 12345678")
        assertFalse(t.contains("07700")); assertFalse(t.contains("@")); assertFalse(t.contains("https")); assertFalse(t.contains("4471"))
        assertFalse(t.contains("Sussex Street")); assertFalse(t.contains("BN2")); assertFalse(t.contains("12345678"))
        assertTrue(t.contains("[PHONE]") && t.contains("[EMAIL]") && t.contains("[URL]") && t.contains("[CARD]") && t.contains("[ADDRESS]"))
    }

    @Test fun piiLeavesMoneyAndDatesAlone() {
        val t = PiiScanner.scrub("Paid £40 on 2026-11-02 at 9:15, invoice #014 for £1,800")
        assertEquals("Paid £40 on 2026-11-02 at 9:15, invoice #014 for £1,800", t)
    }

    @Test fun piiTokensAreReversibleOnDevice() {
        val r = Redactor.redact("Rosa's number is 07700 900123.", listOf(ScopeEntity(5, "person", "Rosa", listOf("Rosa"))))
        assertEquals("[PERSON_1]'s number is [PHONE_1].", r.text)
        assertEquals("Her number is 07700 900123 [2].", Rehydrator.apply("Her number is [PHONE_1] [2].", r.map))
        assertTrue(LeakAssertions.check(r.text, listOf("Rosa")).passed)
    }

    @Test fun rehydrationRestoresNames() {
        val r = Redactor.redact("Who is Priya?", scope)
        assertEquals("Priya is your best friend [1].", Rehydrator.apply("[PERSON_1] is your best friend [1].", r.map))
        // A small model sometimes writes the possessive inside the brackets.
        assertEquals("Jonah is moving up in Priya's place.", Rehydrator.apply("Jonah is moving up in [PERSON_1's] place.", r.map))
    }

    @Test fun leakAssertionsCatchAliasesPiiAndSize() {
        val known = scope.flatMap { it.aliases }
        assertTrue(LeakAssertions.check("[PERSON_1] met [PLACE_1]", known).passed)
        assertTrue(LeakAssertions.check("Priya met someone", known).failures.any { it.startsWith("A1") })
        assertTrue(LeakAssertions.check("ring 07700 900123", known).failures.any { it.startsWith("A3") })
        assertTrue(LeakAssertions.check("x".repeat(50), known, maxChars = 10).failures.any { it.startsWith("A4") })
        val quote = "I could not face another winter on the train every morning"
        assertTrue(LeakAssertions.check("note: $quote", known, listOf(quote)).failures.any { it.startsWith("A2") })
    }

    @Test fun sealRedactsAndPasses() {
        val o = CloudPayload.seal("Who is Priya? [1] (2026-10-12, Event) Coffee with Priya in Kemp Town", scope, ConsentLevel.ANSWER_FALLBACK)
        val p = (o as CloudPayload.Outcome.Sealed).payload
        assertFalse(p.text.contains("Priya")); assertFalse(p.text.contains("Kemp"))
    }

    @Test fun seededAliasLeakFailsA1() {
        // A nickname the graph knows about but that slipped past redaction (simulated) must be caught.
        assertFalse(LeakAssertions.check("[PERSON_1] said hello to Pri", listOf("Priya", "Pri")).passed)
    }

    @Test fun sealBlocksWhenAnAssertionFails() {
        val o = CloudPayload.seal("Who is Priya? " + "context ".repeat(50), scope, ConsentLevel.ANSWER_FALLBACK, maxChars = 100)
        assertTrue(o is CloudPayload.Outcome.Blocked)
        assertTrue((o as CloudPayload.Outcome.Blocked).report.failures.any { it.startsWith("A4") })
        // CloudPayload has a private constructor: `CloudPayload("raw", ...)` does not compile outside seal().
    }

    // Found 25 Nov in a real Reflect payload: the graph knew "Aunt Carol", a fact said just "Carol", and it went out.
    @Test fun aFirstNameOnItsOwnIsHiddenToo() {
        val sc = listOf(ScopeEntity(7, "person", "Uncle Desmond", listOf("Uncle Desmond")), ScopeEntity(8, "person", "Ines Ferreira", listOf("Ines Ferreira")))
        val r = Redactor.redact("Lend Desmond the ladder; Uncle Desmond's van is broken. Ferreira called.", sc)
        assertEquals("Lend [PERSON_1] the ladder; [PERSON_1]'s van is broken. [PERSON_2] called.", r.text)
        assertEquals("Desmond will come", Rehydrator.apply("[PERSON_1] will come", r.map).replace("Uncle Desmond", "Desmond"))
        assertTrue(CloudPayload.seal("Lend Desmond the ladder", sc, ConsentLevel.STRUCTURE) is CloudPayload.Outcome.Sealed)
    }

    @Test fun aLeakedNamePartFailsA1() {
        val parts = Redactor.nameParts(listOf("Uncle Desmond"))
        assertEquals(listOf("Desmond"), parts)
        assertTrue(LeakAssertions.check("[PERSON_1] said Desmond is away", listOf("Uncle Desmond"), nameParts = parts).failures.any { it.startsWith("A1") })
        assertTrue(leakedChars("ask Desmond", listOf("Uncle Desmond")) > 0)
    }

    @Test fun namePartsSkipTitlesRelationsAndGenericWords() {
        val parts = Redactor.nameParts(listOf("Aunt Rosalind", "Dr. Mbeki", "Kemp Town", "TESCO EXPRESS & PARTNERS", "The Green Café", "Mbeki"))
        assertEquals(listOf("Rosalind", "Kemp", "TESCO", "EXPRESS"), parts)
    }

    @Test fun lowercaseWordsThatMatchANamePartAreLeftAlone() {
        val sc = listOf(ScopeEntity(9, "person", "Will Okoro", listOf("Will Okoro")))
        val r = Redactor.redact("I will ask Will tomorrow; Okoro agreed.", sc)
        assertEquals("I will ask [PERSON_1] tomorrow; [PERSON_1] agreed.", r.text)
    }

    @Test fun thingsAreNotSplitIntoParts() {
        val sc = listOf(ScopeEntity(10, "thing", "Standing Desk", listOf("Standing Desk")))
        assertEquals("Standing at the [THING_1].", Redactor.redact("Standing at the Standing Desk.", sc).text)
    }

    @Test fun twoNameListsWithTheSameIdsNeverShareAToken() {
        // Memory's names and the name book's are built separately, and both number their ids from -1.
        val memory = listOf(ScopeEntity(-1, "thing", "Hotel Avenida", listOf("Hotel Avenida")), ScopeEntity(-2, "place", "Lisbon", listOf("Lisbon")))
        val book = listOf(ScopeEntity(-1, "thing", "Mount Takao", listOf("Mount Takao")), ScopeEntity(-2, "place", "Lisbon", listOf("Lisbon")))
        val r = Redactor.redact("Anna recommended Hotel Avenida in Lisbon; Ken hikes Mount Takao.", memory + book)
        assertFalse(r.text, "Hotel Avenida" in r.text || "Mount Takao" in r.text || "Lisbon" in r.text)
        val back = r.map.tokens
        assertEquals("one token each, and Lisbon only once", setOf("Hotel Avenida", "Lisbon", "Mount Takao"), back.values.toSet())
        assertEquals(3, back.size)
        assertEquals("Anna recommended Hotel Avenida in Lisbon; Ken hikes Mount Takao.",
            back.entries.fold(r.text) { acc, (token, name) -> acc.replace(token, name) })
    }

    @Test fun theCapitalisedSpellingOfANameIsPutBack() {
        val scope = listOf(ScopeEntity(-1, "person", "aunt carol", listOf("aunt carol")), ScopeEntity(-2, "person", "Aunt Carol", listOf("Aunt Carol")))
        val r = Redactor.redact("Call aunt carol about Mum's lunch", scope)
        assertEquals("Call Aunt Carol about Mum's lunch", app.brain2.memory.NamesBack.restore(r.text, r.map.tokens))
    }
}
