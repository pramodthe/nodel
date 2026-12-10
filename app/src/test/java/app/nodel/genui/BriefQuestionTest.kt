package app.nodel.genui

import app.nodel.agent.loop.Loop
import app.nodel.agent.loop.LoopRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Which check-in question Home shows ([BriefRules.question]): the one due today that has waited longest, or none. */
class BriefQuestionTest {
    private val today = LocalDate.of(2026, 11, 24)
    private fun ask(key: String, askOn: LocalDate, asks: Int = 0, answer: String? = null, answeredOn: LocalDate? = null) =
        LoopRules.Ask(key, "Did you $key?", "I promised I'd $key.", askOn.minusDays(7), askOn, asks, answer, answeredOn?.atTime(20, 0)) to 37L

    @Test fun theOneWaitingLongestIsShown() {
        val i = BriefRules.question(listOf(ask("send the deck", today), ask("visit Mum", today.minusDays(2)), ask("book the table", today.plusDays(1))), today)!!
        assertEquals("question:visit Mum", i.key)
        assertEquals("question", i.kind)
        assertEquals("Did you visit Mum?", i.title)
        assertEquals("You wrote on Sun 15 Nov: “I promised I'd visit Mum.”", i.reason)
        assertEquals(37L, i.noteId)
        assertEquals(0, i.rank)
    }

    @Test fun noneWhenNothingIsDue() {
        assertNull("not its day yet", BriefRules.question(listOf(ask("book the table", today.plusDays(1))), today))
        assertNull("answered", BriefRules.question(listOf(ask("send the deck", today.minusDays(1), 1, Loop.KEPT, today)), today))
        assertNull("dropped", BriefRules.question(listOf(ask("send the deck", today.minusDays(1), 1, Loop.DROPPED, today)), today))
        assertNull("21 days late", BriefRules.question(listOf(ask("send the deck", today.minusDays(22))), today))
        assertNull("asked, waiting for an answer", BriefRules.question(listOf(ask("send the deck", today.minusDays(1), 1)), today))
    }

    @Test fun notYetComesBackThreeDaysLater() {
        val notYet = ask("send the deck", today.minusDays(5), 1, Loop.NOT_YET, today.minusDays(2))
        assertNull(BriefRules.question(listOf(notYet), today))
        assertEquals("question:send the deck", BriefRules.question(listOf(notYet), today.plusDays(1))?.key)
    }
}
