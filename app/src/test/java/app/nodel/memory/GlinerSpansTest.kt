package app.nodel.memory

import app.nodel.core.ai.Gliner
import app.nodel.core.ai.Gliner.Span
import org.junit.Assert.assertEquals
import org.junit.Test

/** GLiNER2.5's spans become the entities memory learns about (LfmExtraction.fromSpans), and its JSON is read (Gliner). */
class GlinerSpansTest {
    private fun names(spans: List<Span>, text: String) = LfmExtraction.fromSpans(spans, text).map { "${it.name}/${it.type}/${it.aliases}" }

    @Test fun aTitleJoinsTheNameAfterIt() {
        val text = "Saw Dr. Okafor at the Riverside Clinic."
        assertEquals(listOf("Dr Okafor/PERSON/[]", "Riverside Clinic/ORGANIZATION/[]"),
            names(listOf(Span("Okafor", "PERSON", 0.97), Span("Dr.", "PERSON", 0.6), Span("Riverside Clinic", "ORGANIZATION", 0.9)), text))
    }

    // What GLiNER2.5 gave on the phone: its span stops at the dot.
    @Test fun aSpanThatStopsAtAnInitialsDotTakesTheSurname() {
        assertEquals(listOf("Dr Okafor/PERSON/[]"), names(listOf(Span("Dr A.", "PERSON", 0.98)), "Requested by: Dr A. Okafor"))
        assertEquals(listOf("Dr Okafor/PERSON/[]"), names(listOf(Span("Dr.", "PERSON", 0.97)), "Neurologist appointment with Dr. Okafor."))
        assertEquals(listOf("Dr Mensah/PERSON/[]"), names(listOf(Span("Dr L.", "PERSON", 0.98)), "Dentist: Dr L. Mensah"))
        assertEquals(listOf("Dr Okafor/PERSON/[]"), names(listOf(Span("Dr.", "PERSON", 0.97)), "Letter from Dr. Okafor's clinic."))
        // A name at a sentence's end isn't joined to the next sentence.
        assertEquals(listOf("Tom/PERSON/[]"), names(listOf(Span("Tom.", "PERSON", 0.9)), "I met Tom. Then we left."))
    }

    // A lower-case name is a role word to the memory library, which merged Maya's "tom" (her boss) into Jonah.
    @Test fun aLowerCaseNameFromAVoiceNoteGetsCapitals() {
        fun c(name: String, type: String = "PERSON") = LfmExtraction.capitalised(LfmExtraction.Entity(name, type, emptyList())).name
        assertEquals("Tom", c("tom"))
        assertEquals("Aunt Carol", c("aunt carol"))
        assertEquals("sister", c("sister"))
        assertEquals("best friend", c("best friend"))
        assertEquals("mum", c("mum"))
        assertEquals("kemp town", c("kemp town", "LOCATION"))
        assertEquals("Priya", c("Priya"))
    }

    @Test fun pronounsPossessivesAndRepeatsAreDropped() {
        val text = "rang daniel about the flat. His sister Rosa says she'll hold it. Priya's book club."
        assertEquals(listOf("Rosa/PERSON/[]", "daniel/PERSON/[]", "Priya/ORGANIZATION/[]"),
            names(listOf(Span("daniel", "PERSON", 0.99), Span("Rosa", "PERSON", 0.995), Span("She", "PERSON", 0.7),
                Span("Priya's", "ORGANIZATION", 0.6), Span("rosa", "PERSON", 0.5)), text))
    }

    @Test fun aRoleTheMessageGivesIsAnotherName() {
        assertEquals(listOf("Ana/PERSON/[sister]"), names(listOf(Span("Ana", "PERSON", 0.9)), "My sister Ana lives in Porto."))
        assertEquals(listOf("Tom/PERSON/[boss]"), names(listOf(Span("Tom", "PERSON", 0.9)), "Lunch with Tom, my boss."))
    }

    @Test fun longVoiceNotesAreReadInPieces() {
        val voice = (1..200).joinToString(" ") { "word$it" }
        assertEquals(listOf(80, 80, 40), Gliner.pieces(voice).map { it.split(" ").size })
        assertEquals(listOf("Hi Rosa.", "See you at 6!"), Gliner.pieces("Hi Rosa. See you at 6!"))
    }

    @Test fun glinerRsAnswersAreRead() {
        val json = """{"entities": {"PERSON": [{"text": "Rosa", "confidence": 0.99, "start": 4, "end": 8}], "LOCATION": ["Hove"], "EVENT": []}}"""
        assertEquals(listOf(Span("Rosa", "PERSON", 0.99), Span("Hove", "LOCATION", 1.0)), Gliner.parse(json))
        assertEquals(emptyList<Span>(), Gliner.parse("""{"entities": {}}"""))
    }

    @Test fun aFamilyTieTheMessageNamesDecidesTheFact() {
        val rosa = listOf(LfmExtraction.Entity("Rosa", "PERSON", emptyList()))
        val scored = listOf(LfmExtraction.Scored("user", "PARENT_OF", "Rosa", 0.7), LfmExtraction.Scored("Rosa", "PARENT_OF", "user", 0.4),
            LfmExtraction.Scored("Rosa", "RESIDES_AT", "Seville", 0.9))
        assertEquals(listOf(0.0, 0.99, 0.9), LfmExtraction.byRole(rosa, "My mother Rosa lives in Seville.", scored).map { it.probability })
        assertEquals(listOf(0.99, 0.0, 0.9), LfmExtraction.byRole(rosa, "My daughter Rosa lives in Seville.", scored).map { it.probability })
        assertEquals(scored, LfmExtraction.byRole(rosa, "Rosa lives in Seville.", scored))
        assertEquals(scored, LfmExtraction.byRole(rosa, "Rosa, my sister's friend, lives in Seville.", scored))
    }

    @Test fun rolesAndTestCodesAreNotPeople() {
        val text = "Called Daniel. His sister is called Rosa. MCV 79 L."
        assertEquals(listOf("Daniel/PERSON/[]", "Rosa/PERSON/[]"), names(listOf(Span("Daniel", "PERSON", 0.99), Span("His sister", "PERSON", 0.8),
            Span("Rosa", "PERSON", 0.97), Span("MCV", "PERSON", 0.6)), text))
    }

    @Test fun aFamilyOrManagingTieNeedsAWordForIt() {
        val s = listOf(LfmExtraction.Scored("user", "PARENT_OF", "Rosa", 0.8), LfmExtraction.Scored("user", "MANAGES", "Tom", 0.9),
            LfmExtraction.Scored("Rosa", "RESIDES_AT", "Hove", 0.9))
        assertEquals(listOf(0.0, 0.0, 0.9), LfmExtraction.withCues("Rosa's number is 07700 900123. Tom asked for the deck.", s).map { it.probability })
        assertEquals(listOf(0.8, 0.9, 0.9), LfmExtraction.withCues("My daughter Rosa lives in Hove; I manage Tom's team.", s).map { it.probability })
    }

    // d1 stands in: yes for "priya", no for anything else; it is asked only about one-word names that aren't people.
    private class FakeD1 : MemoryModels {
        val asked = mutableListOf<String>()
        override suspend fun extractOnPhone(prompt: String) = throw UnsupportedOperationException()
        override suspend fun textOnPhone(prompt: String) = throw UnsupportedOperationException()
        override suspend fun phoneModelName() = "fake"
        override suspend fun textWithGrammar(prompt: String, grammar: String, maxTokens: Int) = throw UnsupportedOperationException()
        override fun canDecide() = true
        override suspend fun yesNo(state: String, questions: Map<String, String>): Map<String, Double> {
            asked += questions.values
            return questions.mapValues { (_, q) -> if ("\"priya\"" in q) 0.9 else 0.1 }
        }
    }

    @Test fun d1DecidesWhetherAOneWordPlaceIsAPerson() = kotlinx.coroutines.runBlocking {
        val d1 = FakeD1()
        val ents = listOf(LfmExtraction.Entity("priya", "LOCATION", emptyList()), LfmExtraction.Entity("Kemp Town", "LOCATION", emptyList()),
            LfmExtraction.Entity("Leeds", "LOCATION", emptyList()), LfmExtraction.Entity("Sam", "PERSON", emptyList()))
        val out = LfmExtraction.retype(ents, "drinks with priya after work, then Leeds", d1)
        assertEquals(listOf("PERSON", "LOCATION", "LOCATION", "PERSON"), out.map { it.type })
        assertEquals(2, d1.asked.size)   // "priya" and "Leeds"; not "Kemp Town" (two words) or Sam (already a person)
    }
}
