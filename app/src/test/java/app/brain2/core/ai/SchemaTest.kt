package app.brain2.core.ai

import app.brain2.agent.RouteDecision
import app.brain2.memory.MemExtraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The grammars and prompt text Brain2's answer classes give the phone's model (Qwen) and the cloud model. */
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
        val g = Schema.grammar(app.brain2.health.FoodAnalysis.serializer().descriptor)
        assertTrue(g, g.contains("{0,7}"))
    }
}
