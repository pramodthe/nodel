package app.nodel.maps

import app.nodel.maps.NearbyRules.Ask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Places near" questions ([NearbyRules]): which kinds, near what, and whether only the nearest is wanted. */
class NearbyRulesTest {
    private fun kinds(q: String) = NearbyRules.parse(q)?.kinds

    @Test fun `near me and nearby are the user's own position`() {
        assertEquals(Ask(listOf("restaurant"), "restaurants", null, false), NearbyRules.parse("restaurants near me"))
        assertEquals(Ask(listOf("supermarket", "convenience"), "food shops", null, false), NearbyRules.parse("Find a supermarket nearby"))
        assertEquals(Ask(listOf("pub"), "pubs", null, false), NearbyRules.parse("Pubs around here"))
        assertEquals(Ask(listOf("cafe"), "cafés", null, true), NearbyRules.parse("Where's the nearest café?"))
    }

    @Test fun `near a place names it as written`() {
        assertEquals(Ask(listOf("pharmacy", "chemist"), "pharmacies", "my dentist", false), NearbyRules.parse("Is there a pharmacy near my dentist?"))
        assertEquals(Ask(listOf("cafe"), "cafés", "boots", false), NearbyRules.parse("Show me coffee shops close to Boots"))
        assertEquals(Ask(emptyList(), "places", "home", false), NearbyRules.parse("What's near home?"))
        assertEquals(listOf("doctors"), kinds("Any GP surgeries near my new flat?"))
    }

    @Test fun `other questions aren't near questions`() {
        assertNull(NearbyRules.parse("How far is Boots?"))
        assertNull(NearbyRules.parse("restaurants"))
        assertNull(NearbyRules.parse("Is Rosa near Priya in my notes?"))
        assertNull(NearbyRules.parse("When did I meet Daniel?"))
    }

    @Test fun `the reply lists them nearest walk first, or names the nearest`() {
        val places = listOf(Maps.Near("Costa", "cafe", 0.0, 0.0, 100.0, 120.0), Maps.Near("Joliffes", "cafe", 0.0, 0.0, 250.0, 300.0))
        val list = NearbyRules.reply(NearbyRules.parse("cafés near me")!!, "you", places)
        assertEquals("Cafés near you, from your map on this phone, nearest walk first:\n1. Costa, 120 m walk (2 minutes)\n" +
            "2. Joliffes, 300 m walk (4 minutes)\nThey're on your map too: You → Map.", list)
        assertEquals("The nearest café to you is Costa, a 120 m walk (2 minutes). Then Joliffes, 300 m. They're on your map: You → Map.",
            NearbyRules.reply(NearbyRules.parse("Where's the nearest café?")!!, "you", places))
        assertEquals("Your map has no pubs within 1.5 km of home.", NearbyRules.reply(NearbyRules.parse("pubs near home")!!, "home", emptyList()))
    }
}
