package app.nodel.maps

import app.nodel.maps.WalkRules.Ask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Walking questions ([WalkRules]): which are, where to and from, and the reply's words. */
class WalkRulesTest {
    @Test fun `distance questions name where to and where from`() {
        assertEquals(Ask("my dentist", "home"), WalkRules.parse("How far is my dentist from home?"))
        assertEquals(Ask("Boots", null), WalkRules.parse("How far is Boots?"))
        assertEquals(Ask("Boots", "Waitrose"), WalkRules.parse("How far is it from Waitrose to Boots?"))
        assertEquals(Ask("Preston Park Surgery", null), WalkRules.parse("How long does it take to walk to Preston Park Surgery?"))
        assertEquals(Ask("the dentist", "home"), WalkRules.parse("How long is the walk to the dentist from home?"))
        assertEquals(Ask("Boots", null), WalkRules.parse("What's the walking distance to Boots?"))
        assertEquals(Ask("my GP", "Waitrose"), WalkRules.parse("Can I walk to my GP from Waitrose?"))
        assertEquals(Ask("Boots", null), WalkRules.parse("Is Boots within walking distance?"))
    }

    @Test fun `other questions aren't walking questions`() {
        assertNull(WalkRules.parse("How far did I walk today?"))
        assertNull(WalkRules.parse("How long was the timer for the eggs?"))
        assertNull(WalkRules.parse("How far is it?"))
        assertNull(WalkRules.parse("When did I meet Daniel?"))
    }

    @Test fun `the reply gives the walk, the time and the straight line`() {
        assertEquals("Seafront Dental Practice is a 2.1 km walk from home along your map's streets, about 26 minutes (1.7 km in a straight line).",
            WalkRules.reply("Seafront Dental Practice", "home", 2080.0, 1690.0))
        assertEquals("I couldn't find a way on foot from home to Boots on your map. They're 950 m apart in a straight line.",
            WalkRules.reply("Boots", "home", null, 951.0))
        assertEquals("1 hour 5 minutes", WalkRules.minutes(5200.0))
    }
}
