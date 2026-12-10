package app.nodel.core.time

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** Times as speech recognition writes them ("at ten", "10.30", "half past six"), read by [DateResolver]. */
class SpokenTimeTest {
    // Thursday 10 December 2026, noon
    private val now = LocalDateTime.of(2026, 12, 10, 12, 0)
    private fun r(p: String) = DateResolver.resolve(p, now)?.at
    private fun tomorrow(h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, 11, h, m)

    @Test fun anHourInWords() = assertEquals(tomorrow(10), r("tomorrow at ten"))

    @Test fun aTimeWithADot() = assertEquals(tomorrow(10, 30), r("tomorrow at 10.30"))

    @Test fun halfPastAndQuarters() {
        assertEquals(tomorrow(10, 30), r("tomorrow at half past ten"))
        assertEquals(tomorrow(8, 45), r("tomorrow at quarter to nine"))
        assertEquals(tomorrow(11, 15), r("tomorrow at a quarter past eleven"))
        // With minutes, a time is read as written, as a typed "6:30" is.
        assertEquals("tomorrow at 6:30", SpokenTime.digits("tomorrow at half past six"))
    }

    @Test fun hourAndMinutesInWords() {
        assertEquals(tomorrow(19, 30), r("tomorrow at seven thirty pm"))
        assertEquals(tomorrow(10, 45), r("tomorrow at ten forty-five"))
    }

    @Test fun aBareHourInWordsIsTheEveningAsInDigits() = assertEquals(tomorrow(18), r("tomorrow at six"))

    @Test fun oClockAndAmPm() {
        assertEquals(tomorrow(11), r("eleven o'clock tomorrow"))
        assertEquals(tomorrow(21), r("tomorrow at nine pm"))
        assertEquals(tomorrow(9), r("tomorrow at 9 a.m."))
        assertEquals(tomorrow(10), r("tomorrow, ten am"))
    }

    @Test fun numbersThatArentTimesStay() {
        assertEquals("in one week", SpokenTime.digits("in one week"))
        assertEquals("at one point she said one of them was £12.50", SpokenTime.digits("at one point she said one of them was £12.50"))
        assertEquals("i ran 5.25 km at 7", SpokenTime.digits("i ran 5.25 km at 7"))
    }
}
