package app.nodel.agent

import app.nodel.core.data.ActionItem
import app.nodel.core.data.DocRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Questions about what's coming up, answered from Nodel's to-dos and documents. */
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

    @Test fun aToDoQuestionSaysTheToDosFirstOrThatThereAreNone() {
        val now = LocalDateTime.of(2026, 11, 30, 8, 0)
        val docs = listOf(DocRow(9, "document", "", "2026-11-18", null, "medical", "Clinic letter", "2026-11-18", null, null,
            "2026-12-04T09:15", "Blood test"))
        val none = Agenda.items(emptyList(), docs, now)
        assertEquals("You have no open to-dos.\nComing up in your documents:\n• Fri 4 Dec, 9:15am · Blood test", Agenda.answer(none, now, todosFirst = true))
        val todos = listOf(ActionItem(1, "Call Mum", "2026-12-01T18:00", status = "open", createdAt = 0), ActionItem(2, "Buy a card", null, status = "open", createdAt = 0))
        assertEquals("Your to-dos:\n• Tomorrow, 6pm · Call Mum\n• Buy a card\nAlso coming up in your documents:\n• Fri 4 Dec, 9:15am · Blood test",
            Agenda.answer(Agenda.items(todos, docs, now), now, todosFirst = true))
        assertEquals("You have no open to-dos.", Agenda.answer(emptyList(), now, todosFirst = true))
        listOf("What's on my to-do list?", "Show my reminders", "any to-dos today").forEach { assertTrue(it, Agenda.asksTodos(it)) }
        listOf("What's coming up?", "When is my next appointment?", "What are my plans and reminders this week?").forEach { assertEquals(it, false, Agenda.asksTodos(it)) }
    }

    @Test fun anAgendaQuestionCanNameWhoItIsAbout() {
        assertEquals(listOf("okafor"), Agenda.namedIn("When is my next appointment with Dr. Okafor and what do I want to ask?"))
        assertEquals(listOf("priya"), Agenda.namedIn("When am I seeing Priya?"))
        assertEquals(emptyList<String>(), Agenda.namedIn("What's coming up this week?"))
        assertEquals(emptyList<String>(), Agenda.namedIn("When is my next dentist appointment?"))
    }
}
