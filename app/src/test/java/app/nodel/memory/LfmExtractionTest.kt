package app.nodel.memory

import app.nodel.memory.LfmExtraction.Entity
import app.nodel.memory.LfmExtraction.Scored
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LfmExtractionTest {
    // relate-memory's real extraction prompt for a message on the phone, with current facts added.
    private val system = javaClass.getResource("/memory/extract-prompt.txt")!!.readText()

    @Test fun theLibrarysPromptIsReadForWhatChangesPerMessage() {
        val r = LfmExtraction.parse(system)
        assertTrue(r.intro.startsWith("Extract entities"))
        assertFalse(r.assistant)
        assertEquals(27, r.factTypes.size)
        val resides = r.factTypes.first { it.name == "RESIDES_AT" }
        assertEquals(listOf("PERSON"), resides.from); assertEquals(listOf("LOCATION"), resides.to)
        assertEquals(listOf("PERSON", "ORGANIZATION"), r.factTypes.first { it.name == "OWNS" }.from)
        assertEquals("user: My hotel budget is \$150 a night. I'm allergic to peanuts.", r.earlier)
        assertEquals(listOf("peanuts"), r.known)
        assertEquals(listOf(Triple("user", "RESIDES_AT", "Hotel Granvia"), Triple("Anna", "SIBLING_OF", "user")), r.facts)
        assertEquals(listOf("hotel budget is \$150 a night.", "allergic to peanuts."), r.preferences)
    }

    @Test fun quotesAreTheMessagesOwnSentencesAndClauses() {
        assertEquals(listOf("My cousin Maria lives in Porto and works at Bluefin Press.", "My cousin Maria lives in Porto",
            "works at Bluefin Press", "I hate flights.", "I hate flights"),
            LfmExtraction.segments("My cousin Maria lives in Porto and works at Bluefin Press. I hate flights."))
    }

    @Test fun namesComeFromTheMessageOrMemory() {
        val n = LfmExtraction.names("We booked the Granvia for 5 nights.", listOf("Hotel Granvia"))
        assertTrue("Hotel Granvia" in n); assertTrue("Granvia" in n); assertTrue("booked" in n)
        assertFalse("a span never starts or ends with a small word", "the Granvia" in n || "Granvia for" in n)
    }

    @Test fun theGrammarHoldsEveryNameAndQuoteAsAnExactJsonString() {
        val g = LfmExtraction.thingsGrammar(LfmExtraction.parse(system), "Ana said \"hi\" to me.")
        assertTrue(g, "\"\\\"Ana\\\"\"" in g)
        assertTrue("a quote inside a quote is escaped for JSON and then for GBNF", "\\\\\\\"hi\\\\\\\"" in g)
        assertTrue(g.startsWith("root ::= "))
    }

    @Test fun everyAllowedFactIsACandidateOnce() {
        val types = LfmExtraction.parse(system).factTypes
        val c = LfmExtraction.candidates(listOf("user" to "PERSON", "Tom" to "PERSON", "Manchester" to "LOCATION"), types)
        assertTrue(Triple("Tom", "RESIDES_AT", "Manchester") in c)
        assertTrue(Triple("Tom", "SIBLING_OF", "user") in c)
        assertFalse("a symmetric fact is asked once, with the user as the target", Triple("user", "SIBLING_OF", "Tom") in c)
        assertFalse("not allowed by the ontology", c.any { it.second == "EMPLOYED_BY" })
        assertFalse(c.any { it.second == "ALIAS_OF" || it.second == "RELATED_TO" })
    }

    @Test fun d1ReadsTheFactInWords() {
        assertEquals("the writer lives in Tokyo", LfmExtraction.say("RESIDES_AT", "user", "Tokyo"))
        assertEquals("Tom is a brother or sister of the writer", LfmExtraction.say("SIBLING_OF", "Tom", "user"))
    }

    @Test fun onlySureFactsAreKeptOnePerPair() {
        val entities = listOf(Entity("Tom", "PERSON", emptyList()), Entity("Manchester", "LOCATION", emptyList()))
        val (kept, facts) = LfmExtraction.keep(entities, listOf(
            Scored("Tom", "SIBLING_OF", "user", 0.93), Scored("Tom", "KNOWS", "user", 0.93),
            Scored("Tom", "RESIDES_AT", "Manchester", 0.99), Scored("Tom", "LOCATED_AT", "Manchester", 0.97),
            Scored("Tom", "VISITED", "Manchester", 0.6)), emptyList())
        assertEquals(entities, kept)
        assertEquals(listOf(Triple("Tom", "SIBLING_OF", "user"), Triple("Tom", "RESIDES_AT", "Manchester")), facts.map { Triple(it.source, it.type, it.target) })
    }

    @Test fun aSpecificFactWinsOverAVagueOneD1LikesMore() {
        val entities = listOf(Entity("Kenji", "PERSON", emptyList()), Entity("Nintendo", "ORGANIZATION", emptyList()))
        val (_, facts) = LfmExtraction.keep(entities, listOf(Scored("Kenji", "LIKES", "Nintendo", 0.80),
            Scored("Kenji", "EMPLOYED_BY", "Nintendo", 0.73), Scored("Kenji", "KNOWS", "user", 0.7)), emptyList())
        assertEquals(listOf(Triple("Kenji", "EMPLOYED_BY", "Nintendo")), facts.map { Triple(it.source, it.type, it.target) })
    }

    @Test fun datesAmountsGenericWordsAndFragmentsAreNotEntities() {
        val entities = listOf("last week", "\$200", "hotel", "like", "last summer", "Riverside", "Riverside Clinic", "Granvia").map { Entity(it, "OBJECT", emptyList()) }
        val (kept, facts) = LfmExtraction.keep(entities, listOf(
            Scored("user", "BOOKED", "Granvia", 0.95), Scored("user", "USES", "\$200", 0.9), Scored("user", "VISITED", "Riverside", 0.9)),
            known = listOf("Hotel Granvia"))
        // "Riverside" is part of "Riverside Clinic" in the same message; "Granvia" keeps its name, memory's "Hotel Granvia"
        // or not (relate-memory decides that).
        assertEquals(listOf("Riverside Clinic", "Granvia"), kept.map { it.name })
        assertEquals(listOf(Triple("user", "BOOKED", "Granvia"), Triple("user", "VISITED", "Riverside Clinic")),
            facts.map { Triple(it.source, it.type, it.target) })
    }

    @Test fun noNameIsTakenFromMemoryButAPersonsOwn() {
        // Maya's address had been filed under an Argos receipt's "Brighton Churchill Square", bank cards under the dentist's
        // "Appointment card".
        fun target(e: Entity, known: List<String>, people: List<String> = emptyList()) =
            LfmExtraction.keep(listOf(e), listOf(Scored("user", "KNOWS", e.name, 0.95)), known, people).second.single().target
        assertEquals("Brighton", target(Entity("Brighton", "LOCATION", emptyList()), listOf("Brighton Churchill Square")))
        assertEquals("card", target(Entity("card", "OBJECT", emptyList()), listOf("Appointment card")))
        // A person: the same after titles, or a typo; a closer call stays apart.
        assertEquals("Aunt Carol", target(Entity("Carol", "PERSON", emptyList()), listOf("Aunt Carol"), listOf("Aunt Carol")))
        assertEquals("Priya", target(Entity("Priy", "PERSON", emptyList()), listOf("Priya"), listOf("Priya")))
        assertEquals("Pri", target(Entity("Pri", "PERSON", emptyList()), listOf("Priya"), listOf("Priya")))
        assertEquals("Tom", target(Entity("Tom", "PERSON", emptyList()), listOf("Tomas"), listOf("Tomas")))
        assertEquals("Daniel", target(Entity("Daniel", "PERSON", emptyList()), listOf("Danielle"), listOf("Danielle")))
        assertEquals(88.9, LfmExtraction.ratio("priy", "priya"), 0.05)
    }

    @Test fun evidenceIsTheSentenceThatNamesTheFact() {
        assertEquals("It's inside Kyoto Station.", LfmExtraction.sentenceFor("Anna recommended Hotel Granvia. It's inside Kyoto Station.", "Kyoto Station"))
    }

    @Test fun aMessageIsLearnedFromLfm3sNamesAndD1sAnswers() = runBlocking {
        val models = object : MemoryModels {
            override suspend fun extractOnPhone(prompt: String) = error("not used")
            override suspend fun textOnPhone(prompt: String) = error("not used")
            override suspend fun phoneModelName() = "test"
            override suspend fun textWithGrammar(prompt: String, grammar: String, maxTokens: Int) =
                """{"entities": [{"name": "Tom", "type": "PERSON", "aliases": ["brother"]}, {"name": "Manchester", "type": "LOCATION", "aliases": []}], "preferences": []}"""
            override fun canDecide() = true
            override suspend fun yesNo(state: String, questions: Map<String, String>) = questions.mapValues { (_, q) ->
                when {
                    "Tom lives in Manchester" in q -> 0.99
                    "Tom is a brother or sister of the writer" in q -> 0.93
                    "no longer true" in q && "Hotel Granvia" in q -> 0.9
                    else -> 0.1
                }
            }
        }
        val out = Json.parseToJsonElement(LfmExtraction.extract(system, "My brother Tom lives in Manchester.", models)).jsonObject
        val facts = out["relations"]!!.jsonArray.map { it.jsonObject.let { r -> "${r["source"]!!.jsonPrimitive.content} ${r["type"]!!.jsonPrimitive.content} ${r["target"]!!.jsonPrimitive.content}" } }
        assertEquals(listOf("Tom SIBLING_OF user", "Tom RESIDES_AT Manchester"), facts)
        assertEquals("My brother Tom lives in Manchester.", out["relations"]!!.jsonArray[0].jsonObject["evidence"]!!.jsonPrimitive.content)
        assertEquals(listOf("brother"), out["entities"]!!.jsonArray[0].jsonObject["aliases"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("user RESIDES_AT Hotel Granvia", out["ended"]!!.jsonArray.single().jsonObject.let { "${it["source"]!!.jsonPrimitive.content} ${it["type"]!!.jsonPrimitive.content} ${it["target"]!!.jsonPrimitive.content}" })
    }
}
