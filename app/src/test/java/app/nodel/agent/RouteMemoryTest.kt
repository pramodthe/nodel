package app.nodel.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteMemoryTest {
    // Pairs that need different routes but read alike (scored 0.51–0.97 by LFM2.5-Embedding): never the same shape.
    @Test fun lookAlikesThatNeedAnotherRouteHaveAnotherShape() {
        listOf(
            "how long do I boil an egg" to "how long did I boil the egg",
            "what's the capital of Peru" to "what's my sister's name",
            "remind me to call Daniel" to "did I call Daniel",
            "what time is it in Tokyo" to "what time is my flight to Tokyo",
            "play some jazz" to "what jazz did Priya recommend",
            "log 2 eggs and toast" to "how many eggs did I have",
            "who wrote Pride and Prejudice" to "who lent me Pride and Prejudice",
            "translate good morning into Spanish" to "what did Maria say in Spanish",
            "what was the name of that ramen place" to "what's a good ramen place in Brighton",
            "where did I put the spare key" to "where can I get a spare key cut",
        ).forEach { (a, b) -> assertFalse("$a / $b", RouteMemory.sameShape(a, b)) }
    }

    @Test fun rewordingsThatNeedTheSameRouteMostlyKeepTheirShape() {
        listOf(
            "what was the name of that ramen place" to "what's that ramen place called again",
            "what was the name of that ramen place" to "what was the sushi place called",
            "turn off the light" to "switch the light off",
            "how long do I boil an egg" to "how long should I boil eggs",
            "I lent Jonah 60 pounds" to "I lent Sam 20 pounds",
            "what did Priya say about the flat" to "what did Priya tell me about the flat",
            "Tomma flight" to "Tom a flight",
            "who recommended the hotel" to "which hotel did Priya recommend",
        ).forEach { (a, b) -> assertTrue("$a / $b", RouteMemory.sameShape(a, b)) }
        // Missed on purpose (a precedent is skipped, never misapplied): "where's" isn't about the user, "parked" alone is.
        assertFalse(RouteMemory.sameShape("where did I put the spare key", "where's the spare key"))
    }

    @Test fun aRouteIsStoredAsItsOutcomeAndReadBack() {
        val asked = RouteMemory.Route(Intent.MEMORY, asked = true)
        assertEquals("memory-asked", RouteMemory.outcome(asked))
        assertEquals(asked, RouteMemory.route("memory-asked"))
        assertEquals(RouteMemory.Route(Intent.GENERAL), RouteMemory.route("general"))
        assertNull(RouteMemory.route("weather"))
    }
}
