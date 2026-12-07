package app.brain2.agent

import app.brain2.core.data.ActionItem
import app.brain2.core.data.DocRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Questions about what's coming up, answered from Brain2's to-dos and documents. */
class AgendaTest {
    @Test fun askingToSeeRemindersIsAnAgendaQuestion() {
        listOf("upcoming medical reminder", "no, I meant see my reminder", "show my reminders", "what are my reminders?",
            "what's coming up?", "when to visit doctor nexr", "When is my next appointment?", "any to-dos today")
            .forEach { assertEquals(it, true, Agenda.asks(it)) }
    }

    @Test fun makingOrChangingOneIsNot() {
        listOf("remind me to call Mum at 6", "set a reminder for the dentist tomorrow at 9", "add a to-do: buy milk",
            "cancel my reminder", "Who is Priya?", "turn on the flashlight", "4 December", "ho")
            .forEach { assertEquals(it, false, Agenda.asks(it)) }
    }

    @Test fun theAnswerListsTimedThingsFirstThenUntimed() {
        val now = LocalDateTime.of(2026, 11, 30, 8, 0)
        val todos = listOf(ActionItem(1, "Call Mum", "2026-12-01T18:00", status = "open", createdAt = 0),
            ActionItem(2, "Buy a card", null, status = "open", createdAt = 0), ActionItem(3, "Done one", "2026-12-01T09:00", status = "done", createdAt = 0))
        val docs = listOf(DocRow(9, "document", "", "2026-11-18", null, "medical", "Clinic letter", "2026-11-18", null, null,
            "2026-12-04T09:15", "Blood test"))
        val text = Agenda.answer(Agenda.items(todos, docs, now), now)
        assertEquals("Coming up:\n• Tomorrow, 6pm · Call Mum\n• Fri 4 Dec, 9:15am · Blood test (from a document)\n• Buy a card", text)
        assertTrue(Agenda.answer(emptyList(), now).startsWith("Nothing coming up"))
    }

    @Test fun anAgendaQuestionCanNameWhoItIsAbout() {
        assertEquals(listOf("okafor"), Agenda.namedIn("When is my next appointment with Dr. Okafor and what do I want to ask?"))
        assertEquals(listOf("priya"), Agenda.namedIn("When am I seeing Priya?"))
        assertEquals(emptyList<String>(), Agenda.namedIn("What's coming up this week?"))
        assertEquals(emptyList<String>(), Agenda.namedIn("When is my next dentist appointment?"))
    }
}
