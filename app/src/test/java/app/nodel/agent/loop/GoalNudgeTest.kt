package app.nodel.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Check-ins' goal nudge: once a week, from Thursday 18:00 to Saturday, about the first goal behind but still possible. */
class GoalNudgeTest {
    private val notes = LoopRules.GoalState(3, "Write 3 notes a week", "1 of 3 notes so far", met = false, behind = true, canStillMake = true)
    private fun items(vararg g: LoopRules.GoalState) = LoopRules.Items(goals = g.toList())
    private fun goal(f: List<LoopRules.FollowUp>) = f.singleOrNull { it.key.startsWith("goal:") }
    private val monday = LocalDateTime.of(2026, 12, 7, 10, 0)

    @Test fun setForThursdayEvening() {
        val f = goal(LoopRules.followUps(items(notes), monday))!!
        assertEquals("goal:3:2026-12-07", f.key)
        assertEquals(LocalDateTime.of(2026, 12, 10, 18, 0), f.at)
        // Later in the week it is due at once; on Sunday it's too late.
        assertEquals(LocalDateTime.of(2026, 12, 11, 9, 0), goal(LoopRules.followUps(items(notes), LocalDateTime.of(2026, 12, 11, 9, 0)))!!.at)
        assertNull(goal(LoopRules.followUps(items(notes), LocalDateTime.of(2026, 12, 13, 9, 0))))
    }

    @Test fun onlyWhenBehindButPossible() {
        assertNull(goal(LoopRules.followUps(items(notes.copy(met = true, behind = false)), monday)))
        assertNull(goal(LoopRules.followUps(items(notes.copy(behind = false)), monday)))
        assertNull(goal(LoopRules.followUps(items(notes.copy(canStillMake = false)), monday)))
        // Two goals behind: only the first is nudged.
        val walk = LoopRules.GoalState(4, "8,000 steps on 5 days a week", "1 of 5 days so far", false, true, true)
        assertEquals("goal:3:2026-12-07", goal(LoopRules.followUps(items(notes, walk), monday))!!.key)
        assertNull(goal(LoopRules.followUps(LoopRules.Items(goals = listOf(notes), paused = setOf("goal")), monday)))
        // The share of promises kept isn't a week's goal: never nudged.
        assertNull(goal(LoopRules.followUps(items(notes.copy(weekly = false)), monday)))
    }

    @Test fun theMessageAndItsDrop() {
        val thu = LocalDateTime.of(2026, 12, 10, 18, 0)
        val m = LoopRules.message("goal:3:2026-12-07", items(notes), thu)!!
        assertEquals("Write 3 notes a week", m.title)
        assertEquals("1 of 3 notes so far. There's still time this week.", m.text)
        assertEquals("open:goals", m.act)
        // Met before it went out, or last week's nudge: nothing to say.
        assertNull(LoopRules.message("goal:3:2026-12-07", items(notes.copy(met = true, behind = false)), thu))
        assertNull(LoopRules.message("goal:3:2026-11-30", items(notes), thu))
    }

    @Test fun afterTheOtherCheckIns() {
        fun out(id: Long, job: String) = OutboxMessage(id = id, key = "$job:$id", job = job, title = job, text = "", why = "", createdAt = 0)
        val thu = LocalDateTime.of(2026, 12, 10, 18, 0)
        val d = Pacing.decide(listOf(out(1, "goal"), out(2, Loop.OUTCOME)), thu, thu.toInstant(ZoneOffset.UTC).toEpochMilli(), 0, 1)
        assertEquals(listOf(2L), d.post.map { it.id })
        assertTrue(d.retryAt != null)
    }
}
