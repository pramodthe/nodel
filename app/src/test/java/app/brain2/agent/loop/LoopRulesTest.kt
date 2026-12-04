package app.brain2.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The check-ins' rules with a fake clock: follow-ups, messages, pacing and the budget (agent-v2.md §3.8). */
class LoopRulesTest {
    private val now = LocalDateTime.of(2026, 11, 30, 9, 40)
    private val blood = LoopRules.Appointment(158, "Blood test", LocalDateTime.of(2026, 12, 4, 9, 15), "medical")
    private val keppra = LoopRules.Repeat("levetiracetam", "Levetiracetam", LocalDate.of(2026, 12, 18), ordered = false)
    private val vitD = LoopRules.Repeat("colecalciferol", "Colecalciferol", LocalDate.of(2026, 12, 13), ordered = true)
    private val items = LoopRules.Items(listOf(blood), listOf(keppra, vitD))

    @Test fun followUpsAreTheEveningBeforeAndAWeekBefore() {
        val f = LoopRules.followUps(items, now).associate { it.key to it.at }
        assertEquals(LocalDateTime.of(2026, 12, 3, 18, 0), f["appointment:158:2026-12-04T09:15"])
        assertEquals(LocalDateTime.of(2026, 12, 11, 9, 0), f["repeat:levetiracetam:2026-12-18"])
        assertEquals("an ordered repeat needs no follow-up", 2, f.size)
    }

    @Test fun aFollowUpWhoseTimePassedIsDueNowIfItsItemIsStillAhead() {
        val late = LocalDateTime.of(2026, 12, 3, 21, 0)
        assertEquals(late, LoopRules.followUps(items, late).first { it.key.startsWith("appointment") }.at)
        assertTrue(LoopRules.followUps(items, LocalDateTime.of(2026, 12, 4, 10, 0)).none { it.key.startsWith("appointment") })
    }

    @Test fun theMessageSaysWhenAndWhatTheButtonDoes() {
        val m = LoopRules.message("appointment:158:2026-12-04T09:15", items, LocalDateTime.of(2026, 12, 3, 18, 0))!!
        assertEquals("Blood test tomorrow, 9:15 am", m.title)
        assertEquals("From a medical document. Add it to your calendar?", m.text)
        assertEquals("calendar:2026-12-04T09:15|Blood test", m.act)
        val r = LoopRules.message("repeat:levetiracetam:2026-12-18", items, LocalDateTime.of(2026, 12, 11, 9, 0))!!
        assertEquals("Order your Levetiracetam repeat", r.title)
        assertEquals("It's due on Fri 18 Dec, in 7 days. Want a reminder to order it?", r.text)
        assertEquals("remind:2026-12-16T09:00", r.act)
        assertEquals("Remind me on Wed 16 Dec", r.actLabel)
    }

    @Test fun nothingIsSaidAboutWhatWasDoneOrIsGone() {
        assertNull(LoopRules.message("appointment:158:2026-12-04T09:15", items, LocalDateTime.of(2026, 12, 4, 9, 30)))
        assertNull(LoopRules.message("appointment:158:2026-12-04T09:15", items.copy(appointments = emptyList()), now))
        assertNull(LoopRules.message("repeat:levetiracetam:2026-12-18", items.copy(repeats = listOf(keppra.copy(ordered = true))), now))
        assertNull(LoopRules.message("repeat:colecalciferol:2026-12-13", items, now))
    }

    @Test fun aMessageHeldOvernightIsWordedForTheMorningItIsShown() {
        val night = LocalDateTime.of(2026, 12, 3, 22, 30)
        val m = LoopRules.message(LoopRules.key(blood), items, night)!!
        assertEquals("Blood test tomorrow, 9:15 am", m.title)
        val queued = OutboxMessage(id = 7, key = m.key, job = m.job, title = m.title, text = m.text, why = m.why, createdAt = 0)
        val morning = LoopRules.refresh(listOf(queued), items, LocalDateTime.of(2026, 12, 4, 8, 0))
        assertEquals("Blood test today, 9:15 am", morning.current.single().title)
        assertEquals(7L, morning.current.single().id)
        val after = LoopRules.refresh(listOf(queued), items, LocalDateTime.of(2026, 12, 4, 10, 0))
        assertTrue(after.current.isEmpty()); assertEquals(listOf(7L), after.stale.map { it.id })
    }

    private fun msg(id: Long, level: String = Loop.INFORM, notBefore: Long = 0) =
        OutboxMessage(id = id, key = "k$id", job = "j", level = level, title = "t$id", text = "", why = "", notBefore = notBefore, createdAt = 0)

    @Test fun pacingKeepsQuietHoursAndTheBudget() {
        val noon = LocalDateTime.of(2026, 12, 3, 12, 0)
        assertEquals(listOf(1L, 2L), Pacing.decide(listOf(msg(1), msg(2), msg(3)), noon, 0, 0, 1).post.map { it.id })
        val night = Pacing.decide(listOf(msg(1)), LocalDateTime.of(2026, 12, 3, 23, 0), 0, 0, 3)
        assertTrue(night.post.isEmpty()); assertEquals(LocalDateTime.of(2026, 12, 4, 8, 0), night.retryAt)
        val early = Pacing.decide(listOf(msg(1)), LocalDateTime.of(2026, 12, 3, 6, 0), 0, 0, 3)
        assertEquals(LocalDateTime.of(2026, 12, 3, 8, 0), early.retryAt)
        val spent = Pacing.decide(listOf(msg(1)), noon, 0, 1, 1)
        assertTrue(spent.post.isEmpty()); assertEquals(LocalDateTime.of(2026, 12, 4, 8, 0), spent.retryAt)
        assertEquals("what doesn't fit waits for tomorrow when today's budget is spent", LocalDateTime.of(2026, 12, 4, 8, 0),
            Pacing.decide(listOf(msg(1), msg(2), msg(3)), noon, 0, 0, 1).retryAt)
        assertEquals("…and goes again now when it isn't", noon, Pacing.decide(listOf(msg(1), msg(2), msg(3)), noon, 0, 0, 2).retryAt)
        assertEquals("alerts skip both", listOf(9L), Pacing.decide(listOf(msg(9, Loop.ALERT)), LocalDateTime.of(2026, 12, 3, 23, 0), 0, 5, 1).post.map { it.id })
    }

    @Test fun theBudgetStartsAtOneAndFollowsWhatTheUserDoes() {
        var s = Budget.State()
        assertEquals(1, s.budget)
        repeat(3) { s = Budget.after(s, Loop.ACTED) }
        assertEquals(2, s.budget)
        s = Budget.after(s, Loop.ACTED); s = Budget.after(s, Loop.LATER)
        assertEquals("a miss breaks the run of acts", 2, s.budget)
        s = Budget.after(s, Loop.IGNORED)
        assertEquals(1, s.budget)
        repeat(4) { s = Budget.after(s, Loop.LATER) }
        assertEquals("never below 1", 1, s.budget)
        repeat(12) { s = Budget.after(s, Loop.ACTED) }
        assertEquals("never above 3", 3, s.budget)
    }

    @Test fun aConnectQuestionIsPostedOnItsOwnSoItsYesAndNoFit() {
        val noon = LocalDateTime.of(2026, 11, 30, 12, 0)
        val connect = msg(1).copy(job = Loop.CONNECT)
        val first = Pacing.decide(listOf(connect, msg(2), msg(3)), noon, 0, sentToday = 0, budget = 3)
        assertEquals(listOf(1L), first.post.map { it.id })
        assertEquals("the rest go again now", noon, first.retryAt)
        val other = Pacing.decide(listOf(msg(2), connect, msg(3)), noon, 0, sentToday = 0, budget = 3)
        assertEquals("never merged with others", listOf(2L, 3L), other.post.map { it.id })
    }
}
