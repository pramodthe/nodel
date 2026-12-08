package app.nodel.plans

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** What each of Maya's plans and promises is, from her own words, and who a promise was made to. */
class PlanWordsTest {
    private fun whats(text: String, written: LocalDate) = PlanText.items(text, written).map { PlanWords.what(it, text) }

    @Test fun whatAPromiseIsWithItsItResolved() {
        assertEquals(listOf("Tom asked for the Leeds deck", "send the Leeds deck", "visit"),
            whats("Tom asked for the Leeds deck by Monday — I promised I'd send it Sunday night. Also promised Mum I'd visit on the 29th.", LocalDate.of(2026, 11, 17)))
        assertEquals(listOf("design the invitations"),
            whats("Aunt Carol wants to throw Mum a surprise lunch for her 60th at her house in Hove. I said I'd design the invitations.", LocalDate.of(2026, 4, 23)))
        assertEquals(listOf("finish the Overstory before her book club"),
            whats("She lent me her copy of The Overstory and made me promise to finish it before her book club in October.", LocalDate.of(2026, 8, 9)))
    }

    @Test fun whatAPlanIs() {
        assertEquals(listOf("Proper look round the flat"), whats("Proper look round the flat on Saturday 14th at 11.", LocalDate.of(2026, 11, 4)))
        assertEquals(listOf("the Leeds studio opening"), whats("Tom says the Leeds studio opening is confirmed for the 25th.", LocalDate.of(2026, 11, 13)))
        assertEquals(listOf("Next check-up"), whats("Next check-up: Tuesday 19 January 2027 at 10:40", LocalDate.of(2026, 11, 20)))
        assertEquals(listOf("Next review with Dr A"), whats("Next review: 12 March 2027 at 10:30 with Dr A.", LocalDate.of(2026, 11, 18)))
        val voice = "aunt carol rang about mum's sixtieth the lunch is sunday the thirteenth of december at hers in hove everyone's chipping in fifty pounds " +
            "for a spa weekend for mum I need to send carol the money by the thirtieth and get the invitations done this week"
        assertEquals(listOf("mum's sixtieth the lunch", "send carol the money", "get the invitations done"), whats(voice, LocalDate.of(2026, 11, 8)))
    }

    @Test fun whoAPromiseWasMadeTo() {
        assertEquals("Mum", PlanWords.promisedTo("Also promised Mum I'd visit on the 29th.", listOf("Mum")))
        assertEquals("Tom", PlanWords.promisedTo("anyway I told tom I'd give him an answer next week", listOf("Tom", "Mum")))
        assertEquals(null, PlanWords.promisedTo("I said I'd design the invitations.", listOf("Aunt Carol", "Mum")))
        // An earlier "tell" that isn't followed by a person doesn't count.
        assertEquals("Tom", PlanWords.promisedTo("then said do whatever makes you happy love but I could tell she was upset anyway I told tom I'd give him an answer next week", listOf("Mum", "Tom")))
    }
}
