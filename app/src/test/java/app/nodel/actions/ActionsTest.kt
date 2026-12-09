package app.nodel.actions

import app.nodel.core.data.AuditLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class ActionsTest {
    private val at = LocalDateTime.of(2026, 10, 19, 18, 5).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test fun anActivityLogEntryIsAnAction() {
        val r = ActionsGraph.record(AuditLog(id = 7, at = at, planId = "p", tool = "device.send_message",
            argsJson = """{"person":"Daniel","message":"Thanks, but no to the Kemp Town flat"}""", preview = "Text message · Daniel",
            inferenceSource = "DEMO: Text Daniel thanks, but no", undoJson = "{}", state = "completed"), ZoneOffset.UTC)!!
        assertEquals("send_message", r.tool); assertEquals("Daniel", r.person); assertEquals("opened", r.state)
        assertEquals("Thanks, but no to the Kemp Town flat", r.content); assertEquals("Text Daniel thanks, but no", r.said)
        // A to-do or a reminder isn't a phone action.
        assertEquals(null, ActionsGraph.record(AuditLog(at = at, planId = "p", tool = "create_task", argsJson = "{}", preview = "", inferenceSource = "", undoJson = "{}", state = "done")))
    }

    @Test fun aTextSaysNodelOpenedItNeverThatItWasSent() {
        val r = ActionsGraph.Rec(1, "send_message", "Text message · Daniel", LocalDateTime.of(2026, 10, 19, 18, 5), "opened", "Daniel", "Thanks, but no", null, null)
        assertEquals("Text to Daniel: \"Thanks, but no\"; I opened Messages with it for you to send. You asked for it on Monday 19 October 2026 at 18:05.", ActionsAsk.fact(r))
        // The alarm's own time first, then when it was asked for: not "an alarm at 21:30".
        val alarm = ActionsGraph.Rec(3, "set_alarm", "Alarm · 6:30 tomorrow · Leeds train", LocalDateTime.of(2026, 11, 26, 21, 30), "done", null, "6:30 tomorrow", "Leeds train", null)
        assertEquals("Alarm to ring at 6:30 tomorrow, for: Leeds train: I set it. You asked for it on Thursday 26 November 2026 at 21:30.", ActionsAsk.fact(alarm))
        val undone = ActionsGraph.Rec(2, "delete_calendar_event", "Delete event · Dentist", LocalDateTime.of(2026, 12, 1, 19, 20), "undone", null, "Dentist", null, null)
        assertTrue("put back" in ActionsAsk.fact(undone))
    }

    @Test fun daysInTheQuestion() {
        val (onFour, words) = ActionsAsk.dates("what did i ask you to do on 4 december?")
        assertTrue(onFour(LocalDate.of(2026, 12, 4))); assertFalse(onFour(LocalDate.of(2026, 11, 4))); assertTrue("december" in words)
        assertTrue(ActionsAsk.dates("where did i ask for directions on the 27th?").first(LocalDate.of(2026, 11, 27)))
        assertFalse(ActionsAsk.dates("who did i phone in october?").first(LocalDate.of(2026, 11, 26)))
    }

    @Test fun onlyQuestionsAboutWhatTheUserAskedNodel() {
        assertTrue(ActionsAsk.ASKS_ME.containsMatchIn("when did i last ask you to call mum?"))
        assertTrue(ActionsAsk.ASKS_ME.containsMatchIn("what did i text daniel about the flat?"))
        assertTrue(ActionsAsk.ASKS_ME.containsMatchIn("whose number did i ask you to save?"))
        assertTrue(ActionsAsk.ASKS_ME.containsMatchIn("what time was my alarm for the leeds train?"))
        assertFalse(ActionsAsk.ASKS_ME.containsMatchIn("what is rosa's number?"))
        assertFalse(ActionsAsk.ASKS_ME.containsMatchIn("when is mum's 60th lunch?"))
        assertFalse(ActionsAsk.ASKS_ME.containsMatchIn("did i pay rosa?"))
        // Finance's (phone run, 9 December 2026): "set" isn't "settled", money isn't put on or in the calendar.
        assertFalse(ActionsAsk.ASKS_ME.containsMatchIn("have i settled up with priya for the tickets?"))
        assertFalse(ActionsAsk.ASKS_ME.containsMatchIn("when did i put money into savings?"))
        assertTrue(ActionsAsk.ASKS_ME.containsMatchIn("when did i put the leeds opening in my calendar?"))
        assertTrue(ActionsAsk.ASKS_ME.containsMatchIn("who did i phone in october?"))
        assertTrue(ActionsAsk.ASKS_ME.containsMatchIn("what did i set before walking to work?"))
        assertTrue(ActionsAsk.ASKS_ME.containsMatchIn("how long was the timer for the eggs?"))
        // Commands and questions about now are the device agent's.
        assertFalse(ActionsAsk.ASKS_ME.containsMatchIn("set my alarm for 7"))
        assertFalse(ActionsAsk.ASKS_ME.containsMatchIn("what alarms do i have tomorrow?"))
        assertFalse(ActionsAsk.ASKS_ME.containsMatchIn("how long is left on the timer?"))
        assertFalse(ActionsAsk.ASKS_ME.containsMatchIn("text daniel i'm running late"))
        assertFalse(ActionsAsk.ASKS_ME.containsMatchIn("call mum"))
    }
}
