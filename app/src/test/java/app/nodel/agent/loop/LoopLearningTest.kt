package app.nodel.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * What check-ins learn from the answers ([LoopLearning]): the rules one at a time, then eight weeks of a user who swipes
 * away appointment reminders, taps repeat-prescription nudges and answers questions in the evening, replayed hour by
 * hour with a fake clock through the loop's rules ([LoopRules], [Pacing], [Budget]).
 */
class LoopLearningTest {
    private val t0 = LocalDateTime.of(2026, 11, 2, 9, 0)
    private fun sent(job: String, hours: Long, outcome: String?, after: Long = 1) =
        LoopLearning.Sent(job, t0.plusHours(hours), outcome, outcome?.let { t0.plusHours(hours + after) })

    @Test fun threeOfTheLastFourSwipedPauseThatKindForTwoWeeks() {
        val h = listOf(sent("appointment", 0, Loop.IGNORED), sent("appointment", 24, Loop.ACTED),
            sent("appointment", 48, Loop.IGNORED), sent("appointment", 72, Loop.IGNORED), sent("repeat", 80, Loop.IGNORED))
        val p = LoopLearning.pauses(h, t0.plusDays(4)).single()
        assertEquals("appointment", p.job)
        assertEquals(t0.plusHours(73), p.from)
        assertEquals(t0.plusHours(73).plusDays(14), p.until)
        assertTrue("over after 14 days", LoopLearning.pauses(h, t0.plusHours(73).plusDays(14)).isEmpty())
    }

    @Test fun twoOfFourOrNotNowDontPause() {
        val h = listOf(sent("appointment", 0, Loop.IGNORED), sent("appointment", 24, Loop.LATER),
            sent("appointment", 48, Loop.LATER), sent("appointment", 72, Loop.IGNORED))
        assertTrue(LoopLearning.pauses(h, t0.plusDays(4)).isEmpty())
        // An old swipe falls out of the last four.
        val old = listOf(sent("repeat", 0, Loop.IGNORED), sent("repeat", 24, Loop.IGNORED), sent("repeat", 48, Loop.ACTED),
            sent("repeat", 72, Loop.ACTED), sent("repeat", 96, Loop.IGNORED))
        assertTrue(LoopLearning.pauses(old, t0.plusDays(5)).isEmpty())
    }

    @Test fun twoDaysUnansweredCountsAsUnwanted() {
        val h = listOf(sent(Loop.OUTCOME, 0, Loop.IGNORED), sent(Loop.OUTCOME, 24, Loop.IGNORED), sent(Loop.OUTCOME, 48, null))
        assertTrue("not yet: under 2 days", LoopLearning.pauses(h, t0.plusHours(48 + 47)).isEmpty())
        assertEquals(t0.plusHours(48 + 48), LoopLearning.pauses(h, t0.plusHours(48 + 48)).single().from)
    }

    @Test fun afterAPauseItStartsAgainFromNothing() {
        val h = listOf(sent("appointment", 0, Loop.IGNORED), sent("appointment", 24, Loop.IGNORED), sent("appointment", 48, Loop.IGNORED),
            sent("appointment", 49 + 14 * 24, Loop.IGNORED))
        assertTrue("one swipe after the pause isn't three", LoopLearning.pauses(h, t0.plusDays(17)).isEmpty())
    }

    @Test fun questionsMoveToTheHourTheyAreAnswered() {
        fun answered(vararg hours: Int) = hours.mapIndexed { i, h ->
            LoopLearning.Sent(Loop.OUTCOME, t0.plusDays(i.toLong()), Loop.KEPT, t0.plusDays(i.toLong()).withHour(h).withMinute(10))
        }
        assertEquals("two answers aren't enough", 9, LoopLearning.askHour(answered(20, 20)))
        assertEquals(20, LoopLearning.askHour(answered(19, 20, 21)))
        assertEquals("only the last five", 20, LoopLearning.askHour(answered(8, 8, 8, 20, 20, 20, 21, 7)))
        assertEquals("never in quiet hours", 21, LoopLearning.askHour(answered(23, 23, 23)))
        assertEquals(8, LoopLearning.askHour(answered(6, 7, 7)))
        // A swiped question or another kind's answer says nothing about the hour.
        assertEquals(9, LoopLearning.askHour(answered(20, 20) + LoopLearning.Sent(Loop.OUTCOME, t0, Loop.IGNORED, t0.withHour(20)) +
            LoopLearning.Sent("repeat", t0, Loop.ACTED, t0.withHour(20))))
    }

    // The replay.

    private fun ms(t: LocalDateTime) = t.toInstant(ZoneOffset.UTC).toEpochMilli()
    private class Rec(val job: String, val sentAt: LocalDateTime, var outcome: String? = null, var outcomeAt: LocalDateTime? = null)
    private data class AskState(var asks: Int = 0, var answer: String? = null, var answeredAt: LocalDateTime? = null)

    @Test fun eightWeeks() {
        val start = t0
        val end = start.plusWeeks(8)
        // Physio every Tuesday at 10:00; two repeats; a promise to ask about every third day from 3 November.
        val appointments = (0 until 8).map { LoopRules.Appointment(100L + it, "Physio", LocalDateTime.of(2026, 11, 3, 10, 0).plusWeeks(it.toLong()), "medical") }
        val repeatsDue = listOf(LocalDate.of(2026, 11, 27), LocalDate.of(2026, 12, 25))
        val ordered = mutableSetOf<String>()
        val promises = (0 until 18).map { i ->
            val day = LocalDate.of(2026, 11, 3).plusDays(3L * i)
            "p$i" to day
        }
        val asks = promises.associate { it.first to AskState() }
        val recs = mutableMapOf<Long, Rec>()
        val timers = mutableMapOf<String, LocalDateTime>()
        val fired = mutableSetOf<String>()
        val outbox = mutableListOf<OutboxMessage>()
        val posted = mutableListOf<Pair<LocalDateTime, List<OutboxMessage>>>()
        val toAnswer = mutableListOf<Pair<LocalDateTime, List<OutboxMessage>>>()
        var budget = Budget.State()
        var nextId = 1L

        fun history() = recs.values.map { LoopLearning.Sent(it.job, it.sentAt, it.outcome, it.outcomeAt) }
        fun items(t: LocalDateTime): LoopRules.Items {
            val h = history()
            val repeats = repeatsDue.map { d -> LoopRules.Repeat("levetiracetam-$d", "Levetiracetam", d, "levetiracetam-$d" in ordered) }
            val a = promises.map { (k, day) ->
                val s = asks.getValue(k)
                LoopRules.Ask(k, "Did you do thing $k?", "I'll do thing $k.", day.minusDays(7), day, s.asks, s.answer, s.answeredAt)
            }
            return LoopRules.Items(appointments, repeats, a, LoopLearning.pauses(h, t).map { it.job }.toSet(), LoopLearning.askHour(h))
        }

        var t = start
        while (t.isBefore(end)) {
            // Her answers: questions answered at about 20:10 (or 10 minutes later if asked after 20:00), appointment
            // reminders swiped away an hour later, repeat nudges tapped an hour later (and the repeat then ordered).
            toAnswer.filter { !it.first.isAfter(t) }.forEach { pair ->
                toAnswer.remove(pair)
                val ms = pair.second
                val answer = when {
                    ms.first().job == Loop.OUTCOME -> Loop.KEPT
                    ms.any { it.job == "repeat" } -> Loop.ACTED
                    else -> Loop.IGNORED
                }
                ms.forEach { m -> recs.getValue(m.id).apply { outcome = answer; outcomeAt = pair.first } }
                ms.filter { it.job == Loop.OUTCOME }.forEach { m ->
                    asks.getValue(LoopRules.outcomeKey(m.key)!!).apply { this.answer = answer; answeredAt = pair.first }
                }
                ms.filter { it.job == "repeat" }.forEach { m -> ordered += m.key.removePrefix("repeat:").substringBeforeLast(':') }
                budget = Budget.after(budget, if (answer == Loop.KEPT) Loop.ACTED else answer)
            }
            val now = items(t)
            if (t.hour % 3 == 0) {
                val wanted = LoopRules.followUps(now, t)
                // As the runner does: a timer not yet fired moves when its time changes (the learned hour).
                wanted.filter { it.key !in fired }.forEach { f -> timers[f.key] = f.at }
                timers.keys.retainAll(wanted.map { it.key }.toSet())
            }
            timers.filterValues { !it.isAfter(t) }.keys.toList().forEach { key ->
                timers.remove(key); fired += key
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
                d.post.forEach { m ->
                    assertFalse("${m.job} sent while paused, at $t", m.job in now.paused)
                    recs[m.id] = Rec(m.job, t)
                    outbox[outbox.indexOfFirst { it.id == m.id }] = m.copy(state = "sent")
                    LoopRules.outcomeKey(m.key)?.let { asks.getValue(it).asks++ }
                }
                posted += t to d.post
                val answerAt = if (d.post.first().job == Loop.OUTCOME) maxOf(t.toLocalDate().atTime(20, 10), t.plusMinutes(10)) else t.plusHours(1)
                toAnswer += answerAt to d.post
            }
            t = t.plusHours(1)
        }

        val byJob = posted.flatMap { (at, ms) -> ms.map { it.job to at } }.groupBy({ it.first }, { it.second })
        println("Learning: ${posted.size} notifications in 8 weeks, budget ended at ${budget.budget}\n" +
            posted.joinToString("\n") { "  ${it.first} " + it.second.joinToString(" + ") { m -> m.title } })

        // Appointment reminders: swiped three times, then none for 14 days, then they come back.
        val swiped = recs.values.filter { it.job == "appointment" && it.outcome == Loop.IGNORED }.sortedBy { it.outcomeAt }
        val pausedAt = swiped[2].outcomeAt!!
        val reminders = byJob.getValue("appointment")
        assertTrue("no appointment reminder in the 14 days after the third swipe",
            reminders.none { it.isAfter(pausedAt) && it.isBefore(pausedAt.plusDays(14)) })
        assertTrue("appointment reminders come back after the pause", reminders.any { !it.isBefore(pausedAt.plusDays(14)) })
        // The other kinds go on meanwhile.
        assertTrue("the repeat nudge is sent during the appointments' pause",
            byJob.getValue("repeat").any { it.isAfter(pausedAt) && it.isBefore(pausedAt.plusDays(14)) })
        assertTrue("questions are asked during the appointments' pause",
            byJob.getValue(Loop.OUTCOME).any { it.isAfter(pausedAt) && it.isBefore(pausedAt.plusDays(14)) })

        // Questions: at 9:00 at first; after three evening answers, in the evening (or the next morning when that day's
        // budget was spent), never during the day.
        val questions = byJob.getValue(Loop.OUTCOME).sorted()
        assertEquals(9, questions.first().hour)
        val third = recs.values.filter { it.job == Loop.OUTCOME && it.outcome == Loop.KEPT }.mapNotNull { it.outcomeAt }.sorted()[2]
        val later = questions.filter { it.isAfter(third) }
        assertTrue("questions after the third answer are asked in the evening: $later", later.all { it.hour >= 20 || it.hour < 9 })
        assertTrue("most of them at 20:00: $later", later.count { it.hour == 20 } >= later.size / 2)
        assertTrue("every promise asked about once", asks.values.all { it.asks <= 1 })
    }
}
