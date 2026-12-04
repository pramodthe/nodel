package app.brain2.memory

import io.github.pramodthe.relatememory.memory.Message
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** When the chat saves a turn to memory itself: only when the memory agent hasn't saved this turn's question. */
class RecordTurnTest {
    private val start = 1_796_031_486_693L
    private fun at(ms: Long) = OffsetDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneOffset.UTC)
    private fun msg(role: String, text: String, ms: Long) = Message("id-$ms", role, text, 0, at(ms))

    @Test fun theMemoryAgentSavedThisTurn() {
        val last = listOf(msg("user", "What did I just tell you?", start + 900), msg("assistant", "You told me…", start + 4_000))
        assertTrue(MemoryAgent.alreadySaved(last, "What did I just tell you?", start))
    }

    @Test fun anEarlierTurnAskedTheSameThing() {
        // The same question twice in a row: the copy saved before this turn started is the earlier turn's.
        val last = listOf(msg("user", "What did I just tell you?", start - 60_000), msg("assistant", "You told me…", start - 55_000))
        assertFalse(MemoryAgent.alreadySaved(last, "What did I just tell you?", start))
    }

    @Test fun anotherAgentAnswered() {
        val last = listOf(msg("user", "My favourite ramen place is Ippudo.", start - 60_000), msg("assistant", "Good to know!", start - 55_000))
        assertFalse(MemoryAgent.alreadySaved(last, "On Saturday I went hiking.", start))
        assertFalse(MemoryAgent.alreadySaved(emptyList(), "On Saturday I went hiking.", start))
    }

    @Test fun onlyAUserMessageCounts() {
        assertFalse(MemoryAgent.alreadySaved(listOf(msg("assistant", "Hiking", start + 10)), "Hiking", start))
    }
}
