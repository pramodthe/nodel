package app.nodel.genui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** The weekly review's lines ([WeekRules]) for Maya's week of 30 November 2026, and when Home shows it. */
class WeekRulesTest {
    private val monday = LocalDate.of(2026, 11, 30)
    private fun d(day: Int, month: Int = 11) = LocalDate.of(2026, month, day)

    @Test fun mayasWeek() {
        val r = WeekRules.review(monday,
            kept = listOf(WeekRules.Done("visit Mum", d(30)), WeekRules.Done("“The money's sent”", d(30)), WeekRules.Done("send the Leeds deck to Tom", d(23))),
            open = listOf(WeekRules.Open("tell the surgery, the bank and Harbour Mutual", d(27)), WeekRules.Open("book the table", d(8, 12))),
            spent = listOf(WeekRules.Spend(46.2, d(1, 12), "the weekly shop", "Waitrose"), WeekRules.Spend(12.0, d(3, 12), "a lamp bulb", null),
                WeekRules.Spend(32.0, d(22), "a kettle", "Argos")),
            ahead = listOf(WeekRules.Ahead("Mum's sixtieth lunch", d(13, 12), null), WeekRules.Ahead("Blood test", d(20, 12), "09:15")),
            notes = 4, asked = 2, answered = 2)!!
        assertEquals("week:2026-11-30", r.key)
        assertEquals("Your week, 30 Nov – 6 Dec", r.title)
        assertEquals(listOf(
            "kept" to "You kept 2 promises: visit Mum, “The money's sent”.",
            "todo" to "Still to do: tell the surgery, the bank and Harbour Mutual.",
            "money" to "You spent £58.20 on 2 things, the most at Waitrose (£46.20).",
            "next" to "Next week: Mum's sixtieth lunch, Sun 13 Dec.",
            "notes" to "You wrote 4 notes; check-ins sent you 2 reminders or questions and you answered all of them.",
        ), r.lines.map { it.kind to it.text })
    }

    @Test fun aQuietWeekHasNoReview() {
        assertNull(WeekRules.review(monday, emptyList(), emptyList(), emptyList(), listOf(WeekRules.Ahead("Blood test", d(20, 12), null)), 0, 0, 0))
    }

    @Test fun longListsAreCut() {
        val r = WeekRules.review(monday, (1..5).map { WeekRules.Done("thing $it", d(30)) }, emptyList(), emptyList(), emptyList(), 0, 0, 0)!!
        assertEquals("You kept 5 promises: thing 1, thing 2, thing 3 and 2 more.", r.lines.single().text)
    }

    @Test fun goalsComeFirst() {
        val r = WeekRules.review(monday, emptyList(), emptyList(), emptyList(), emptyList(), 0, 0, 0,
            goals = listOf(WeekRules.GoalWeek("Write 3 notes a week", true), WeekRules.GoalWeek("Call or text Mum every week", false)))!!
        assertEquals("goals" to "Goals: 1 of 2 met; missed: call or text Mum every week.", r.lines.single().let { it.kind to it.text })
        assertEquals("Goals: all 1 met.", WeekRules.review(monday, emptyList(), emptyList(), emptyList(), emptyList(), 0, 0, 0,
            goals = listOf(WeekRules.GoalWeek("Write 3 notes a week", true)))!!.lines.single().text)
    }

    @Test fun shownOnSundayAndMonday() {
        assertEquals(monday, WeekRules.weekShown(d(6, 12)))   // Sunday: this week
        assertEquals(monday, WeekRules.weekShown(d(7, 12)))   // Monday: last week
        assertNull(WeekRules.weekShown(d(10, 12)))            // Thursday
    }

    @Test fun memorysChangesFromNotes() {
        val r = WeekRules.review(monday, emptyList(), emptyList(), emptyList(), emptyList(), notes = 0, asked = 0, answered = 0,
            met = listOf(WeekRules.Met("Daniel", d(1, 12)), WeekRules.Met("Rosa", d(3, 12)), WeekRules.Met("Tom", d(2, 3))),
            ended = listOf(
                WeekRules.Ended("you live in Hove", d(2, 12), now = "you live in Leeds"),
                WeekRules.Ended("you use Levetiracetam tablets", d(4, 12), corrected = true),
                WeekRules.Ended("you want to work at Halcyon", d(5, 12)),
                WeekRules.Ended("you own a bike", d(10, 12)),   // the week after
            ))!!
        assertEquals(listOf(
            "memory" to "New in memory: Daniel, Rosa.",
            "changed" to "Changed in memory: “you live in Hove” became “you live in Leeds”; you corrected “you use Levetiracetam tablets”; " +
                "“you want to work at Halcyon” ended.",
        ), r.lines.map { it.kind to it.text })
    }
}
