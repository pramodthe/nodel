package app.nodel.plans

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Short follow-ups to a Plans answer ([PlansFollow]): the whole question they ask. */
class PlansFollowTest {
    private val today = LocalDate.of(2026, 12, 12)
    private fun isDay(w: String) = PlanText.dates(w.lowercase(), today).isNotEmpty()
    private fun rewrite(followUp: String, last: PlansFollow.Asked) = PlansFollow.rewrite(followUp, last, ::isDay)

    private val priya = PlansFollow.Asked("When am I seeing Priya?", listOf("Priya", "Pri"), PlansAsk.Fn.WHEN)
    private val thursday = PlansFollow.Asked("What's on Thursday?", emptyList(), PlansAsk.Fn.ON_DAY)

    @Test fun `someone else, the same question`() {
        assertEquals("When am I seeing Tom?", rewrite("And Tom?", priya))
        assertEquals("When am I seeing Daniel and Rosa?", rewrite("What about Daniel and Rosa?", priya))
        assertEquals("When am I seeing Rosa?", rewrite("and with Rosa", priya))
        assertEquals("When is Tom's birthday?", rewrite("How about Tom?", PlansFollow.Asked("When is Priya's birthday?", listOf("Priya"), PlansAsk.Fn.WHEN)))
    }

    @Test fun `another day after what's on a day`() {
        assertEquals("What's on Friday?", rewrite("What about Friday?", thursday))
        assertEquals("What's on next week?", rewrite("And next week?", thursday))
    }

    @Test fun `not a follow-up`() {
        assertNull(rewrite("When?", priya))
        assertNull(rewrite("And when is the dentist?", priya))
        assertNull(rewrite("Tom", priya))
        assertNull(rewrite("What about Friday?", priya))
        assertNull(rewrite("And Tom?", thursday))
        assertNull(rewrite("And then I went to the shop with the kids after lunch", priya))
    }
}
