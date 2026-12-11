package app.nodel.genui

import app.nodel.history.HistoryRules.Mention
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** "On this day" ([OnThisDayRules]) on Maya's notes, as on 11 December 2026. */
class OnThisDayRulesTest {
    private val today = LocalDate.of(2026, 12, 11)
    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)
    private val sleepLog = Mention(d(11, 10), "Went through the sleep log for Dr. Okafor. Averaging about seven hours, no seizures since June.")
    private val keppra = Mention(d(9, 9), "Missed my evening Keppra last night. Fell asleep on the sofa after a late Halcyon call and woke up at 1am, took it then.")
    private val letter = Mention(d(11, 18), "Letter from Dr. Okafor's clinic: my November appointment is on 26 November at 2:40pm.")
    private val notes = listOf(keppra, Mention(d(10, 12), "Coffee with Priya."), sleepLog, letter)

    @Test fun theNearestNoteToEachDayAgo() {
        // A month ago: 11 Nov, nearest the 10th; 3 months: 11 Sep, nearest the 9th; 6 months and a year: none near.
        assertEquals(listOf("A month ago" to sleepLog, "3 months ago" to keppra), OnThisDayRules.pick(notes, today))
        assertEquals(emptyList<Pair<String, Mention>>(), OnThisDayRules.pick(notes, d(8, 1)))
    }

    @Test fun whatCameOfItSince() {
        assertEquals("Since then, Dr Okafor came up once more, on Wed 18 Nov: “Letter from Dr. Okafor's clinic: my November appointment is on 26 November at 2:40pm.”",
            OnThisDayRules.since("Dr Okafor", listOf(letter), listOf("Dr Okafor"), today))
        assertNull(OnThisDayRules.since("Dr Okafor", emptyList(), listOf("Dr Okafor"), today))
    }

    @Test fun theCard() {
        val r = OnThisDayRules.review(today, listOf(Triple("A month ago", sleepLog, "Since then, …")))!!
        assertEquals("otd:2026-12-11", r.key)
        assertEquals("On this day, Fri 11 Dec", r.title)
        assertEquals(listOf("then" to "A month ago, on Tue 10 Nov: “Went through the sleep log for Dr. Okafor. Averaging about seven hours, no seizures since June.”",
            "changed" to "Since then, …"), r.lines.map { it.kind to it.text })
        assertNull(OnThisDayRules.review(today, emptyList()))
    }
}
