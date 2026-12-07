package app.nodel.core.ai

import app.nodel.agent.RouteDecision
import app.nodel.memory.MemExtraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The grammars and prompt text Nodel's answer classes give the phone's model (Qwen) and the cloud model. */
class SchemaTest {
    @Test fun aOneOfGuideBecomesAClosedChoiceInTheGrammar() {
        val g = Schema.grammar(RouteDecision.serializer().descriptor)
        listOf("device", "memory", "health", "save", "general").forEach { assertTrue(it, "\\\"$it\\\"" in g) }
        assertTrue(g.startsWith("root ::= "))
    }

    @Test fun extractionEntityTypesAreClosedAndRelationTypesAreFree() {
        val g = Schema.grammar(MemExtraction.serializer().descriptor)
        // "One of: PERSON, ORGANIZATION, …" is a closed choice; "One of the allowed relation types" stays free text.
        listOf("PERSON", "ORGANIZATION", "LOCATION", "EVENT", "OBJECT").forEach { assertTrue(it, "\\\"$it\\\"" in g) }
        assertTrue("\"\\\"relations\\\":\"" in g)
    }

    @Test fun theInstructionsListEveryFieldWithItsType() {
        val text = Schema.instructions(MemExtraction.serializer().descriptor)
        listOf("\"entities\" (list of objects)", "\"confidence\" (number)", "\"evidence\"").forEach { assertTrue(it, it in text) }
    }

    @Test fun aModelAnswerDecodesEvenWithTextAroundIt() {
        val out = "Here you go: {\"entities\":[{\"name\":\"Anna\",\"type\":\"PERSON\"},{\"name\":\"Hove\",\"type\":\"LOCATION\"}]} done"
        val entities = Schema.decode(MemExtraction.serializer(), out).entities
        assertEquals(listOf("Anna" to "PERSON", "Hove" to "LOCATION"), entities.map { it.name to it.type })
    }

    @Test fun aMealAnswerHoldsAtMostEightItems() {
        val g = Schema.grammar(app.nodel.health.FoodAnalysis.serializer().descriptor)
        assertTrue(g, g.contains("{0,7}"))
    }
}
