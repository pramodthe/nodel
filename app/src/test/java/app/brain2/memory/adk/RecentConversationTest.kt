package app.brain2.memory.adk

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The recent conversation window's lines, as relate-memory writes them (Python memory/context.py). */
class RecentConversationTest {
    private val now = ZonedDateTime.of(2026, 11, 30, 19, 40, 0, 0, ZoneId.of("Australia/Sydney"))

    @Test fun aMessageReadsWithItsLocalTimeAndHowLongAgo() {
        // Stored in UTC (08:38Z is 19:38 in Sydney), shown in the phone's zone.
        assertEquals("[2026-11-30 19:38, 2 min ago] user: My sister Anna lives in Melbourne.",
            AdkMemoryAgent.line("user", "My sister Anna lives in Melbourne.", OffsetDateTime.parse("2026-11-30T08:38:00Z"), now))
        assertEquals("[unknown time] assistant: Hi", AdkMemoryAgent.line("assistant", "Hi", null, now))
    }

    @Test fun agoReadsLikeTheLibrary() {
        assertEquals("just now", AdkMemoryAgent.ago(now.minusSeconds(30), now))
        assertEquals("5 min ago", AdkMemoryAgent.ago(now.minusMinutes(5), now))
        assertEquals("1 hour ago", AdkMemoryAgent.ago(now.minusMinutes(90), now))
        assertEquals("3 hours ago", AdkMemoryAgent.ago(now.minusHours(3), now))
        assertEquals("yesterday", AdkMemoryAgent.ago(now.minusHours(30), now))
        assertEquals("12 days ago", AdkMemoryAgent.ago(now.minusDays(12), now))
    }
}
