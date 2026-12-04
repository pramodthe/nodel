package app.brain2.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Diet choices reach the cloud while medicines in the same category don't, and "You" facts read correctly. */
class LongTermWordingTest {
    private val guard = HealthGuard.WORDS_ONLY

    @Test fun aChosenDietIsBrain2() {
        listOf("- [diet_health] is vegetarian, since 2026-11-30", "- [diet_health] doesn't eat pork, since 2026-11-30", "- [food] likes apples")
            .forEach { assertEquals(it, it, guard.strip(it)) }
    }

    @Test fun healthInTheSameCategoryStaysOut() {
        listOf("- [diet_health] takes Keppra in the evening", "- [diet_health] is allergic to peanuts", "- [medical] sees a physio on Fridays")
            .forEach { assertTrue(it, guard.strip(it).isBlank()) }
    }

    @Test fun verbsAfterYou() {
        assertEquals("dislike", MemoryGraph.verb("DISLIKES", you = true))
        assertEquals("dislikes", MemoryGraph.verb("DISLIKES", you = false))
        assertEquals("prefer", MemoryGraph.verb("PREFERS", you = true))
        assertEquals("live in", MemoryGraph.verb("RESIDES_AT", you = true))
        assertEquals("have visited", MemoryGraph.verb("HAS_VISITED", you = true))
    }
}
