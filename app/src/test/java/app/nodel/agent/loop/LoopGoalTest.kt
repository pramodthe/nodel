package app.nodel.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Nodel's own goal, "no promise slips by" ([LoopGoal]): the score, the change it makes, keeping or undoing it, and what
 * each change does to check-ins' rules. Then 12 weeks of two users: one a change helps, one it can't.
 */
class LoopGoalTest {
    private val monday = LocalDate.of(2026, 12, 14)
    private fun p(day: LocalDate, asks: Int, answer: String?, closedAfter: Long? = 0) = LoopGoal.Promise(day, asks, answer, closedAfter?.let { day.plusDays(it) })

    @Test fun theScore() {
        val due = listOf(p(monday.minusDays(10), 1, Loop.KEPT), p(monday.minusDays(12), 1, Loop.KEPT, closedAfter = 9),   // closed, but 9 days late
            p(monday.minusDays(14), 1, null, null), p(monday.minusDays(16), 0, null, null), p(monday.minusDays(18), 1, Loop.NOT_YET),
            p(monday.minusDays(20), 0, Loop.KEPT), p(monday.minusDays(3), 1, null, null))              // too recent to judge
        val s = LoopGoal.current(due, monday)
        assertEquals(2, s.closed); assertEquals(6, s.total); assertEquals(33, s.pct)
        assertEquals(mapOf(LoopGoal.Cause.NO_ANSWER to 2, LoopGoal.Cause.NEVER_ASKED to 1, LoopGoal.Cause.NOT_YET to 1), s.misses)
    }

    @Test fun belowTheAimItTriesTheChangeForTheCommonestSlip() {
        val due = listOf(p(monday.minusDays(10), 1, null, null), p(monday.minusDays(12), 1, null, null), p(monday.minusDays(14), 1, Loop.NOT_YET),
            p(monday.minusDays(16), 1, Loop.KEPT), p(monday.minusDays(18), 1, Loop.KEPT))
        val (s, c) = LoopGoal.weekly(LoopGoal.State(), due, monday)
        assertEquals(LoopGoal.Lever.ASK_AGAIN, c!!.lever); assertEquals("on", c.action)
        assertEquals("2 of 5 promises closed in time (40%, aim 80%); 2 of the others were asked but never answered", c.why)
        assertEquals(setOf(LoopGoal.Lever.ASK_AGAIN), s.on)
        assertNull("once a week", LoopGoal.weekly(s, due, monday.plusDays(2)).second)
        assertNull("not judged before two weeks", LoopGoal.weekly(s, due, monday.plusDays(7)).second)
    }

    @Test fun keptIfItHelpedUndoneIfNot() {
        val start = LoopGoal.State(on = setOf(LoopGoal.Lever.ASK_AGAIN), trial = LoopGoal.Trial(LoopGoal.Lever.ASK_AGAIN, monday, LoopGoal.Score(2, 5)))
        val later = monday.plusDays(21)
        val better = listOf(p(monday, 2, Loop.KEPT, 2), p(monday.plusDays(3), 2, Loop.KEPT, 2), p(monday.plusDays(7), 1, Loop.KEPT), p(monday.plusDays(10), 2, null, null))
        val (kept, k) = LoopGoal.weekly(start, better, later)
        assertEquals("kept", k!!.action); assertEquals(setOf(LoopGoal.Lever.ASK_AGAIN), kept.on); assertNull(kept.trial)
        val worse = listOf(p(monday, 2, null, null), p(monday.plusDays(3), 2, null, null), p(monday.plusDays(7), 1, Loop.KEPT), p(monday.plusDays(10), 2, null, null))
        val (undone, u) = LoopGoal.weekly(start, worse, later)
        assertEquals("undone", u!!.action); assertTrue(undone.on.isEmpty()); assertEquals(later, undone.undone[LoopGoal.Lever.ASK_AGAIN])
        // Too few promises since it started: it goes on trying.
        assertNull(LoopGoal.weekly(start, better.take(2), later).second)
    }

    @Test fun fewPromisesOrOnTargetChangeNothing() {
        assertNull(LoopGoal.weekly(LoopGoal.State(), listOf(p(monday.minusDays(10), 1, null, null), p(monday.minusDays(12), 1, null, null)), monday).second)
        assertNull(LoopGoal.weekly(LoopGoal.State(), (1..5).map { p(monday.minusDays(7L + it), 1, Loop.KEPT) }, monday).second)
    }

    @Test fun theUserCanUndoIt() {
        val s = LoopGoal.State(on = setOf(LoopGoal.Lever.ASK_AGAIN), trial = LoopGoal.Trial(LoopGoal.Lever.ASK_AGAIN, monday, LoopGoal.Score(2, 5)))
        val u = LoopGoal.undo(s, LoopGoal.Lever.ASK_AGAIN, monday.plusDays(3))
        assertTrue(u.on.isEmpty()); assertNull(u.trial); assertEquals("you undid it", u.log.last().why)
    }

    // ---- what each change does to check-ins

    private val ask = LoopRules.Ask("k", "Did you send the deck?", "I'll send the deck.", monday.minusDays(7), monday, 1, null, null,
        askedAt = monday.atTime(9, 0))

    @Test fun askAgainAsksAnUnansweredQuestionOnceMore() {
        assertNull(LoopRules.nextAsking(ask, monday.plusDays(2)))
        assertEquals(2, LoopRules.nextAsking(ask, monday.plusDays(2), setOf(LoopGoal.Lever.ASK_AGAIN)))
        assertEquals(monday.plusDays(2), LoopRules.askDay(ask, 2, monday, setOf(LoopGoal.Lever.ASK_AGAIN)))
    }

    @Test fun soonerAgainAsksTheDayAfterNotYet() {
        val notYet = ask.copy(answer = Loop.NOT_YET, answeredAt = monday.atTime(20, 0))
        assertEquals(monday.plusDays(3), LoopRules.askDay(notYet, 2, monday))
        assertEquals(monday.plusDays(1), LoopRules.askDay(notYet, 2, monday, setOf(LoopGoal.Lever.SOONER_AGAIN)))
    }

    @Test fun questionsFirstGoesBeforeAnAppointment() {
        fun out(id: Long, job: String) = OutboxMessage(id = id, key = "$job:$id", job = job, title = job, text = "", why = "", createdAt = 0)
        val t = LocalDateTime.of(2026, 12, 14, 18, 0); val ms = t.toInstant(ZoneOffset.UTC).toEpochMilli()
        val q = listOf(out(1, "appointment"), out(2, Loop.OUTCOME))
        assertEquals(listOf(1L), Pacing.decide(q, t, ms, 0, 1).post.map { it.id })
        assertEquals(listOf(2L), Pacing.decide(q, t, ms, 0, 1, questionsFirst = true).post.map { it.id })
    }

    // ---- 12 weeks

    /**
     * Three promises come due each week. [answers] says what this user does with one, given the changes in force on its
     * day: a promise closed (on its day), asked and left, or "Not yet" and left.
     */
    private fun weeks(answers: (Set<LoopGoal.Lever>) -> List<Pair<Int, String?>>): Pair<LoopGoal.State, List<Int>> {
        var state = LoopGoal.State()
        val promises = mutableListOf<LoopGoal.Promise>()
        val scores = mutableListOf<Int>()
        for (w in 0 until 12) {
            val mon = LocalDate.of(2026, 9, 7).plusWeeks(w.toLong())
            val (s, _) = LoopGoal.weekly(state, promises, mon)
            assertTrue("one change on trial at most", s.trial == null || s.on.contains(s.trial!!.lever))
            state = s
            scores += LoopGoal.current(promises, mon).pct
            answers(state.on).forEachIndexed { i, (asks, answer) ->
                val day = mon.plusDays(i * 2L)
                promises += LoopGoal.Promise(day, asks, answer, if (answer != null) day else null)
            }
        }
        return state to scores
    }

    @Test fun aUserWhoAnswersTheSecondTime() {
        // Ignores a question the first time; answers Done when it's asked again.
        val (state, scores) = weeks { on -> List(3) { if (LoopGoal.Lever.ASK_AGAIN in on) 2 to Loop.KEPT else 1 to null } }
        assertTrue(state.log.first().let { it.lever == LoopGoal.Lever.ASK_AGAIN && it.action == "on" })
        assertTrue(state.log.any { it.lever == LoopGoal.Lever.ASK_AGAIN && it.action == "kept" })
        assertEquals(setOf(LoopGoal.Lever.ASK_AGAIN), state.on)
        assertTrue("reaches the aim: $scores", scores.last() >= LoopGoal.TARGET)
    }

    @Test fun aUserNoChangeHelps() {
        // Never answers: each change is tried, judged and undone, one at a time; none is retried within 8 weeks.
        val (state, _) = weeks { List(3) { 1 to null } }
        assertTrue(state.on.isEmpty() || state.trial != null)
        val undone = state.log.filter { it.action == "undone" }
        assertTrue(undone.isNotEmpty())
        assertEquals("never undone twice: $undone", undone.size, undone.map { it.lever }.distinct().size)
    }
}
