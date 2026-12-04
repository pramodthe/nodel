package app.brain2.genui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BriefRulesTest {
    private val today = LocalDate.of(2026, 11, 22)   // Sunday

    @Test fun dueDatesAreRelativeToWhenThePromiseWasWritten() {
        assertEquals(LocalDate.of(2026, 11, 26), BriefRules.dueOf("Promise to send the Leeds deck by Thursday night.", LocalDate.of(2026, 11, 20)))
        assertEquals(LocalDate.of(2026, 11, 29), BriefRules.dueOf("Visit Mum on the 29th.", LocalDate.of(2026, 11, 21)))
        assertEquals(null, BriefRules.dueOf("Need to return Priya's copy of The Overstory.", LocalDate.of(2026, 11, 2)))
    }

    @Test fun dueTodayRemindsThisEveningOrSoon() {
        assertEquals(today.atTime(18, 0), BriefRules.remindAt("today", today, today.atTime(9, 0)))
        assertEquals(today.atTime(20, 0), BriefRules.remindAt("today", today, today.atTime(18, 40)))
    }

    @Test fun appointmentsFromDocumentsAndMissingMeals() {
        val now = today.atTime(14, 30)
        val appts = listOf(
            BriefRules.Appointment(5, "Blood test", today.plusDays(2).atTime(10, 30), "letter"),
            BriefRules.Appointment(6, "Dentist", today.plusDays(20).atTime(9, 0), "letter"),     // too far off
            BriefRules.Appointment(7, "Physio", today.minusDays(1).atTime(9, 0), "medical"),    // already past
        )
        val x = BriefRules.extras(now, appts, mealsToday = setOf("breakfast"), mealDaysThisWeek = 3)
        assertEquals(listOf("appointment", "meal"), x.map { it.kind })
        assertEquals("calendar:2026-11-24T10:30|Blood test", x[0].act)
        assertTrue(x[0].reason.startsWith("Tue 24 Nov, 10:30 am"))
        assertEquals("Log lunch", x[1].action)
        // Lunch already logged, or someone who doesn't log meals: no nudge.
        assertTrue(BriefRules.extras(now, emptyList(), setOf("lunch"), 3).isEmpty())
        assertTrue(BriefRules.extras(now, emptyList(), emptySet(), 1).isEmpty())
    }

    @Test fun anAppointmentSaysWhichKindOfDocumentItCameFrom() {
        assertEquals("from a medical document", BriefRules.from("medical"))
        assertEquals("from a letter", BriefRules.from("letter"))
        assertEquals("from a bill", BriefRules.from("invoice"))
        assertEquals("from a document you kept", BriefRules.from(null))
        assertEquals("from a document you kept", BriefRules.from("photo"))
    }
}
