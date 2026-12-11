package app.nodel.memory

import app.nodel.genui.BriefRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** When the memory tidy runs ([TidyRules]), what its log says, and Home's "Still true?" for what it doubts. */
class TidyRulesTest {
    private val today = LocalDate.of(2026, 12, 11)

    @Test fun onceADayWhenNothingIsLeftToLearnAndLiveIsOff() {
        assertTrue(TidyRules.due(null, today, pending = 0, live = false))
        assertTrue(TidyRules.due(today.minusDays(1), today, pending = 0, live = false))
        assertFalse(TidyRules.due(today, today, pending = 0, live = false))           // already today
        assertFalse(TidyRules.due(today.minusDays(1), today, pending = 3, live = false)) // still learning
        assertFalse(TidyRules.due(today.minusDays(1), today, pending = 0, live = true))  // Live on
    }

    @Test fun memoryIsCopiedOnceAWeek() {
        assertTrue(TidyRules.backupDue(null, today))
        assertFalse(TidyRules.backupDue(today.minusDays(6), today))
        assertTrue(TidyRules.backupDue(today.minusDays(7), today))
    }

    @Test fun theLogSaysWhatEachRunDid() {
        assertEquals("Fri 11 Dec: memory backed up; 1 leftover name removed (gig); 1 fact to check on Home.",
            TidyRules.line(TidyRules.Run("2026-12-11", backup = true, leftovers = listOf("gig"), doubts = 1)))
        assertEquals("Fri 11 Dec (test, nothing changed): 5 leftover names to remove (a, b, c and 2 more).",
            TidyRules.line(TidyRules.Run("2026-12-11", backup = false, leftovers = listOf("a", "b", "c", "d", "e"), doubts = 0, dry = true)))
        assertEquals("Fri 11 Dec: nothing to tidy.", TidyRules.line(TidyRules.Run("2026-12-11", false, emptyList(), 0)))
    }

    @Test fun stillTrueAsksAboutTheFactWithTheNoteItCameFrom() {
        val i = BriefRules.still("f1", "you use Levetiracetam tablets", 118, LocalDate.of(2026, 11, 20),
            "BOOTS PHARMACY | North Street, Brighton PRESCRIPTION — dispensed 20/11/2026 | Patient: Maya Hart | Levetiracetam 500 mg tablets")
        assertEquals("still:f1", i.key)
        assertEquals("still", i.kind)
        assertEquals("Still true: you use Levetiracetam tablets?", i.title)
        assertEquals("Memory learned it from your note of Fri 20 Nov, whose words don't quite say it: " +
            "“BOOTS PHARMACY | North Street, Brighton PRESCRIPTION — dispensed 20/11/2026 | Patient:…”", i.reason)
        assertEquals(118L, i.noteId)
        assertEquals(1, i.rank)
    }
}
