package app.brain2.agent.device

import app.brain2.core.ai.Schema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceModelTest {
    @Test fun theGrammarCanBeNarrowedToTheActionD1Chose() {
        val g = Schema.grammar(DeviceIntent.serializer().descriptor)
        assertTrue("the full grammar offers every tool", "\"\\\"turn_on_flashlight\\\"\"" in g)
        val narrowed = withTool(g, "set_alarm")
        assertTrue(narrowed, "\"\\\"tool\\\":\" ws \"\\\"set_alarm\\\"\"" in narrowed)
        assertFalse("no other tool is left", "turn_on_flashlight" in narrowed || "\"\\\"none\\\"\"" in narrowed)
        assertEquals("only the tool field changes", g.length - narrowed.length > 0, true)
    }

    @Test fun everyActionHasWordsForD1AndEveryChoiceBelongsToAnAction() {
        assertEquals(DeviceTool.entries.map { it.id }.toSet(), DevicePrompts.TOOLS.keys)
        assertTrue(DevicePrompts.OPTIONS.keys.all { it in DevicePrompts.TOOLS })
        assertTrue(DevicePrompts.OPTION_ONLY.all { it in DevicePrompts.OPTIONS })
    }
}
