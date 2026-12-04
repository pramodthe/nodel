package app.brain2.agent.loop

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Think ahead's plain parts: which items it looks at, the instruction, and reading the model's answer. */
class ThinkAheadTest {
    private val now = LocalDateTime.of(2026, 11, 30, 14, 0)
    private val blood = ThinkAhead.Todo(31, "Blood test", LocalDateTime.of(2026, 12, 4, 9, 15))
    private val letter = ThinkAhead.DocAppointment(202, "Blood test", LocalDateTime.of(2026, 12, 4, 9, 15), "medical",
        "Fernhill Neurology Clinic letter", "Please attend: Blood test: Friday 4 December 2026 at 9:15")
    private val trip = ThinkAhead.Note(7, "Booked flights to Lisbon for the 12th!", now.minusHours(2), LocalDateTime.of(2026, 12, 12, 9, 0))

    @Test fun newThingsAheadAreThoughtAboutOnce() {
        val items = ThinkAhead.items(listOf(blood), listOf(letter), listOf(trip), now, emptySet(), emptySet())
        assertEquals(listOf("todo:31:2026-12-04T09:15", "appt:202:2026-12-04T09:15", "note:7:${trip.text.hashCode()}"), items.map { it.key })
        val again = ThinkAhead.items(listOf(blood), listOf(letter), listOf(trip), now, items.map { it.key }.toSet(), emptySet())
        assertTrue("each item once", again.isEmpty())
    }

    @Test fun pastFarOldOrOwnItemsAreLeftOut() {
        val past = blood.copy(id = 1, dueAt = now.minusDays(1))
        val far = blood.copy(id = 2, dueAt = now.plusDays(60))
        val undated = blood.copy(id = 3, dueAt = null)
        val oldNote = trip.copy(id = 8, written = now.minusDays(5))
        val own = ThinkAhead.Todo(4, "Stop eating at 21:15", LocalDateTime.of(2026, 12, 3, 21, 15))
        val items = ThinkAhead.items(listOf(past, far, undated, own), emptyList(), listOf(oldNote), now, emptySet(), setOf("stop eating at 21:15"))
        assertTrue(items.isEmpty())
    }

    @Test fun atMostAFewPerPlanSoonestFirst() {
        val many = (1..9L).map { ThinkAhead.Todo(it, "Thing $it", now.plusDays(10 - it)) }
        val items = ThinkAhead.items(many, emptyList(), emptyList(), now, emptySet(), emptySet())
        assertEquals(ThinkAhead.MAX_PER_PLAN, items.size)
        assertEquals("Thing 9", items.first().what)
    }

    @Test fun theInstructionAsksForOneQuestionAboutTheItem() {
        val p = ThinkAhead.prompt(ThinkAhead.items(listOf(blood), emptyList(), emptyList(), now, emptySet(), emptySet()).single(), now)
        assertTrue(p.contains("A reminder they set: \"Blood test\", on Friday 4 December 2026 at 09:15."))
        assertTrue(p.contains("Ask, don't tell"))
        assertTrue(p.contains("Now: Monday 30 November 2026 at 14:00."))
    }

    private val item = ThinkAhead.Item("todo:31", "Blood test", LocalDateTime.of(2026, 12, 4, 9, 15), "")

    @Test fun theAnswerIsReadSafely() {
        val t = ThinkAhead.parse("""Here: {"say": true, "question": "Did the clinic say to fast before it?", "why": "Blood tests often need 8–12 hours without food.",
            "remind_title": "Stop eating", "remind_at": "2026-12-03T21:15"}""", item, now)
        assertTrue(t.say); assertEquals("Did the clinic say to fast before it?", t.question)
        assertEquals(LocalDateTime.of(2026, 12, 3, 21, 15), t.remindAt); assertEquals("Stop eating", t.remindTitle)
        assertFalse(ThinkAhead.parse("""{"say": false}""", item, now).say)
        assertFalse(ThinkAhead.parse("""{"say": true, "question": ""}""", item, now).say)
        assertFalse(ThinkAhead.parse("I can't help with that.", item, now).say)
    }

    @Test fun aReminderAfterTheItemOrInThePastIsDropped() {
        val late = ThinkAhead.parse("""{"say": true, "question": "Fast?", "remind_title": "Stop eating", "remind_at": "2026-12-05T08:00"}""", item, now)
        assertTrue(late.say); assertNull(late.remindAt); assertNull(late.remindTitle)
        val past = ThinkAhead.parse("""{"say": true, "question": "Fast?", "remind_title": "Stop eating", "remind_at": "2026-11-29T08:00"}""", item, now)
        assertNull(past.remindAt)
    }

    @Test fun aQuestionWaitsUntilItsItemHasPassed() {
        val at = item.at!!.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val q = OutboxMessage(id = 3, key = "think:todo:31", job = Loop.THINK, title = "Did the clinic say to fast?", text = "", why = "",
            createdAt = 0, itemAt = at)
        assertEquals(listOf(3L), LoopRules.refresh(listOf(q), LoopRules.Items(), now).current.map { it.id })
        assertEquals("kept word for word", "Did the clinic say to fast?", LoopRules.refresh(listOf(q), LoopRules.Items(), now).current.single().title)
        assertEquals(listOf(3L), LoopRules.refresh(listOf(q), LoopRules.Items(), item.at.plusHours(1)).stale.map { it.id })
        assertEquals("a question about a reminder that is done is dropped", listOf(3L),
            LoopRules.refresh(listOf(q), LoopRules.Items(), now, ahead = emptySet()).stale.map { it.id })
        assertEquals(listOf(3L), LoopRules.refresh(listOf(q), LoopRules.Items(), now, ahead = setOf("think:todo:31")).current.map { it.id })
    }

    @Test fun aTokenThatWasntSentIsCaught() {
        val sent = "An appointment at [ORG_3]: \"[PERSON_4]'s blood test\""
        assertTrue(ThinkAhead.unknownTokens("Did [ORG_3] say to fast?", sent).isEmpty())
        assertEquals(setOf("[ORG_9]"), ThinkAhead.unknownTokens("Did [ORG_9] say to fast?", sent))
    }

    @Test fun aLongQuestionIsCutAtAWordNeverMidWord() {
        val long = "Your passport expires on 20 January 2027, which is less than six weeks after your flight. ".repeat(5).trim()
        val t = ThinkAhead.parse("""{"say": true, "question": "$long"}""", item, now)
        assertTrue(t.question.length <= 301); assertTrue(t.question.endsWith("…")); assertFalse(t.question.dropLast(1).endsWith(" "))
    }

    @Test fun theLookAheadNamesTomorrowsPlansAndWhereTheyLive() {
        val walk = ThinkAhead.Item("todo:9", "Walk on the Downs", LocalDateTime.of(2026, 12, 1, 10, 0), "")
        val p = ThinkAhead.lookPrompt(listOf(walk), "Brighton", now)
        assertTrue(p.contains("- Walk on the Downs at 10:00")); assertTrue(p.contains("They live in Brighton."))
        assertTrue(p.contains("Otherwise answer exactly: NOTHING"))
        assertFalse(ThinkAhead.lookPrompt(listOf(walk), null, now).contains("They live in"))
    }

    @Test fun theLookAheadsAnswerIsReadSafely() {
        val f = ThinkAhead.parseLook("SAY: Heavy rain is forecast in Brighton from 9am tomorrow.\nWHY: Met Office forecast.")!!
        assertEquals("Heavy rain is forecast in Brighton from 9am tomorrow.", f.say); assertEquals("Met Office forecast.", f.why)
        assertNull(ThinkAhead.parseLook("NOTHING"))
        assertNull(ThinkAhead.parseLook("Nothing notable tomorrow."))
        assertNull(ThinkAhead.parseLook("The weather looks fine."))
        assertNull(ThinkAhead.parseLook("SAY:   \nWHY: none"))
    }

    @Test fun thinkAheadsAgentKeepsHealthLinesOnlyBecauseTheUserTurnedItOn() {
        val letter = "Please attend:\nBlood test: Friday 4 December 2026 at 9:15\nPlease continue levetiracetam 500 mg twice daily."
        assertEquals(letter, app.brain2.memory.HealthGuard.NONE.strip(letter))
        assertFalse("every other feature still strips them", app.brain2.memory.HealthGuard(emptyList(), emptyList()).strip(letter).contains("levetiracetam"))
    }

    @Test fun aLookAheadsFindingIsBrain2UntilItsPlanHasPassed() {
        val at = LocalDateTime.of(2026, 12, 1, 10, 0)
        val look = OutboxMessage(id = 8, key = "look:2026-12-01:42", job = Loop.LOOK, title = "Worth a look before tomorrow: Walk on the Downs",
            text = "", why = "", createdAt = 0, itemAt = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        assertEquals(listOf(8L), LoopRules.refresh(listOf(look), LoopRules.Items(), now, ahead = emptySet()).current.map { it.id })
        assertEquals(listOf(8L), LoopRules.refresh(listOf(look), LoopRules.Items(), at.plusHours(1)).stale.map { it.id })
    }

    @Test fun theFindingNamesThePlanItIsAbout() {
        val items = listOf(ThinkAhead.Item("todo:1", "Alarm", LocalDateTime.of(2026, 12, 1, 6, 40), ""),
            ThinkAhead.Item("todo:2", "Walk on the Downs", LocalDateTime.of(2026, 12, 1, 10, 0), ""))
        assertEquals("Walk on the Downs", ThinkAhead.aboutWhich(items, "Bus drivers strike tomorrow, so plan another way to your walk on the Downs."))
        assertNull(ThinkAhead.aboutWhich(items, "A storm warning covers the whole region."))
    }

    @Test fun aHealthAppointmentIsSentOnlyAsAnAppointment() {
        assertTrue(ThinkAhead.isHealth(ThinkAhead.Item("todo:1", "Blood test", null, "")))
        val letter = ThinkAhead.items(emptyList(), listOf(ThinkAhead.DocAppointment(5, "Review", LocalDateTime.of(2026, 12, 3, 9, 0), "medical",
            "Clinic letter", "Please continue levetiracetam twice daily.")), emptyList(), now, emptySet(), emptySet()).single()
        assertTrue("a medical document counts, even with no health word", ThinkAhead.isHealth(letter))
        assertFalse(ThinkAhead.isHealth(ThinkAhead.Item("todo:3", "Walk on the Downs", null, "")))
    }

    @Test fun aFindingsTitleNamesItsDateNotTomorrow() {
        assertEquals("Tue 1 Dec, 10:00 am", ThinkAhead.whenLabel(LocalDateTime.of(2026, 12, 1, 10, 0)))
    }

    @Test fun aFindingAboutAReminderThatIsDoneIsDropped() {
        val look = OutboxMessage(id = 9, key = "look:todo:12:2026-12-01T10:00|77", job = Loop.LOOK, title = "Worth a look", text = "", why = "",
            createdAt = 0, itemAt = LocalDateTime.of(2026, 12, 1, 10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        assertEquals(listOf(9L), LoopRules.refresh(listOf(look), LoopRules.Items(), now, ahead = setOf("think:todo:12:2026-12-01T10:00")).current.map { it.id })
        assertEquals(listOf(9L), LoopRules.refresh(listOf(look), LoopRules.Items(), now, ahead = emptySet()).stale.map { it.id })
    }

    @Test fun theEveningLookStaysAtSixOnThePhonesClock() {
        assertEquals(LocalDateTime.of(2026, 11, 30, 18, 0), Loop.nextLookAt(LocalDateTime.of(2026, 11, 30, 14, 0)))
        assertEquals(LocalDateTime.of(2027, 3, 29, 18, 0), Loop.nextLookAt(LocalDateTime.of(2027, 3, 28, 18, 1)))
    }

    @Test fun aQuestionInAskFindsThePlanItIsAbout() {
        assertEquals("flight to Lisbon", ThinkAhead.asksBefore("Is there anything I should sort out before my flight to Lisbon?"))
        assertEquals("dentist", ThinkAhead.asksBefore("Prepare me for the dentist"))
        assertNull(ThinkAhead.asksBefore("When is my flight to Lisbon?"))
        assertNull("tomorrow as a whole is the look-ahead's", ThinkAhead.asksBefore("Anything I should know before tomorrow?"))
        assertTrue(ThinkAhead.asksTomorrow("Anything I should know before tomorrow?"))
        assertTrue(ThinkAhead.asksTomorrow("What should I watch out for tomorrow?"))
        assertFalse(ThinkAhead.asksTomorrow("What's on tomorrow?"))
        val items = listOf(ThinkAhead.Item("todo:1", "Blood test", LocalDateTime.of(2026, 12, 4, 9, 15), ""),
            ThinkAhead.Item("todo:2", "Flight to Lisbon", LocalDateTime.of(2026, 12, 12, 7, 0), ""))
        assertEquals("Flight to Lisbon", ThinkAhead.match("flight to Lisbon", items)?.what)
        assertEquals("Flight to Lisbon", ThinkAhead.match("Lisbon trip", items)?.what)
        assertNull(ThinkAhead.match("dentist", items))
    }

    @Test fun connectingNeedsPiecesFromDifferentDays() {
        val good = ThinkAhead.parseConnect("""{"say": true, "question": "Are you considering starting your own AI company?",
            "pieces": [{"when": "Monday 23 November", "what": "you said you want to start a business"},
                       {"when": "Wednesday 25 November", "what": "you saved an article about AI startups"},
                       {"when": "Friday 27 November", "what": "you said you're unhappy in your job"}], "why": "Three things point the same way."}""")
        assertTrue(good.say); assertEquals(3, good.pieces.size); assertEquals("Are you considering starting your own AI company?", good.question)
        val one = ThinkAhead.parseConnect("""{"say": true, "question": "Starting something?", "pieces": [{"when": "Monday", "what": "a business"}]}""")
        assertFalse("one piece connects nothing", one.say)
        val sameDay = ThinkAhead.parseConnect("""{"say": true, "question": "?", "pieces": [{"when": "Monday", "what": "a"}, {"when": "monday", "what": "b"}]}""")
        assertFalse("pieces from one day aren't a pattern", sameDay.say)
        assertFalse(ThinkAhead.parseConnect("""{"say": false}""").say)
        assertFalse(ThinkAhead.parseConnect("Nothing connects.").say)
    }

    @Test fun theAnswerIsBrain2AsANoteMemoryCanLearn() {
        assertEquals("Brain2 asked me on 30 November 2026: “Are you considering starting your own AI company?” I said yes.",
            ThinkAhead.answerNote("Are you considering starting your own AI company?", true, java.time.LocalDate.of(2026, 11, 30)))
        assertTrue(ThinkAhead.connectQuestion("Unhappy at work again.", LocalDateTime.of(2026, 11, 27, 18, 0), now)
            .contains("The new thing, from Friday 27 November 2026"))
    }
}
