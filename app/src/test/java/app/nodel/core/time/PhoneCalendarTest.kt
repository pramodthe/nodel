package app.nodel.core.time

import app.nodel.plans.PlansAsk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/** The calendar's events for Plans: Maya's made-up calendar read, and each event as a record with its people. */
class PhoneCalendarTest {
    private fun maya() = PhoneCalendar.parse(File("../testdata/maya/calendar.jsonl").readText())

    @Test fun `Maya's calendar reads, with times, all-day days and places`() {
        val events = maya()
        assertEquals(8, events.size)
        val dinner = events.single { it.title == "Dinner with Priya" }
        assertEquals(LocalDateTime.of(2026, 12, 17, 19, 30), dinner.start)
        assertEquals("Priya's", dinner.location)
        val christmas = events.single { it.title == "Christmas at Mum's" }
        assertEquals(true, christmas.allDay)
        assertEquals(LocalDate.of(2026, 12, 25), christmas.start.toLocalDate())
        assertNull(christmas.location)
    }

    @Test fun `the debug and web demo copies are the same as testdata's`() {
        val maya = File("../testdata/maya/calendar.jsonl").readText()
        assertEquals(maya, File("src/debug/assets/maya_calendar.jsonl").readText())
        assertEquals(maya, File("../web/maya-calendar.jsonl").readText())
    }

    @Test fun `an event is a record with the calendar's day and time and the people it names`() {
        val noted = listOf(PlansAsk.Rec("Plan", "lunch", LocalDate.of(2026, 8, 9), null, false, null, null, listOf("Priya"),
            LocalDate.of(2026, 8, 1), "lunch at Pri's"))
        val dinner = PlansAsk.event(maya().single { it.title == "Dinner with Priya" }, noted)
        assertEquals(PlansAsk.EVENT, dinner.label)
        assertEquals(LocalDate.of(2026, 12, 17), dinner.on)
        assertEquals("19:30", dinner.at)
        assertEquals(listOf("Priya"), dinner.people)
        assertEquals(listOf("Priya's"), dinner.places)
        // A name no record has yet, after "with".
        val call = PlansAsk.event(CalendarEvent("Coffee with Daniel and Rosa", LocalDateTime.of(2026, 12, 20, 10, 0), null, false, null), noted)
        assertEquals(listOf("Daniel", "Rosa"), call.people)
        // All day: no time.
        assertNull(PlansAsk.event(maya().single { it.allDay && it.title.startsWith("Christmas") }, noted).at)
    }

    @Test fun `lines that don't read are left out`() {
        assertEquals(1, PhoneCalendar.parse("# a comment\n{\"title\": \"A\", \"start\": \"2026-12-01T09:00\"}\n{\"title\": 3}\nnot json").size)
    }
}
