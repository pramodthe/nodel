package app.nodel.plans

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** Maya's own sentences, with the dates read against each note's day. */
class PlanTextTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private fun items(text: String, written: LocalDate) = PlanText.items(text, written).map { it.on to it.at }

    @Test fun aPromiseWithItsDays() {
        val n = PlanText.items("Tom asked for the Leeds deck by Monday — I promised I'd send it Sunday night. Also promised Mum I'd visit on the 29th.", d(2026, 11, 17))
        assertEquals(listOf(d(2026, 11, 23), d(2026, 11, 22), d(2026, 11, 29)), n.map { it.on })
        assertTrue(n.all { it.promise })
    }

    @Test fun aWeekdayWithItsDayOfTheMonthAndATime() {
        assertEquals(listOf(d(2026, 11, 14) to LocalTime.of(11, 0)), items("Proper look round the flat on Saturday 14th at 11.", d(2026, 11, 4)))
        assertEquals(listOf(d(2026, 11, 26) to LocalTime.of(14, 40)), items("Letter from Dr. Okafor's clinic: my November appointment is on 26 November at 2:40pm.", d(2026, 11, 18)))
        assertEquals(listOf(d(2027, 1, 19) to LocalTime.of(10, 40)), items("Next check-up: Tuesday 19 January 2027 at 10:40", d(2026, 11, 20)))
    }

    @Test fun aVoiceNotesSpokenTimes() {
        // As LFM3-Omni's speech recognition writes them: an hour in words, minutes after a dot.
        assertEquals(listOf(d(2026, 12, 12) to LocalTime.of(19, 0)), items("Dinner with Priya on Saturday at seven.", d(2026, 12, 10)))
        assertEquals(listOf(d(2026, 12, 15) to LocalTime.of(10, 30)), items("Dr Okafor moved my appointment to Tuesday the 15th at 10.30.", d(2026, 12, 10)))
        assertEquals(listOf(d(2026, 12, 11) to LocalTime.of(10, 30)), items("The boiler man comes tomorrow at half past ten.", d(2026, 12, 10)))
    }

    @Test fun aVoiceNotesSpokenDates() {
        val voice = "aunt carol rang about mum's sixtieth the lunch is sunday the thirteenth of december at hers in hove everyone's chipping in fifty pounds " +
            "for a spa weekend for mum I need to send carol the money by the thirtieth and get the invitations done this week"
        assertEquals(listOf(d(2026, 12, 13), d(2026, 11, 30), d(2026, 11, 15)), PlanText.items(voice, d(2026, 11, 8)).map { it.on })
    }

    @Test fun pastAndMonthsAndEnds() {
        // "was due on the 14th" written on the 16th is the 14th just gone.
        assertEquals(listOf(d(2026, 11, 14), d(2026, 11, 20)),
            PlanText.items("Halcyon still haven't paid invoice #017 — it was due on the 14th. She says accounts will pay it on Friday.", d(2026, 11, 16)).map { it.on })
        assertEquals(listOf(d(2027, 1, 9), d(2026, 10, 31)),
            PlanText.items("The Kemp Town flat is £1,150 a month, available from 9 January, and she'll hold it for me until the end of October.", d(2026, 10, 15)).map { it.on })
        val jan = PlanText.items("she's moving out of the flat she shared with sam in january and needs somewhere to live", d(2026, 10, 24)).single()
        assertEquals(d(2027, 1, 1), jan.on); assertTrue(jan.month)
        assertEquals(listOf(d(2026, 11, 3), d(2026, 11, 28)),
            PlanText.items("Lent Jonah £60 last Tuesday for his train back to Leeds. He says he'll pay me back on payday, the 28th.", d(2026, 11, 9)).map { it.on })
    }

    @Test fun aPromiseWithoutATime() {
        val p = PlanText.items("Aunt Carol wants to throw Mum a surprise lunch for her 60th at her house in Hove. I said I'd design the invitations.", d(2026, 4, 23))
        assertEquals(1, p.size); assertEquals(null, p.single().on); assertTrue(p.single().promise)
        assertTrue(PlanText.items("Cancelled the gym. £34 a month and I've been twice since January.", d(2026, 5, 19)).none { it.promise })
    }
}
