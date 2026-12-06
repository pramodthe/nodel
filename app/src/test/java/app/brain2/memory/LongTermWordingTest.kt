package app.brain2.memory

import org.junit.Assert.assertEquals
import org.junit.Test

/** "You" facts read correctly. */
class LongTermWordingTest {
    @Test fun verbsAfterYou() {
        assertEquals("dislike", MemoryGraph.verb("DISLIKES", you = true))
        assertEquals("dislikes", MemoryGraph.verb("DISLIKES", you = false))
        assertEquals("prefer", MemoryGraph.verb("PREFERS", you = true))
        assertEquals("live in", MemoryGraph.verb("RESIDES_AT", you = true))
        assertEquals("have visited", MemoryGraph.verb("HAS_VISITED", you = true))
    }
}
