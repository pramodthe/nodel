package app.brain2.agent.device

import app.brain2.agent.Intent
import app.brain2.agent.RouterRules
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone tools added for the phone itself, sound, screen, sharing and the calendar: the words that reach them. */
class NewPhoneToolsTest {
    private fun tool(s: String) = DeviceRules.parse(s)?.tool
    private fun arg(s: String, k: String) = DeviceRules.parse(s)?.arg(k)
    private val now = LocalDateTime.of(2026, 11, 29, 10, 0)

    @Test fun thePhoneItself() {
        listOf("Find my phone", "ring my phone", "where's my phone?").forEach { assertEquals(it, DeviceTool.RING, tool(it)) }
        listOf("Vibrate", "buzz my phone", "vibrate for 3 seconds").forEach { assertEquals(it, DeviceTool.VIBRATE, tool(it)) }
        assertEquals("3 seconds", arg("vibrate for 3 seconds", "duration"))
        listOf("How much battery do I have?", "is my phone charging", "battery level", "How charged is my phone right now?",
            "what's my battery at").forEach { assertEquals(it, DeviceTool.BATTERY, tool(it)) }
        assertNull("the past is a memory question", tool("How much battery did I have yesterday?"))
    }

    @Test fun soundModeAndVolumes() {
        assertEquals("vibrate", arg("Put my phone on vibrate", "mode"))
        assertEquals("silent", arg("silence my phone", "mode"))
        assertEquals("ring", arg("turn the ringer back on", "mode"))
        assertEquals(DeviceTool.VOLUME, tool("Turn the alarm volume up"))
        assertEquals("alarm", arg("Turn the alarm volume up", "sound")); assertEquals("up", arg("Turn the alarm volume up", "action"))
        assertEquals("notifications", arg("mute notifications", "sound")); assertEquals("mute", arg("mute notifications", "action"))
        assertEquals("max", arg("set the ringtone volume to max", "action"))
        // Media volume is unchanged.
        assertEquals(null, arg("turn it up", "sound")); assertEquals("up", arg("turn it up", "action"))
    }

    @Test fun alarms() {
        assertEquals(DeviceTool.DISMISS_ALARM, tool("Cancel my 6:30 alarm")); assertEquals("6:30", arg("Cancel my 6:30 alarm", "time"))
        assertEquals(DeviceTool.DISMISS_ALARM, tool("turn off the alarm")); assertNull(arg("turn off the alarm", "time"))
        assertEquals(DeviceTool.SNOOZE_ALARM, tool("snooze for 10 minutes")); assertEquals("10 minutes", arg("snooze for 10 minutes", "duration"))
        // Setting one is unchanged.
        assertEquals(DeviceTool.SET_ALARM, tool("set an alarm for 6:30"))
    }

    @Test fun doNotDisturbScreenAndTorch() {
        assertEquals("on", arg("Don't disturb me until 9", "mode")); assertEquals("9", arg("Don't disturb me until 9", "until"))
        assertEquals("off", arg("turn off do not disturb", "mode"))
        assertEquals("for 2 hours", arg("do not disturb for 2 hours", "until"))
        assertEquals("up", arg("Brighter screen", "level")); assertEquals("40%", arg("set brightness to 40%", "level"))
        assertEquals("min", arg("minimum brightness", "level"))
        assertEquals("off", arg("lock the rotation", "mode")); assertEquals("on", arg("turn on auto-rotate", "mode"))
        assertEquals(DeviceTool.FLASHLIGHT_LEVEL, tool("Make the torch dimmer")); assertEquals("dimmer", arg("Make the torch dimmer", "level"))
        assertEquals("30%", arg("flashlight to 30%", "level"))
        assertEquals(DeviceTool.FLASHLIGHT_ON, tool("turn on the flashlight"))
    }

    @Test fun musicSharingContactsVideo() {
        assertEquals(DeviceTool.PLAY_MUSIC, tool("Play Coldplay on Spotify")); assertEquals("spotify", arg("Play Coldplay on Spotify", "app"))
        assertEquals("Coldplay", arg("Play Coldplay on Spotify", "query"))
        assertEquals(DeviceTool.PLAY_MUSIC, tool("play Bohemian Rhapsody"))
        assertEquals(DeviceTool.SEARCH_APP, tool("play lo-fi on YouTube"))   // a search, as before
        assertEquals(DeviceTool.MEDIA, tool("play"))                         // resume, as before
        assertEquals(DeviceTool.SHARE_TEXT, tool("Share that with Tom")); assertEquals("that", arg("Share that with Tom", "text"))
        assertEquals(DeviceTool.COPY_TEXT, tool("copy that"))
        assertEquals(DeviceTool.LOOKUP_CONTACT, tool("What's Tom's number?")); assertEquals("number", arg("What's Tom's number?", "what"))
        assertEquals("Tom", arg("What's Tom's number?", "person"))
        assertEquals(DeviceTool.SHARE_LOCATION, tool("Send Tom my location")); assertEquals("Tom", arg("Send Tom my location", "person"))
        assertEquals(DeviceTool.SHARE_LOCATION, tool("let Rosa know where I am"))
        assertEquals(DeviceTool.SHARE_LOCATION, tool("Text Tom where I am")); assertEquals("Tom", arg("Text Tom where I am", "person"))
        assertEquals("a message, as before", DeviceTool.SEND_MESSAGE, tool("Text Tom I'm on my way"))
        assertEquals(DeviceTool.RECORD_VIDEO, tool("record a video"))
        assertEquals(DeviceTool.TAKE_PHOTO, tool("take a photo"))
    }

    @Test fun calendarEventsAlreadyThere() {
        assertEquals(DeviceTool.MOVE_EVENT, tool("Move the dentist to 4pm")); assertEquals("dentist", arg("Move the dentist to 4pm", "title"))
        assertEquals(DeviceTool.DELETE_EVENT, tool("cancel my dentist appointment on Friday")); assertEquals("Friday", arg("cancel my dentist appointment on Friday", "day"))
        assertEquals(DeviceTool.DELETE_EVENT, tool("delete lunch with Tom from my calendar"))
        // Not events: a note, or a move with no time.
        assertNotEquals(DeviceTool.MOVE_EVENT, tool("move the note to the trash"))
        assertNull(tool("move on"))
    }

    @Test fun theCheckerTurnsWordsIntoPlans() {
        fun plan(s: String) = (DeviceValidator.validate(DeviceRules.parse(s)!!, now) as Understanding.Ready).plan
        assertEquals("@last", plan("copy that").text["text"])
        assertEquals(LocalDateTime.of(2026, 11, 29, 16, 0), plan("Move the dentist to 4pm").at)
        assertEquals(LocalDateTime.of(2026, 11, 29, 12, 0), plan("do not disturb for 2 hours").at)
        assertEquals("a clock time, not nine minutes", LocalDateTime.of(2026, 11, 30, 9, 0), plan("Turn on do not disturb until 9am").at)
        assertEquals("Alarm volume up", plan("Turn the alarm volume up").summary)
        assertEquals("Mute notifications", plan("mute notifications").summary)
        assertEquals("Volume up", plan("turn it up").summary)
        assertEquals(Tier.T1, plan("cancel my dentist appointment on Friday").tier)
        assertEquals(Tier.T0, plan("battery level").tier)
        assertTrue(DeviceValidator.validate(DeviceCall(DeviceTool.RINGER_MODE, mapOf("mode" to "loudly"), Engine.NANO), now) is Understanding.Clarify)
    }

    @Test fun theRouterSendsThemToThePhone() {
        val names = listOf("tom", "rosa")
        listOf("Find my phone", "Put my phone on vibrate", "How much battery do I have?", "Don't disturb me until 9", "What's Tom's number?",
            "Move the dentist to 4pm", "Play Coldplay on Spotify", "Brighter screen").forEach { assertEquals(it, Intent.DEVICE, RouterRules.quick(it, names)) }
    }
}
