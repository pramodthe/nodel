package app.nodel.link

import app.nodel.agent.device.DeviceResult
import app.nodel.agent.device.DeviceTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class LinkActionsTest {
    private val now = LocalDateTime.of(2026, 12, 12, 14, 0)

    @Test fun actionsThatNeedNoScreenRunAtOnce() {
        for (id in listOf("ring_phone", "turn_on_flashlight", "battery_status")) {
            val d = LinkActions.decide(id, emptyMap(), now)
            assertTrue("$id: $d", d is LinkActions.Decision.Run)
        }
        val volume = LinkActions.decide("set_volume", mapOf("action" to "down", "sound" to "media"), now)
        assertTrue("$volume", volume is LinkActions.Decision.Run)
    }

    @Test fun callsTextsAndAlarmsWaitForATap() {
        val call = LinkActions.decide("call", mapOf("person" to "Mum"), now)
        assertTrue("$call", call is LinkActions.Decision.Tap)
        assertEquals("It's on the phone: tap the notification to call Mum.", LinkActions.tapText((call as LinkActions.Decision.Tap).plan))
        assertTrue(LinkActions.decide("set_alarm", mapOf("time" to "6:30 tomorrow"), now) is LinkActions.Decision.Tap)
        // A T0 action that opens another app's screen also waits: Android blocks that from the background.
        assertTrue(LinkActions.decide("set_timer", mapOf("duration" to "10 minutes"), now) is LinkActions.Decision.Tap)
    }

    @Test fun theCalendarAndContactsStayOnThePhone() {
        for (tool in LinkActions.STAYS_ON_PHONE) {
            val d = LinkActions.decide(tool.id, mapOf("person" to "Tom", "day" to "tomorrow"), now)
            assertEquals("${tool.id}: $d", "failed", (d as LinkActions.Decision.Say).state)
        }
        assertTrue(LinkActions.HANDS_FREE.none { it in LinkActions.STAYS_ON_PHONE })
        assertTrue(LinkActions.HANDS_FREE.all { it.tier == app.nodel.agent.device.Tier.T0 })
    }

    @Test fun somethingMissingIsAskedAndSomethingUnknownRefused() {
        assertEquals("clarify", (LinkActions.decide("set_alarm", emptyMap(), now) as LinkActions.Decision.Say).state)
        assertEquals("failed", (LinkActions.decide("launch_rocket", emptyMap(), now) as LinkActions.Decision.Say).state)
    }

    @Test fun fillingAFormIsTheFormServicesJob() {
        assertEquals(LinkActions.Decision.Form, LinkActions.decide(LinkActions.FILL_FORM, emptyMap(), now))
    }

    @Test fun whatHappenedIsSaidBack() {
        assertEquals("done" to "Ringing for 30 seconds", LinkActions.reply(DeviceResult.Done("Ringing for 30 seconds")))
        assertEquals("failed", LinkActions.reply(DeviceResult.Failed("No flashlight")).first)
        assertEquals(DeviceTool.RING.id, "ring_phone")
    }
}
