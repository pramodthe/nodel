package app.nodel.core.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Days counted from the phone's calendar (bench/results/agent/day-count.md); today is Thursday 10 December 2026. */
class DayCountTest {
    private val today = LocalDate.of(2026, 12, 10)
    private fun a(q: String) = DayCount.answer(q, today)

    @Test fun daysUntil() {
        assertEquals("There are 15 days until Christmas Day, Friday 25 December.", a("How many days until Christmas?"))
        assertEquals("There are 22 days until New Year's Day, Friday 1 January 2027.", a("How many days until New Year?"))
        assertEquals("There are 14 days until Christmas Eve, Thursday 24 December.", a("How many days are left until Christmas Eve?"))
        assertEquals("There are 325 days until Halloween, Sunday 31 October 2027.", a("How long until Halloween?"))
        assertEquals("There are 66 days until Valentine's Day, Sunday 14 February 2027.", a("How long is it until Valentine's Day?"))
        assertEquals("There are 66 days until Sunday 14 February 2027.", a("How many days until 14 February?"))
        assertEquals("There are 81 days until Monday 1 March 2027.", a("How many days until the 1st of March?"))
        assertEquals("There are 97 days until Wednesday 17 March 2027.", a("How many days until March 17th?"))
        assertEquals("There are 16 days until Boxing Day, Saturday 26 December.", a("How many days until Boxing Day?"))
        assertEquals("There are 21 days until New Year's Eve, Thursday 31 December.", a("How many days till New Year's Eve?"))
        assertEquals("There are 2 weeks and 1 day until Christmas Day, Friday 25 December.", a("How many weeks until Christmas?"))
        assertEquals("There are 3 weeks and 1 day until New Year's Day, Friday 1 January 2027.", a("How many weeks until New Year?"))
        assertEquals("There are 112 days until Thursday 1 April 2027.", a("How many days until 1 April?"))
        assertEquals("That is tomorrow, Friday 11 December.", a("How many days until tomorrow?"))
    }

    @Test fun daysSince() {
        assertEquals("New Year's Day, Thursday 1 January, was 343 days ago.", a("How many days since New Year's Day?"))
        assertEquals("Halloween, Saturday 31 October, was 40 days ago.", a("How many days has it been since Halloween?"))
    }

    @Test fun whichDay() {
        assertEquals("Christmas Day is Friday 25 December.", a("What day of the week is Christmas this year?"))
        assertEquals("Christmas Day is Friday 25 December.", a("What day does Christmas fall on this year?"))
        assertEquals("New Year's Eve is Thursday 31 December.", a("What day is New Year's Eve?"))
        assertEquals("Boxing Day is Saturday 26 December.", a("What day is Boxing Day?"))
        assertEquals("Easter Sunday is Sunday 28 March 2027.", a("When is Easter next year?"))
        assertEquals("Easter Sunday is Sunday 28 March 2027.", a("When is Easter?"))
        assertEquals("Tomorrow is Friday 11 December.", a("What's the date tomorrow?"))
        assertEquals("Tomorrow is Friday 11 December.", a("What's tomorrow's date?"))
        assertEquals("Yesterday was Wednesday 9 December.", a("What day was yesterday?"))
        assertEquals("Yesterday was Wednesday 9 December.", a("What was the date yesterday?"))
        assertEquals("Next Friday is Friday 11 December.", a("What's the date next Friday?"))
        assertEquals("This Saturday is Saturday 12 December.", a("What's the date this Saturday?"))
        assertEquals("25 December is a Friday.", a("What day of the week is 25 December?"))
        assertEquals("1 January 2027 is a Friday.", a("What day of the week is the 1st of January?"))
    }

    @Test fun whatIsTheUsersOwnIsLeftAlone() {
        listOf("How many days until my birthday?", "When is Mum's 60th lunch?", "How many days until my dentist appointment?",
            "What day is book club?", "When is Gemma's birthday?", "How long until my passport expires?",
            "What day did I go to the gym?", "When is the next full moon?", "What day is it?", "What time is it in Tokyo?")
            .forEach { assertFalse(it, DayCount.asks(it)); assertNull(it, a(it)) }
    }

    @Test fun theClockAnswersThemAndTheRouterSendsThemToIt() {
        assertTrue(WorldClock.asks("How many days until Christmas?"))
        assertEquals("There are 15 days until Christmas Day, Friday 25 December.",
            WorldClock.answer("How many days until Christmas?", today.atTime(9, 0).atZone(java.time.ZoneId.of("Europe/London")))?.text)
        assertFalse(WorldClock.asks("How many days until my birthday?"))
    }

    @Test fun easterSunday() {
        assertEquals(LocalDate.of(2024, 3, 31), DayCount.easter(2024))
        assertEquals(LocalDate.of(2025, 4, 20), DayCount.easter(2025))
        assertEquals(LocalDate.of(2026, 4, 5), DayCount.easter(2026))
        assertEquals(LocalDate.of(2027, 3, 28), DayCount.easter(2027))
    }
}
