package app.nodel.goals

import app.nodel.core.data.Goal
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Goals' progress ([GoalRules]) on one week, Monday 7 to Sunday 13 December 2026, asked on Thursday the 10th. Each
 * expected line was worked out by hand from the records below.
 */
class GoalRulesTest {
    private val thu = LocalDate.of(2026, 12, 10)
    private fun d(day: Int, month: Int = 12) = LocalDate.of(2026, month, day)
    private fun goal(kind: String, target: Double, days: Int? = null, about: String? = null, until: String? = null, created: LocalDate = d(1)) =
        Goal(kind = kind, target = target, days = days, about = about, until = until, createdAt = created.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())

    private val r = GoalRules.Records(
        steps = mapOf(d(7) to 9000, d(8) to 4000, d(9) to 8500, d(10) to 3000, d(6) to 12000),
        notes = listOf(GoalRules.Dated(d(7), "Gym after work, legs."), GoalRules.Dated(d(8), "Shopping list: eggs."), GoalRules.Dated(d(9), "gym again, back")),
        outcomes = listOf(GoalRules.Asked(d(23, 11), "kept", 1), GoalRules.Asked(d(30, 11), "kept", 1), GoalRules.Asked(d(27, 11), "not_yet", 1),
            GoalRules.Asked(d(5), null, 1), GoalRules.Asked(d(12), null, 0), GoalRules.Asked(d(1, 11), "kept", 1)),
        ticked = listOf(d(7), d(10), d(3)),
        contacts = listOf(GoalRules.Contact(d(8), "text", "Mum"), GoalRules.Contact(d(2), "call", "Priya")),
        saved = listOf(GoalRules.Saved(d(2), 100.0), GoalRules.Saved(d(9), 50.0), GoalRules.Saved(d(20, 11), 30.0)),
    )

    private fun check(g: Goal, title: String, line: String, met: Boolean, behind: Boolean, canStillMake: Boolean = true) {
        val p = GoalRules.progress(g, r, thu)
        assertEquals(title, p.title); assertEquals(line, p.line)
        assertEquals("met: $line", met, p.met); assertEquals("behind: $line", behind, p.behind); assertEquals("can still make: $line", canStillMake, p.canStillMake)
    }

    @Test fun steps() {
        // Mon 9,000 and Wed 8,500 count; Thursday's 3,000 can still grow, and Fri–Sun are left: 2 + 4 ≥ 5.
        check(goal("steps", 8000.0, days = 5), "8,000 steps on 5 days a week", "2 of 5 days so far", met = false, behind = false)
    }

    @Test fun notesAboutAWord() =
        check(goal("notes", 3.0, about = "gym"), "Write 3 notes a week about gym", "2 of 3 notes so far", met = false, behind = false)

    @Test fun todos() =
        // Mon and Thu this week (the 3rd is last week); an even pace would be 3 by Thursday.
        check(goal("todos", 5.0), "Tick off 5 to-dos a week", "2 of 5 to-dos so far", met = false, behind = true)

    @Test fun contact() {
        check(goal("contact", 1.0, about = "Mum"), "Call or text Mum every week", "Texted Mum on Tue 8 Dec", met = true, behind = false)
        // Priya was called last week, not this one; three days are left, so not behind yet.
        check(goal("contact", 1.0, about = "Priya"), "Call or text Priya every week", "Not yet this week", met = false, behind = false)
    }

    @Test fun promises() =
        // From 11 Nov: kept 23 Nov and 30 Nov, not yet 27 Nov, asked and unanswered 5 Dec; 12 Dec isn't due, 1 Nov is too old.
        check(goal("promises", 80.0), "Keep 80% of my promises", "2 of 4 kept in the last 30 days (50%)", met = false, behind = true)

    @Test fun save() =
        // Set on 1 Dec: £100 and £50 since (the £30 was before); an even pace is £37.50 by the 10th.
        check(goal("save", 500.0, until = "2027-03-31"), "Save £500 by 31 Mar 2027", "£150 of £500, by Wed 31 Mar", met = false, behind = false)

    @Test fun pastTheGoal() {
        val p = GoalRules.progress(goal("notes", 1.0), r, thu)
        assertEquals("3 notes so far (goal 1)", p.line); assertEquals(true, p.met)
    }

    @Test fun aFinishedWeek() {
        val p = GoalRules.progress(goal("todos", 1.0), r, d(6))
        assertEquals("1 of 1 to-do", p.line); assertEquals(true, p.met)
    }
}
