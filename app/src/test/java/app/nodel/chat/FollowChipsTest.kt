package app.nodel.chat

import app.nodel.maps.Maps
import app.nodel.maps.NearbyRules
import app.nodel.maps.PlacesContext
import app.nodel.plans.PlansAsk
import app.nodel.plans.PlansFollow
import org.junit.Assert.assertEquals
import org.junit.Test

/** The follow-ups offered over Ask's box ([FollowChips]): only ones Nodel answers by rule. */
class FollowChipsTest {
    private fun near(q: String, n: Int) = PlacesContext(
        Maps.Focus("x", 0.0, 0.0, "you", List(n) { Maps.Near("P$it", "cafe", 0.0, 0.0, 10.0 * it, 12.0 * it) }), NearbyRules.parse(q)!!)

    @Test fun `after a near answer`() {
        assertEquals(listOf("Is the first one open?", "How far is the second one?", "What about pharmacies?"), FollowChips.after(near("cafes near me", 4), null))
        assertEquals(listOf("Is the first one open?", "What about cafés?", "And near home?"), FollowChips.after(near("pharmacies near me", 1), null))
    }

    @Test fun `after a Plans answer, and nothing otherwise`() {
        assertEquals(listOf("What did I promise Priya?", "What's coming up?"),
            FollowChips.after(null, PlansFollow.Asked("When am I seeing Priya?", listOf("Priya", "Pri"), PlansAsk.Fn.WHEN)))
        assertEquals(listOf("What about tomorrow?", "What did I promise?"),
            FollowChips.after(null, PlansFollow.Asked("What's on Thursday?", emptyList(), PlansAsk.Fn.ON_DAY)))
        assertEquals(emptyList<String>(), FollowChips.after(null, null))
    }

    @Test fun `nothing once Ask no longer takes the follow-ups`() {
        val later = System.currentTimeMillis() + FollowChips.WINDOW_MS + 60_000
        assertEquals(emptyList<String>(), FollowChips.after(near("cafes near me", 4), null, later))
        assertEquals(emptyList<String>(), FollowChips.after(null, PlansFollow.Asked("When am I seeing Priya?", listOf("Priya"), PlansAsk.Fn.WHEN), later))
    }
}
