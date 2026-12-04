package app.brain2.core.time

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DateResolverTest {
    // Sunday 22 Nov 2026, 10:30
    private val now = LocalDateTime.of(2026, 11, 22, 10, 30)
    private fun r(p: String) = DateResolver.resolve(p, now)?.at

    @Test fun weekdayWithBareHourMeansEvening() = assertEquals(LocalDateTime.of(2026, 11, 26, 18, 0), r("Thursday at 6"))
    @Test fun explicitAmPm() = assertEquals(LocalDateTime.of(2026, 11, 27, 9, 30), r("friday 9:30am"))
    /** "7am" (no space) is the morning; it used to be read as a bare 7 → 7 pm. */
    @Test fun amWithoutASpace() = assertEquals(LocalDateTime.of(2026, 11, 27, 7, 0), r("Friday at 7am"))
    @Test fun pmWithoutASpace() = assertEquals(LocalDateTime.of(2026, 11, 27, 19, 0), r("Friday at 7pm"))
    @Test fun tomorrowDefaultsToNine() = assertEquals(LocalDateTime.of(2026, 11, 23, 9, 0), r("tomorrow"))
    @Test fun tonight() = assertEquals(LocalDateTime.of(2026, 11, 22, 19, 0), r("tonight"))
    @Test fun dayMonth() = assertEquals(LocalDateTime.of(2026, 11, 29, 9, 0), r("on 29 November"))
    @Test fun monthDayOrdinal() = assertEquals(LocalDateTime.of(2026, 12, 3, 14, 0), r("December 3rd at 2pm"))
    @Test fun ordinalOnlyThisMonth() = assertEquals(LocalDateTime.of(2026, 11, 29, 9, 0), r("on the 29th"))
    @Test fun ordinalPassedRollsToNextMonth() = assertEquals(LocalDateTime.of(2026, 12, 5, 9, 0), r("the 5th"))
    @Test fun pastMonthDayRollsToNextYear() = assertEquals(LocalDateTime.of(2027, 3, 1, 9, 0), r("1 March"))
    @Test fun sameWeekdayLaterTodayIsToday() = assertEquals(LocalDateTime.of(2026, 11, 22, 18, 0), r("Sunday at 6"))
    @Test fun timeOnlyAlreadyPassedIsTomorrow() = assertEquals(LocalDateTime.of(2026, 11, 23, 8, 0), r("at 8am"))
    @Test fun inDays() = assertEquals(LocalDateTime.of(2026, 11, 25, 9, 0), r("in 3 days"))
    @Test fun bareOrdinal() = assertEquals(LocalDateTime.of(2026, 11, 29, 9, 0), r("29th"))
    @Test fun printedDates() {
        assertEquals("2026-10-30", DateResolver.normalizeDate("30/10/2026"))
        assertEquals("2026-10-12", DateResolver.normalizeDate("12-10-2026 11:48"))
        assertEquals("2026-11-15", DateResolver.normalizeDate("15.11.2026"))
        assertEquals("2026-08-14", DateResolver.normalizeDate("14 Aug 2026"))
        assertEquals("2026-11-03", DateResolver.normalizeDate("2026-11-03"))
        assertNull(DateResolver.normalizeDate("yesterday"))
    }
    @Test fun noDate() = assertNull(r("call Daniel"))
}
