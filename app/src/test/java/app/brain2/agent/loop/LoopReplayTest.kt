package app.brain2.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * B15.7: 30 days of Maya replayed hour by hour with a fake clock and scripted answers, through the same rules the
 * loop runs (check-in every 3 hours → follow-ups → messages → pacing → budget).
 *
 * Checks that the loop never goes over the budget, never posts in quiet hours, never says the same thing twice, and
 * never posts about an item that is done or gone.
 */
class LoopReplayTest {
    private val start = LocalDateTime.of(2026, 11, 30, 9, 0)
    private fun ms(t: LocalDateTime) = t.toInstant(ZoneOffset.UTC).toEpochMilli()

    private val appointments = listOf(
        LoopRules.Appointment(1, "Blood test", LocalDateTime.of(2026, 12, 4, 9, 15), "medical"),
        LoopRules.Appointment(2, "Dentist", LocalDateTime.of(2026, 12, 10, 8, 30), "letter"),
        LoopRules.Appointment(3, "Physio", LocalDateTime.of(2026, 12, 10, 17, 0), "medical"),
        LoopRules.Appointment(4, "Eye test", LocalDateTime.of(2026, 12, 12, 10, 0), "letter"),
        LoopRules.Appointment(5, "Cancelled clinic", LocalDateTime.of(2026, 12, 16, 10, 0), "medical"),
    )
    private val repeats = listOf(
        LoopRules.Repeat("colecalciferol", "Colecalciferol", LocalDate.of(2026, 12, 13), ordered = true),
        LoopRules.Repeat("levetiracetam", "Levetiracetam", LocalDate.of(2026, 12, 18), ordered = false),
        LoopRules.Repeat("ferrous", "Ferrous fumarate", LocalDate.of(2026, 12, 20), ordered = false),
    )

    /** The records at [t]: the clinic is cancelled on 14 Dec; Ferrous fumarate is ordered on 13 Dec, before its nudge. */
    private fun items(t: LocalDateTime) = LoopRules.Items(
        appointments.filterNot { it.noteId == 5L && !t.isBefore(LocalDateTime.of(2026, 12, 14, 0, 0)) },
        repeats.map { if (it.key == "ferrous" && !t.isBefore(LocalDateTime.of(2026, 12, 13, 8, 0))) it.copy(ordered = true) else it },
    )

    @Test fun thirtyDaysOfMaya() {
        val timers = mutableMapOf<String, LocalDateTime>()
        val outbox = mutableListOf<OutboxMessage>()
        val posted = mutableListOf<Pair<LocalDateTime, List<OutboxMessage>>>()
        val answers = ArrayDeque(listOf(Loop.ACTED, Loop.ACTED, Loop.ACTED, Loop.LATER, Loop.IGNORED, Loop.ACTED, Loop.ACTED))
        val toAnswer = mutableListOf<LocalDateTime>()
        var budget = Budget.State()
        var nextId = 1L
        var t = start
        while (t.isBefore(start.plusDays(30))) {
            val now = items(t)
            // The user answers an hour after each notification.
            toAnswer.filter { !it.isAfter(t) }.forEach { toAnswer.remove(it); budget = Budget.after(budget, answers.removeFirstOrNull() ?: Loop.ACTED) }
            // The check-in, every 3 hours: set follow-ups, stop those whose item is gone.
            if (t.hour % 3 == 0) {
                val wanted = LoopRules.followUps(now, t)
                wanted.forEach { f -> timers.putIfAbsent(f.key, f.at) }
                timers.keys.retainAll(wanted.map { it.key }.toSet() + timers.filterValues { !it.isAfter(t) }.keys)
            }
            // Due follow-ups fire once.
            timers.filterValues { !it.isAfter(t) }.keys.toList().forEach { key ->
                timers.remove(key)
                LoopRules.message(key, now, t)?.takeIf { m -> outbox.none { it.key == m.key } }?.let { m ->
                    outbox += OutboxMessage(id = nextId++, key = m.key, job = m.job, title = m.title, text = m.text, why = m.why, createdAt = ms(t))
                }
            }
            // The outbox, as the runner does it: word every queued message again for now, drop the stale, then post
            // what pacing allows.
            val r = LoopRules.refresh(outbox.filter { it.state == "queued" }, now, t)
            outbox.removeAll { q -> r.stale.any { it.id == q.id } }
            val sentToday = posted.count { it.first.toLocalDate() == t.toLocalDate() }
            val d = Pacing.decide(r.current, t, ms(t), sentToday, budget.budget)
            if (d.post.isNotEmpty()) {
                assertFalse("posted in quiet hours at $t", Pacing.quiet(t))
                assertTrue("over the budget at $t", sentToday < budget.budget)
                d.post.forEach { m -> assertEquals("worded for the moment it is posted, at $t", LoopRules.message(m.key, now, t)?.title, m.title) }
                posted += t to d.post
                d.post.forEach { m -> outbox[outbox.indexOfFirst { it.id == m.id }] = m.copy(state = "sent") }
                toAnswer += t.plusHours(1)
            }
            t = t.plusHours(1)
        }
        val said = posted.flatMap { p -> p.second.map { it.key } }
        assertEquals("nothing said twice", said.size, said.toSet().size)
        assertEquals(LocalDateTime.of(2026, 12, 3, 18, 0), posted.first { p -> p.second.any { it.title.startsWith("Blood test") } }.first)
        assertTrue("the dentist and physio, due together, share one notification",
            posted.any { p -> p.second.map { it.title.substringBefore(" ") }.containsAll(listOf("Dentist", "Physio")) })
        assertTrue("an ordered repeat is never nudged", said.none { it.contains("colecalciferol") || it.contains("ferrous") })
        assertTrue("a cancelled appointment is never nudged", said.none { it.startsWith("appointment:5:") })
        assertTrue("the Levetiracetam repeat is nudged", said.any { it.contains("levetiracetam") })
        println("B15.7: ${posted.size} notifications in 30 days, ${said.size} messages, budget ended at ${budget.budget}: " +
            posted.joinToString { "${it.first.toLocalDate()} ${it.first.toLocalTime()} " + it.second.joinToString("+") { m -> m.title } })
    }
}
