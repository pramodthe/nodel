package app.brain2.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SchemaTest {
    private val g = Schema.grammar(Extraction.serializer().descriptor)

    @Test fun grammarHasFixedKeysInOrder() {
        val root = g.lines().first { it.startsWith("o-extraction ::=") }
        val keys = listOf("entities", "facts", "relations").map { root.indexOf("\\\"$it\\\"") }
        assertTrue("all keys present: $root", keys.all { it >= 0 })
        assertEquals("keys in declared order", keys.sorted(), keys)
    }

    @Test fun oneOfGuidesBecomeEnums() {
        val fact = g.lines().first { it.startsWith("o-xfact ::=") }
        listOf("Event", "Decision", "Commitment", "Instruction", "Feeling", "Observation", "Purchase").forEach {
            assertTrue("fact type $it is an alternative", fact.contains("\"\\\"$it\\\"\""))
        }
        val device = Schema.grammar(DeviceIntent.serializer().descriptor)
        assertTrue(device.contains("\"\\\"turn_on_flashlight\\\"\"") && device.contains("\"\\\"none\\\"\""))
        // A guide that doesn't start with "One of:" stays a free string.
        assertFalse(device.contains("\"\\\"open_settings:"))
    }

    @Test fun nullableFieldsAdmitNull() {
        val entity = g.lines().first { it.startsWith("o-xentity ::=") }
        assertTrue(entity.contains("( str | \"null\" )"))
    }

    @Test fun decodeToleratesSurroundingText() {
        val e = Schema.decode(Extraction.serializer(),
            """noise {"entities":[{"name":"Sam","type":"Person","relationship":null}],"facts":[],"relations":[]} trailing""")
        assertEquals("Sam", e.entities.single().name)
    }

    @Test fun instructionsListEveryField() {
        val text = Schema.instructions(Extraction.serializer().descriptor)
        listOf("\"entities\"", "\"facts\"", "\"quote\"", "\"predicate\"").forEach { assertTrue("mentions $it", text.contains(it)) }
    }

    @Test fun minItemsMakesAListNonEmpty() {
        val root = g.lines().first { it.startsWith("o-extraction ::=") }
        val facts = root.substring(root.indexOf("\\\"facts\\\""))
        assertFalse("facts list has no optional group", facts.substringBefore("\\\"relations").contains("( o-xfact ( \",\" ws o-xfact )* )?"))
        assertTrue("entities may still be empty", root.contains("( o-xentity ( \",\" ws o-xentity )* )?"))
    }
}
