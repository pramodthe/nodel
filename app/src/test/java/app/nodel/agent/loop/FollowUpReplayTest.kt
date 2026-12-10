package app.nodel.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Follow-up questions in the check-in loop: 30 days of Maya from 15 November 2026, hour by hour with a fake clock,
 * through the rules the loop runs. Every 3 hours a check-in decides again ([FollowUpRules], on what she had written by
 * then, so "Finally finished The Overstory" on 19 November closes that promise), sets follow-ups ([LoopRules]), and the
 * outbox posts what [Pacing] allows. She answers an hour after each notification, as scripted below; two appointments
 * compete for the day's budget.
 *
 * Checks: never in quiet hours or over the budget; a question always on its own; asked first no earlier than its day,
 * at most twice, the second only 3 days or more after "Not yet"; never after "Done", "Drop it" or a note that showed it
 * done; never more than 21 days after its day.
 */
class FollowUpReplayTest {
    private val start = LocalDateTime.of(2026, 11, 15, 9, 0)
    private fun ms(t: LocalDateTime) = t.toInstant(ZoneOffset.UTC).toEpochMilli()

    private val appointments = listOf(
        LoopRules.Appointment(1, "Clinic", LocalDateTime.of(2026, 11, 26, 14, 40), "medical"),
        LoopRules.Appointment(2, "Blood test", LocalDateTime.of(2026, 12, 4, 9, 15), "medical"),
    )

    // Her answers, by question; a question not listed is answered Done. A swipe is IGNORED; null means "not yet".
    private val script = mapOf(
        "Did you visit Mum?" to listOf(Loop.NOT_YET, Loop.DROPPED),
        "Did you tell the surgery, the bank and Harbour Mutual?" to listOf(Loop.NOT_YET, Loop.KEPT),
        "Did you get the invitations done?" to listOf(Loop.IGNORED),
    )

    private data class State(var asks: Int = 0, var answer: String? = null, var answeredAt: LocalDateTime? = null,
                             val askedAt: MutableList<LocalDateTime> = mutableListOf())

    @Test fun thirtyDaysOfMayasPromises() {
        val items = FollowUpFixture.items()
        val said = FollowUpFixture.said()
        val state = mutableMapOf<String, State>()
        val askOn = mutableMapOf<String, LocalDate>()
        val questions = mutableMapOf<String, String>()
        val keptByNote = mutableMapOf<String, LocalDateTime>()
        val timers = mutableMapOf<String, LocalDateTime>()
        val outbox = mutableListOf<OutboxMessage>()
        val posted = mutableListOf<Pair<LocalDateTime, List<OutboxMessage>>>()
        val toAnswer = mutableListOf<Pair<LocalDateTime, List<OutboxMessage>>>()
        var budget = Budget.State()
        var nextId = 1L
        var t = start
        while (t.isBefore(start.plusDays(30))) {
            // She answers an hour after each notification.
            toAnswer.filter { !it.first.isAfter(t) }.forEach { pair ->
                toAnswer.remove(pair)
                val m = pair.second.first()
                val key = LoopRules.outcomeKey(m.key)
                val answer = if (key == null) Loop.ACTED else {
                    val s = state.getValue(key)
                    val a = script[m.title]?.getOrNull(s.asks - 1) ?: Loop.KEPT
                    if (a in Loop.ANSWERS) { s.answer = a; s.answeredAt = t }
                    a
                }
                budget = Budget.after(budget, if (answer in Loop.ANSWERS) Loop.ACTED else answer)
            }
            if (t.hour % 3 == 0) {
                // The check-in: decide on what she had written by now, keep the questions and the notes' "done".
                val decided = FollowUpRules.decide(items, said.filter { !it.date.isAfter(t.toLocalDate()) })
                for ((key, d) in decided) when (d) {
                    is FollowUpRules.Decision.Ask -> { askOn[key] = d.on; questions[key] = d.question; state.getOrPut(key) { State() } }
                    is FollowUpRules.Decision.Kept -> if (key in state && state.getValue(key).answer != Loop.KEPT) {
                        state.getValue(key).answer = Loop.KEPT; keptByNote[key] = t
                    }
                    else -> Unit
                }
                val asks = state.filterKeys { it in askOn }.map { (key, s) ->
                    LoopRules.Ask(key, questions.getValue(key), "", start.toLocalDate(), askOn.getValue(key), s.asks, s.answer, s.answeredAt)
                }
                val wanted = LoopRules.followUps(LoopRules.Items(appointments, emptyList(), asks), t)
                wanted.forEach { f -> timers.putIfAbsent(f.key, f.at) }
                timers.keys.retainAll(wanted.map { it.key }.toSet() + timers.filterValues { !it.isAfter(t) }.keys)
            }
            val now = LoopRules.Items(appointments, emptyList(), state.filterKeys { it in askOn }.map { (key, s) ->
                LoopRules.Ask(key, questions.getValue(key), "", start.toLocalDate(), askOn.getValue(key), s.asks, s.answer, s.answeredAt)
            })
            timers.filterValues { !it.isAfter(t) }.keys.toList().forEach { key ->
                timers.remove(key)
                LoopRules.message(key, now, t)?.takeIf { m -> outbox.none { it.key == m.key } }?.let { m ->
                    outbox += OutboxMessage(id = nextId++, key = m.key, job = m.job, title = m.title, text = m.text, why = m.why, createdAt = ms(t))
                }
            }
            val r = LoopRules.refresh(outbox.filter { it.state == "queued" }, now, t)
            outbox.removeAll { q -> r.stale.any { it.id == q.id } }
            val sentToday = posted.count { it.first.toLocalDate() == t.toLocalDate() }
            val d = Pacing.decide(r.current, t, ms(t), sentToday, budget.budget)
            if (d.post.isNotEmpty()) {
                assertFalse("posted in quiet hours at $t", Pacing.quiet(t))
                assertTrue("over the budget at $t", sentToday < budget.budget)
                if (d.post.any { it.job == Loop.OUTCOME }) assertEquals("a question goes on its own, at $t", 1, d.post.size)
                d.post.mapNotNull { LoopRules.outcomeKey(it.key) }.forEach { key ->
                    val s = state.getValue(key)
                    assertTrue("asked about $key after it was settled, at $t", s.answer != Loop.KEPT && s.answer != Loop.DROPPED)
                    assertFalse("asked about $key before its day, at $t", t.toLocalDate().isBefore(askOn.getValue(key)))
                    assertFalse("asked about $key more than 21 days late, at $t", t.toLocalDate().isAfter(askOn.getValue(key).plusDays(LoopRules.STALE_DAYS)))
                    if (s.asks == 1) {
                        assertEquals("asked again only after Not yet", Loop.NOT_YET, s.answer)
                        assertFalse("asked again too soon", t.isBefore(s.answeredAt!!.toLocalDate().plusDays(LoopRules.AGAIN_DAYS).atStartOfDay()))
                    }
                    s.asks++; s.askedAt += t
                    assertTrue("asked about $key more than twice", s.asks <= LoopRules.MAX_ASKS)
                }
                posted += t to d.post
                d.post.forEach { m -> outbox[outbox.indexOfFirst { it.id == m.id }] = m.copy(state = "sent") }
                toAnswer += t.plusHours(1) to d.post
            }
            t = t.plusHours(1)
        }
        val asked = state.filterValues { it.asks > 0 }.mapValues { it.value.askedAt }
        val byQuestion = asked.mapKeys { questions.getValue(it.key) }
        println("Follow-ups: ${posted.size} notifications in 30 days, budget ended at ${budget.budget}\n" +
            posted.joinToString("\n") { "  ${it.first} " + it.second.joinToString(" + ") { m -> m.title } } +
            "\n  closed by a note: ${keptByNote.keys}")
        assertEquals("Mum: asked, Not yet, asked again, dropped", 2, byQuestion["Did you visit Mum?"]?.size)
        assertEquals("the address: asked, Not yet, asked again, done", 2, byQuestion["Did you tell the surgery, the bank and Harbour Mutual?"]?.size)
        assertEquals("a swiped question isn't asked again", 1, byQuestion["Did you get the invitations done?"]?.size)
        assertTrue("the Leeds deck is asked on its day or the next free one",
            byQuestion["Did you send the Leeds deck to Tom?"]?.single()?.let { !it.toLocalDate().isBefore(LocalDate.of(2026, 11, 23)) } == true)
        assertTrue("the clinic's reminder still goes", posted.any { p -> p.second.any { it.title.startsWith("Clinic") } })
    }
}
