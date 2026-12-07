package app.nodel.agent.device

import app.nodel.core.ai.Schema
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

    @Test fun aRecipientTheModelLeftOutIsTakenFromTheRequest() {
        assertEquals("Dr Okafor", DeviceAgent.recipient("Write an email to Dr Okafor asking to move my appointment"))
        assertEquals("Mum", DeviceAgent.recipient("Text Mum I'm running late"))
        assertEquals("Priya Shah", DeviceAgent.recipient("call Priya Shah"))
        assertEquals(null, DeviceAgent.recipient("Write an email asking to move my appointment"))
        val call = DeviceAgent.toCall(DeviceIntent(tool = "send_email", title = "Move appointment"), "Write an email to Dr Okafor asking to move my appointment")
        assertEquals("Dr Okafor", call?.args?.get("to"))
        // The model's own name wins.
        assertEquals("Dr A Okafor", DeviceAgent.toCall(DeviceIntent(tool = "send_email", person = "Dr A Okafor"), "email to Dr Okafor")?.args?.get("to"))
    }
}
