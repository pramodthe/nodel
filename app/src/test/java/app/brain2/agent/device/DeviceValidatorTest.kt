package app.brain2.agent.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class DeviceValidatorTest {
    private val now = LocalDateTime.of(2026, 11, 22, 18, 0)   // Sunday, 6 pm
    private fun v(tool: DeviceTool, vararg a: Pair<String, String>, engine: Engine = Engine.LOCAL_LLM) =
        DeviceValidator.validate(DeviceCall(tool, a.toMap(), engine), now)
    private fun plan(u: Understanding) = (u as Understanding.Ready).plan

    @Test fun alarmBareHourMeansMorningAndTheNextOccurrence() {
        val p = plan(v(DeviceTool.SET_ALARM, "time" to "6:30"))
        assertEquals(LocalDateTime.of(2026, 11, 23, 6, 30), p.at); assertFalse(p.asReminder)
        assertEquals(6, plan(v(DeviceTool.SET_ALARM, "time" to "tomorrow at 6")).at!!.hour)
        assertEquals(19, plan(v(DeviceTool.SET_ALARM, "time" to "7pm")).at!!.hour)
        assertEquals(LocalDateTime.of(2026, 11, 22, 18, 20), plan(v(DeviceTool.SET_ALARM, "time" to "in 20 minutes")).at)
    }

    @Test fun spokenTimes() {
        assertEquals("6:15", DeviceValidator.spoken("quarter past six"))
        assertEquals("8:45", DeviceValidator.spoken("a quarter to nine"))
        assertEquals("7:30 tomorrow morning", DeviceValidator.spoken("half past seven tomorrow morning"))
        assertEquals("at 5", DeviceValidator.spoken("five"))
        assertEquals("29 november at 7pm", DeviceValidator.spoken("29 November at 7pm"))
        assertEquals(LocalDateTime.of(2026, 11, 23, 5, 0), plan(v(DeviceTool.SET_ALARM, "time" to "5")).at)
        assertEquals(LocalDateTime.of(2026, 11, 23, 6, 45), plan(v(DeviceTool.SET_ALARM, "time" to "quarter to seven")).at)
        assertEquals(LocalDateTime.of(2026, 11, 24, 14, 30), plan(v(DeviceTool.CREATE_EVENT, "title" to "Call", "datetime" to "Tuesday at half past two pm")).at)
    }

    @Test fun alarmOnALaterDayBecomesAReminder() {
        val p = plan(v(DeviceTool.SET_ALARM, "time" to "Friday at 7am", "label" to "flight"))
        assertTrue(p.asReminder); assertEquals(Tier.T1, p.tier)
        assertEquals(LocalDateTime.of(2026, 11, 27, 7, 0), p.at)
    }

    @Test fun clarifiesInsteadOfGuessing() {
        assertTrue(v(DeviceTool.SET_TIMER) is Understanding.Clarify)
        assertTrue(v(DeviceTool.SET_ALARM, "time" to "tomorrow") is Understanding.Clarify)
        assertTrue(v(DeviceTool.CREATE_EVENT, "title" to "Lunch", "datetime" to "Friday") is Understanding.Clarify)
        assertTrue(v(DeviceTool.SEND_MESSAGE, "person" to "Daniel") is Understanding.Clarify)
        assertTrue(v(DeviceTool.MEDIA, "action" to "dance") is Understanding.Clarify)
    }

    @Test fun eventsAcceptPhrasesAndModelIsoTimes() {
        val a = plan(v(DeviceTool.CREATE_EVENT, "title" to "Lunch with Priya", "datetime" to "tomorrow at 1pm", "place" to "Bond Street café"))
        assertEquals(LocalDateTime.of(2026, 11, 23, 13, 0), a.at); assertEquals(LocalDateTime.of(2026, 11, 23, 14, 0), a.end)
        val b = plan(v(DeviceTool.CREATE_EVENT, "title" to "Team sync", "datetime" to "2026-11-27T14:00:00", engine = Engine.NEEDLE))
        assertEquals(LocalDateTime.of(2026, 11, 27, 14, 0), b.at)
        assertTrue("past", v(DeviceTool.CREATE_EVENT, "title" to "X", "datetime" to "2026-11-20T10:00:00") is Understanding.Clarify)
    }

    @Test fun tiersFollowTheRegistry() {
        assertEquals(Tier.T0, plan(v(DeviceTool.FLASHLIGHT_ON)).tier)
        assertEquals(Tier.T2, plan(v(DeviceTool.SEND_MESSAGE, "person" to "Daniel", "message" to "late")).tier)
        assertEquals(Tier.T2, plan(v(DeviceTool.CALL, "person" to "Mum")).tier)
        assertEquals(Tier.T1, plan(v(DeviceTool.CREATE_EVENT, "title" to "Gym", "datetime" to "tomorrow at 7am")).tier)
    }

    @Test fun contactNamesSplit() {
        val p = plan(v(DeviceTool.CREATE_CONTACT, "first_name" to "Priya Shah", "phone_number" to "07700 900123"))
        assertEquals("Priya", p.text["first_name"]); assertEquals("Shah", p.text["last_name"])
    }
}
