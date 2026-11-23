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

    @Test fun rankingOverdueThenSoonThenChangesThenQuiet() {
        val open = listOf(
            BriefRules.Promise(1, "Send the Leeds deck", LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 26), 10, "Tom"),
            BriefRules.Promise(2, "Pay the gas bill", LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 20), 11, null),
            BriefRules.Promise(3, "Return Priya's copy of The Overstory", LocalDate.of(2026, 11, 2), null, 12, "Priya"),
        )
        val changed = listOf(BriefRules.Event(4, "Send the deck by Thursday night", LocalDate.of(2026, 11, 20), 13, "by Sunday night"),
            BriefRules.Event(1, "Promise to send the Leeds deck by Thursday night", LocalDate.of(2026, 11, 20), 10, "Promise to send the Leeds deck by Sunday night"))
        val mum = BriefRules.Person(9, "Mum", listOf(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 8), LocalDate.of(2026, 9, 15), LocalDate.of(2026, 10, 20)))
        val items = BriefRules.build(today, open, changed, emptyList(), listOf(mum))
        assertEquals(listOf("overdue", "week", "changed", "quiet", "open"), items.map { it.kind })
        assertTrue(items[0].reason.contains("2 days ago"))
        assertTrue(items[3].title.contains("Mum"))
        assertEquals("Send the Leeds deck", items[1].title)                       // tidied
        assertTrue(items[1].reason, items[1].reason.contains("was Sunday night"))   // merged, not a second item; only what changed
        // Months-old loose ends are not brought up.
        val stale = BriefRules.build(today, listOf(BriefRules.Promise(5, "Message Tom", LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 4), 14, null)), emptyList(), emptyList(), emptyList())
        assertTrue(stale.isEmpty())
        val twice = BriefRules.build(today, listOf(
            BriefRules.Promise(6, "Visit Mum on the 29th", LocalDate.of(2026, 11, 17), LocalDate.of(2026, 11, 29), 15, "Mum"),
            BriefRules.Promise(7, "Promise to visit on the 29th.", LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 29), 16, null)), emptyList(), emptyList(), emptyList())
        assertEquals(listOf("Visit Mum on the 29th"), twice.map { it.title })
    }
}
