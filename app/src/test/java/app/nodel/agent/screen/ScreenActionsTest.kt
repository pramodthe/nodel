package app.nodel.agent.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenActionsTest {
    @Test fun aClickIsRead() {
        val a = ScreenActions.parse("Action: Tap the Tower kettle.\n<tool_call>\n{\"name\": \"mobile_use\", \"arguments\": {\"action\": \"click\", \"coordinate\": [500, 712]}}\n</tool_call>")!!
        assertEquals("click", a.kind)
        assertEquals(500, a.x); assertEquals(712, a.y)
        assertEquals("Tap the Tower kettle.", a.said)
    }

    @Test fun otherActionsAndSloppyAnswersAreRead() {
        assertEquals("Back", ScreenActions.parse("<tool_call>{\"name\":\"mobile_use\",\"arguments\":{\"action\":\"system_button\",\"button\":\"Back\"}}</tool_call>")!!.button)
        val t = ScreenActions.parse("Action: Type the search.\n<tool_call>{\"name\":\"mobile_use\",\"arguments\":{\"action\":\"type\",\"text\":\"kettle {cheap}\"}} trailing")!!
        assertEquals("kettle {cheap}", t.text)                   // no closing tag, braces inside the text, text after
        val s = ScreenActions.parse("<tool_call>{\"name\":\"mobile_use\",\"arguments\":{\"action\":\"swipe\",\"coordinate\":[500,800],\"coordinate2\":[500,200]}}</tool_call>")!!
        assertEquals(200, s.y2)
        assertEquals("success", ScreenActions.parse("<tool_call>{\"name\":\"mobile_use\",\"arguments\":{\"action\":\"terminate\",\"status\":\"success\"}}</tool_call>")!!.status)
        assertNull(ScreenActions.parse("I think you should tap the kettle."))
        assertNull(ScreenActions.parse("<tool_call>{\"name\":\"mobile_use\",\"arguments\":{}}</tool_call>"))
    }

    @Test fun theGridBecomesScreenPixels() {
        val a = ScreenActions.onScreen(ScreenAction("click", 500, 1000), 1264, 2780)
        assertEquals(631, a.x); assertEquals(2779, a.y)
        assertEquals(0, ScreenActions.onScreen(ScreenAction("click", -20, 0), 1264, 2780).x)
    }

    @Test fun buyingSendingAndGrantingAreNeverPressed() {
        for (s in listOf("Buy Now", "Place your order", "Proceed to checkout", "Send", "Delete", "Allow", "Sign in", "Pay £34.99", "Call"))
            assertTrue(s, ScreenActions.forbidden(s))
        for (s in listOf("Add to Basket", "Search", "Tower Glass Electric Kettle", "Back", "Alarms"))
            assertFalse(s, ScreenActions.forbidden(s))
    }
}
