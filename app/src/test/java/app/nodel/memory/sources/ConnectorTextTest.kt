package app.nodel.memory.sources

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** How calendar events and contacts read to memory: one line each, as the user wrote it. */
class ConnectorTextTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, tokyo).toInstant().toEpochMilli()

    @Test fun eventsReadAsOneLine() {
        assertEquals("Calendar: Dinner with Anna at Gion, Friday 4 December 2026, 19:00–21:00.",
            CalendarConnector.text("Dinner with Anna", "Gion", at(2026, 12, 4, 19, 0), at(2026, 12, 4, 21, 0), false, tokyo))
        assertEquals("Calendar: Flight to Lisbon, Friday 4 December 2026, 22:00 until Saturday 5 December 2026 06:30.",
            CalendarConnector.text("Flight to Lisbon.", null, at(2026, 12, 4, 22, 0), at(2026, 12, 5, 6, 30), false, tokyo))
        assertEquals("Calendar: Call Ken, Friday 4 December 2026, 09:00.",
            CalendarConnector.text("Call Ken", null, at(2026, 12, 4, 9, 0), at(2026, 12, 4, 9, 0), false, tokyo))
        // All-day events are stored at midnight UTC: the day must not slip to the day before in Tokyo or New York.
        val day = ZonedDateTime.of(2026, 12, 4, 0, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals("Calendar: Anna's birthday, Friday 4 December 2026 (all day).",
            CalendarConnector.text("Anna's birthday", null, day, day + 86_400_000, true, ZoneId.of("America/New_York")))
    }

    @Test fun contactsKeepNameWorkAndBirthdayOnly() {
        assertEquals("Contact (starred): Anna Silva. Also called Ana. Works at Studio Lisboa as Architect. Birthday: 12 March 1990.",
            ContactsConnector.text("Anna Silva", listOf("Ana"), "Studio Lisboa", "Architect", "1990-03-12"))
        assertEquals("Contact (starred): Ken. Birthday: 3 July.", ContactsConnector.text("Ken", listOf("ken"), null, null, "--07-03"))
        assertEquals("Contact (starred): Dr. Okafor. Works at Lewes Clinic.", ContactsConnector.text("Dr. Okafor", emptyList(), "Lewes Clinic", null, null))
    }

    @Test fun `holiday calendars are not learned from`() {
        org.junit.Assert.assertTrue(CalendarConnector.holidays("en.indian#holiday@group.v.calendar.google.com", "Holidays in India"))
        org.junit.Assert.assertTrue(CalendarConnector.holidays(null, "Public holidays"))
        org.junit.Assert.assertFalse(CalendarConnector.holidays("someone@gmail.com", "someone@gmail.com"))
        org.junit.Assert.assertFalse(CalendarConnector.holidays(null, "Work"))
    }
}
