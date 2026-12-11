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

    // Maya's documents as Nodel read them, kept twice on the reference phone.
    private val argos = "ARGOS\nBrighton Churchill Square\nKettle 1.7L stainless £32.00\nTOTAL £32.00\nVISA CONTACTLESS ***4417\n" +
        "22/11/2026 14:08\n\n📷 Receipt for a kettle from Argos — £32.00, 2026-11-22."
    private val waitrose = "WAITROSE & PARTNERS\nWestern Road, Hove\nSourdough loaf | £2.80\nOat milk | £1.90\nTOTAL | £10.75\n" +
        "VISA ****4417\n17/10/2026\n\n📷 Receipt from WAITROSE & PARTNERS — £10.75, 2026-10-17."
    private val ticket = "SOUTHERN e-ticket\nBrighton → London Victoria\nOff-Peak Return · Adult\nValid on 15 December 2026\n" +
        "Departure: Tuesday 15 December 2026 08:12\nPrice £18.40"

    @Test fun aDocumentKeptTwiceIsTheSameWordsAndNumbers() {
        // How the reading caught a mark, and the line Nodel wrote itself, don't count.
        assertTrue(TidyRules.sameDocument(argos, argos.replace("***4417", "****4417").replace("for a kettle from Argos", "from ARGOS")))
        assertTrue(TidyRules.sameDocument(waitrose, waitrose.replace("Receipt from", "Receipt for a grocery list from")))
        // Where a reading broke the lines doesn't count either: the drawn letter wraps a sentence its PDF keeps whole.
        assertTrue(TidyRules.sameDocument("If you have a seizure lasting more than five minutes,\ncall 999.\nYours sincerely,",
            "If you have a seizure lasting more than five minutes, call 999.\nYours sincerely,"))
        // Another day's ticket, or another version of a letter, is another document.
        assertFalse(TidyRules.sameDocument(ticket, ticket.replace("15 December", "27 November").replace("Tuesday 27 November 2026 08:12", "Friday 27 November 2026 08:12")))
        assertFalse(TidyRules.sameDocument("Next review: 20 March 2027 at 10:30 with Dr A. Okafor, Fernhill Neurology Clinic",
            "Next review: 12 March 2027 at 10:30 with Dr A. Okafor, Fernhill Neurology Clinic"))
        // Two nearly blank pages aren't a copy.
        assertFalse(TidyRules.sameDocument("Page 1", "Page 1"))
    }

    @Test fun theCopiesCardSaysWhatWentToTheTrash() {
        val c = listOf(TidyRules.Copy(155, "Lighthouse Home Store receipt", "2026-12-10", 114, "2026-11-14"),
            TidyRules.Copy(153, "Boots prescription label", "2026-12-10", 118, "2026-11-20"))
        val i = BriefRules.copies("2026-12-11", c)
        assertEquals("copies:2026-12-11", i.key)
        assertEquals("You kept 2 documents twice", i.title)
        assertEquals("The later copies are in the trash (Lighthouse Home Store receipt, Boots prescription label), so nothing is " +
            "counted twice. Each said the same, word for word, as the one you kept.", i.reason)
        assertEquals("Put back", i.action)
        assertEquals("restore:155,153", i.act)
        assertEquals("Fri 11 Dec: 2 documents kept twice, the copies moved to the trash (Lighthouse Home Store receipt, Boots prescription label).",
            TidyRules.line(TidyRules.Run("2026-12-11", false, emptyList(), 0, copies = c.map { it.title })))
    }
}
