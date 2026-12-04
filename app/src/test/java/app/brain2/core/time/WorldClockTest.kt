package app.brain2.core.time

import app.brain2.agent.Intent
import app.brain2.agent.RouterRules
import app.brain2.agent.general.WebText
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone's clock answers time and date questions, here or anywhere, with no model and nothing sent. */
class WorldClockTest {
    // Wednesday 25 November 2026, 10:19 pm in Sydney (AEDT, UTC+11).
    private val now = ZonedDateTime.of(2026, 11, 25, 22, 19, 0, 0, ZoneId.of("Australia/Sydney"))

    @Test fun timeInACity() {
        assertEquals("It's 3:19 am in San Francisco (today, Wednesday 25 November). That's 19 hours behind you.",
            WorldClock.answer("What is time in San Francisco now", now)!!.text)
        assertEquals("It's 8:19 pm in Tokyo (today, Wednesday 25 November). That's 2 hours behind you.", WorldClock.answer("what time is it in Tokyo?", now)!!.text)
        assertEquals("It's 11:19 am in London (today, Wednesday 25 November). That's 11 hours behind you.", WorldClock.answer("Time in London", now)!!.text)
    }

    @Test fun halfAndQuarterHourZonesAndOtherDays() {
        assertEquals("It's 5:04 pm in Kathmandu (today, Wednesday 25 November). That's 5 hours and 15 minutes behind you.",
            WorldClock.answer("What's the time in Nepal right now?", now)!!.text)
        val late = now.withHour(23).withMinute(30)
        assertEquals("It's 1:30 am in Auckland (Thursday 26 November). That's 2 hours ahead of you.", WorldClock.answer("current time in Auckland", late)!!.text)
    }

    @Test fun zonesThePhoneKnowsByCityName() {
        assertEquals(ZoneId.of("America/Winnipeg"), WorldClock.zoneFor("Winnipeg")!!.second)
        assertEquals(ZoneId.of("Asia/Kolkata"), WorldClock.zoneFor("Bengaluru")!!.second)
    }

    @Test fun localTimeAndDate() {
        assertEquals("It's 10:19 pm on Wednesday 25 November.", WorldClock.answer("What time is it?", now)!!.text)
        assertEquals("It's 22:19 on Wednesday 25 November.", WorldClock.answer("what's the time", now, h24 = true)!!.text)
        assertEquals("Today is Wednesday 25 November 2026.", WorldClock.answer("What day is it today?", now)!!.text)
        assertEquals("Today is Wednesday 25 November 2026.", WorldClock.answer("what's the date", now)!!.text)
    }

    @Test fun notTheClock() {
        listOf("What time is my dentist appointment?", "Set an alarm for 7", "What time does the gym open?", "Time me for 10 minutes",
            "What time did I get home yesterday?").forEach { assertFalse(it, WorldClock.asks(it)) }
        assertNull("a country with many time zones", WorldClock.answer("What time is it in Canada?", now))
        assertTrue(WorldClock.asks("What time is it in Canada?"))
    }

    @Test fun theRouterSendsClockAndWebQuestionsToTheGeneralAgent() {
        assertEquals(Intent.GENERAL, RouterRules.quick("What time is it in San Francisco?", emptyList()))
        assertEquals(Intent.GENERAL, RouterRules.quick("What's the weather in Brighton tomorrow?", listOf("brighton")))
        assertEquals(Intent.GENERAL, RouterRules.quick("Is the Tate Modern open today?", emptyList()))
        listOf("What's the weather like in Lisbon this weekend?", "Who won the match last night?", "Latest news about the election",
            "Exchange rate for euros to pounds", "Is it going to rain today?", "Coffee shops open now near me")
            .forEach { assertTrue(it, RouterRules.needsWeb(it)) }
        listOf("What did I buy last week?", "Who is Priya?", "What's my next appointment?", "Explain photosynthesis", "Set a timer for 10 minutes")
            .forEach { assertFalse(it, RouterRules.needsWeb(it)) }
    }

    @Test fun groundedAnswersGetInlineSourceNumbers() {
        val text = "It's 18°C and sunny in Lisbon today. Rain is expected on Sunday."
        assertEquals("It's 18°C and sunny in Lisbon today. [1][2] Rain is expected on Sunday. [3]",
            WebText.cited(text, listOf("It's 18°C and sunny in Lisbon today." to listOf(1, 0), "Rain is expected on Sunday." to listOf(2))))
        assertEquals(text, WebText.cited(text, listOf("Not in the text." to listOf(0))))
        assertEquals("Lisbon is warm\n• Sunny\n• Dry", WebText.plain("**Lisbon** is warm\n* Sunny\n- Dry"))
    }
}
