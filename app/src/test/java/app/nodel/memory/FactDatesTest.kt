package app.nodel.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** The start a fact's own sentence gives ([FactDates]), on Maya's notes and others like them. */
class FactDatesTest {
    private val written = LocalDate.of(2026, 11, 20)

    @Test fun aStartTheSentenceGives() {
        assertEquals(LocalDate.of(2027, 1, 9), FactDates.start("From 9 January my address will be Flat 2, 14 Marlow Terrace, Brighton.", written))
        assertEquals(LocalDate.of(2027, 3, 3), FactDates.start("Starting 3 March 2027 I'm on the Leeds team.", written))
        assertEquals(LocalDate.of(2027, 1, 1), FactDates.start("As of January my rent goes up.", written))
        assertEquals(LocalDate.of(2026, 12, 1), FactDates.start("from December 1st I work Fridays", written))
        // "Since" looks back.
        assertEquals(LocalDate.of(2026, 5, 12), FactDates.start("I've lived here since 12 May.", written))
    }

    @Test fun noStart() {
        assertNull(FactDates.start("My address is Flat 3, 41 Ditchling Rise, Brighton.", written))
        assertNull(FactDates.start("Took the 9 January train back.", written))
        assertNull(FactDates.start("from 20 November it's official", written))   // the day it was written: nothing to add
    }
}
