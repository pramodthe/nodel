package app.nodel.maps

import app.nodel.maps.NearbyFollowRules.Ask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Follow-ups about the places just listed ([NearbyFollowRules]): which place, and what about it. */
class NearbyFollowRulesTest {
    private val cafes = NearbyRules.parse("cafes near me")!!
    private val names = listOf("The Blue Man", "The Botanist Coffee", "Costa Coffee", "Small Batch")
    private fun parse(q: String) = NearbyFollowRules.parse(q, names, cafes)

    @Test fun `a place by its number, its name, or it and that for the nearest`() {
        assertEquals(Ask.Far(1, null), parse("How far is the second one?"))
        assertEquals(Ask.Far(0, "home"), parse("Is that near home?"))
        assertEquals(Ask.Far(0, null), parse("How far is it?"))
        assertEquals(Ask.Far(3, null), parse("how far is the last one"))
        assertEquals(Ask.Far(2, null), parse("How long a walk is number 3?"))
        assertEquals(Ask.Far(1, "my dentist"), parse("How far is the Botanist from my dentist?"))
        assertEquals(Ask.Far(1, "home"), parse("How far is the second one from home?"))
        assertEquals(Ask.About(1), parse("What's the second one?"))
    }

    @Test fun `directions, and whether it's open`() {
        assertEquals(Ask.Directions(0), parse("directions to the first one"))
        assertEquals(Ask.Directions(0), parse("Take me there"))
        assertEquals(Ask.Directions(2), parse("Show me Costa Coffee on the map"))
        assertEquals(Ask.Open(0), parse("Is it open now?"))
        assertEquals(Ask.Open(1), parse("When does the second one close?"))
    }

    @Test fun `the same question for another kind of place or another spot`() {
        assertEquals(Ask.Again(NearbyRules.Ask(listOf("pharmacy", "chemist"), "pharmacies", null, false)), parse("What about pharmacies?"))
        assertEquals(Ask.Again(NearbyRules.Ask(listOf("pub"), "pubs", null, false)), parse("Any pubs?"))
        assertEquals(Ask.Again(cafes.copy(anchor = "home")), parse("And near home?"))
        assertEquals(Ask.Again(NearbyRules.Ask(listOf("restaurant"), "restaurants", "my dentist", false)), parse("what about restaurants near my dentist"))
    }

    @Test fun `questions of their own and statements aren't follow-ups`() {
        assertNull(parse("Is there a pharmacy near me?"))
        assertNull(parse("How far is it to Boots?"))
        assertNull(parse("How far is my dentist from home?"))
        assertNull(parse("I'll walk there later"))
        assertNull(parse("Remind me to go there first thing tomorrow"))
        assertNull(parse("When did I meet Daniel?"))
        assertNull(parse("Thanks"))
        assertNull(parse("What's the weather there?"))
    }

    @Test fun `replies say how far from where the list was asked about`() {
        val p = Maps.Near("The Botanist Coffee", "cafe", 0.0, 0.0, 60.0, 70.0)
        assertEquals("The Botanist Coffee is a 70 m walk (a minute) from where you are.", NearbyFollowRules.far(p, "you"))
        assertEquals("The Botanist Coffee is a café, a 70 m walk (a minute) from home. It's on your map: You → Map.", NearbyFollowRules.about(p, "home"))
        assertEquals("The list had 4 places, so there's no sixth one.", NearbyFollowRules.missing(5, 4))
    }
}
