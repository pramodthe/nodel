package app.brain2.genui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GateTest {
    private val d = Dataset(Json.parseToJsonElement("""
        {"person": {"kind": "person", "about": "Daniel", "name": "Daniel",
                    "relations": {"kind": "relations", "about": "Daniel", "items": [{"label": "Friend", "name": "Priya"}]},
                    "recent": {"kind": "facts", "about": "Daniel", "items": []}},
         "money": {"kind": "money", "about": "Last 90 days"},
         "draft": {"reminder": {"kind": "draft.reminder", "about": "a reminder", "text": "Call Daniel"}}}
    """).jsonObject())

    private fun kotlinx.serialization.json.JsonElement.jsonObject() = this as JsonObject

    @Test fun admitsDataReferences() {
        val r = Gate.check("who = PersonCard(d.person)\nplan = ReminderForm(d.draft.reminder)", d)
        assertEquals(listOf("PersonCard", "ReminderForm"), r.parts.map { it.component })
        assertTrue(r.errors.isEmpty())
    }

    @Test fun rejectsWrittenValuesUnknownComponentsAndWrongKinds() {
        val r = Gate.check("""
            x = PersonCard("Daniel is my friend")
            y = Chart(d.money)
            z = MoneySummary(d.person)
            w = FactList(d.nothing)
        """.trimIndent(), d)
        assertTrue(r.parts.isEmpty())
        assertEquals(4, r.errors.size)
    }

    @Test fun lenientLabelsAndShapeOnly() {
        val r = Gate.check("PersonHeader(d.person, \"Priya\")\nMoney = MoneySummary(d.money)", d)
        assertEquals(2, r.parts.size)
        assertFalse(d.shape().contains("Call Daniel"))   // the writer never sees values
        assertTrue(d.shape().contains("d.draft.reminder"))
    }

    @Test fun personCardSwallowsItsOwnSubParts() {
        val r = Gate.check("a = PersonCard(d.person)\nb = RelationChips(d.person.relations)\nc = FactList(d.person.recent)", d)
        assertEquals(listOf("PersonCard"), r.parts.map { it.component })
    }
}
