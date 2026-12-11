package app.nodel.agent.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceRulesTest {
    private fun tool(s: String) = DeviceRules.parse(s)?.tool
    private fun arg(s: String, k: String) = DeviceRules.parse(s)?.arg(k)

    @Test fun flashlightPhrasings() {
        listOf("Turn on the flashlight", "turn on a light", "Hey Nodel, could you please turn the torch on?", "flashlight on", "switch on the lights", "it's dark in here")
            .forEach { assertEquals(it, DeviceTool.FLASHLIGHT_ON, tool(it)) }
        listOf("Turn off the flashlight", "torch off", "switch the light off please", "kill the torch")
            .forEach { assertEquals(it, DeviceTool.FLASHLIGHT_OFF, tool(it)) }
    }

    @Test fun bareTurnOffFollowsTheTorchAndAlarmsAreNeverGuessed() {
        assertEquals("Turn off the flashlight", DeviceRules.followOn("Turn off.", DeviceTool.FLASHLIGHT_ON))
        assertEquals("Turn on the flashlight", DeviceRules.followOn("switch it on please", DeviceTool.FLASHLIGHT_OFF))
        assertNull(DeviceRules.followOn("Turn off.", DeviceTool.SET_ALARM))
        assertNull(DeviceRules.followOn("Turn off the radio", DeviceTool.FLASHLIGHT_ON))
        assertFalse(DeviceRules.namesItsObject(DeviceTool.DISMISS_ALARM, "Turn off."))
        assertTrue(DeviceRules.namesItsObject(DeviceTool.DISMISS_ALARM, "turn off my 7am alarm"))
        assertTrue(DeviceRules.namesItsObject(DeviceTool.FLASHLIGHT_OFF, "Turn off."))
    }

    @Test fun freeTimeInAPartOfTheDay() {
        assertEquals(17 to 22, DeviceRules.partOfDay(arg("am I free on Thursday evening", "day")))
        assertEquals(17 to 23, DeviceRules.partOfDay("tonight"))
        assertEquals(8 to 12, DeviceRules.partOfDay("tomorrow morning"))
        assertEquals(12 to 14, DeviceRules.partOfDay("at lunchtime on Monday"))
        assertNull(DeviceRules.partOfDay("on Friday"))
        val plan = (DeviceValidator.validate(DeviceRules.parse("am I free on Thursday evening")!!, java.time.LocalDateTime.of(2026, 12, 12, 10, 0))
            as Understanding.Ready).plan
        assertEquals(java.time.LocalDate.of(2026, 12, 17), plan.day)
        assertEquals("17" to "22", plan.text["from"] to plan.text["to"])
        assertEquals("Gaps of at least 30 min between 5 pm and 10 pm", plan.detail)
        assertEquals("Gaps of at least 30 min between 8 am and 8 pm",
            (DeviceValidator.validate(DeviceRules.parse("am I free on Friday")!!, java.time.LocalDateTime.of(2026, 12, 12, 10, 0)) as Understanding.Ready).plan.detail)
    }

    @Test fun timersParseTheDurationAndLabel() {
        assertEquals("10 minutes", arg("Set a timer for 10 minutes", "duration"))
        assertEquals("pasta", arg("set a timer for 12 minutes for the pasta", "label"))
        assertEquals(DeviceTool.SET_TIMER, tool("start a 5 minute timer"))
        assertNull("no duration → model", tool("set a timer"))
    }

    @Test fun alarms() {
        assertEquals("6:30 tomorrow", arg("Set an alarm for 6:30 tomorrow", "time"))
        assertEquals("7", arg("wake me up at 7", "time"))
        assertEquals("the gym", arg("set an alarm for 7 for the gym", "label"))
        assertEquals(DeviceTool.SET_ALARM, tool("set an alarm"))
        assertEquals(DeviceTool.SHOW_ALARMS, tool("show my alarms"))
    }

    @Test fun calendarReadAndFreeTime() {
        assertEquals(DeviceTool.READ_CALENDAR, tool("What's on my calendar tomorrow?"))
        assertEquals("tomorrow", arg("What's on my calendar tomorrow?", "day"))
        assertEquals(DeviceTool.READ_CALENDAR, tool("show me my schedule"))
        assertEquals(DeviceTool.FREE_TIME, tool("am I free on Friday afternoon"))
    }

    @Test fun eventsSplitTitleTimeAndPlace() {
        val c = DeviceRules.parse("Add lunch with Priya tomorrow at 1pm at Bond Street café to my calendar")!!
        assertEquals(DeviceTool.CREATE_EVENT, c.tool)
        assertEquals("Lunch with Priya", c.arg("title"))
        assertEquals("tomorrow at 1pm", c.arg("datetime"))
        assertEquals("Bond Street café", c.arg("place"))
        val d = DeviceRules.parse("schedule a dentist appointment on Friday at 3:30pm for 30 minutes")!!
        assertEquals("30 minutes", d.arg("duration"))
        assertNull("no time → model", DeviceRules.parse("schedule a meeting with Tom"))
    }

    @Test fun callsMessagesAndEmailsKeepTheUsersWords() {
        assertEquals("Mum", arg("Call my mum", "person"))
        assertEquals(DeviceTool.CALL, tool("give Daniel a ring"))
        assertEquals("Daniel", arg("Text Daniel I'm running late", "person"))
        assertEquals("I'm running late", arg("Text Daniel I'm running late", "message"))
        assertEquals("I'll be there at 7", arg("send a message to Priya saying I'll be there at 7", "message"))
        val e = DeviceRules.parse("Email Tom about the Leeds deck saying it's ready")!!
        assertEquals("Tom", e.arg("to")); assertEquals("the Leeds deck", e.arg("subject")); assertEquals("it's ready", e.arg("body"))
        assertNull("not a message", tool("tell me a joke"))
        val k = DeviceRules.parse("Let Priya know I'm 10 minutes late")!!
        assertEquals(DeviceTool.SEND_MESSAGE, k.tool); assertEquals("Priya", k.arg("person")); assertEquals("I'm 10 minutes late", k.arg("message"))
        assertEquals("Daniel", arg("Tell Daniel I'm on my way", "person"))
        assertTrue(DeviceRules.looksLikeDevice("ask Tom if he's free on Friday"))
        assertFalse(DeviceRules.looksLikeDevice("tell me about my week"))
        assertNull("call it a day", tool("let's call it a day"))
    }

    @Test fun mapsDirectionsSettingsMediaVolumeApps() {
        assertEquals("Brighton Pier", arg("Show Brighton Pier on the map", "query"))
        assertEquals("walking", arg("directions to the station on foot", "mode"))
        assertEquals("the station", arg("directions to the station on foot", "destination"))
        assertEquals(DeviceTool.OPEN_WIFI, tool("turn on wifi"))
        assertEquals("bluetooth", arg("open bluetooth settings", "panel"))
        assertEquals("pause", arg("pause the music", "action"))
        assertEquals("next", arg("skip this song", "action"))
        assertEquals("up", arg("turn it up", "action"))
        assertEquals("mute", arg("mute", "action"))
        assertEquals("Spotify", arg("open Spotify", "app"))
        assertNull("notes are not apps", tool("open the Leeds note"))
        assertEquals(DeviceTool.TAKE_PHOTO, tool("take a photo"))
    }

    @Test fun phrasingFamiliesFoundByB14() {
        assertEquals(600, DeviceRules.parseDuration(arg("time me for ten minutes", "duration")))
        assertEquals(DeviceTool.SET_ALARM, tool("I need to wake up at 5:45"))
        assertEquals("half an hour", arg("find me half an hour of free time on Monday", "duration"))
        val e = DeviceRules.parse("Put the dentist in my calendar on Friday at 9am")!!
        assertEquals(DeviceTool.CREATE_EVENT, e.tool); assertEquals("Friday at 9am", e.arg("datetime"))
        assertEquals("Are you free for lunch?", arg("ask Gemma if she's free for lunch", "message"))
        assertEquals("Can you bring the charger?", arg("ask Tom to bring the charger", "message"))
        assertEquals("Do you want to come?", DeviceRules.askMessage("if", "they want to come"))
        val c = DeviceRules.parse("add a contact for Gemma Hart with the number 07700 900222")!!
        assertEquals("Gemma", c.arg("first_name")); assertEquals("Hart", c.arg("last_name")); assertEquals("07700 900222", c.arg("phone_number"))
        assertEquals("rosa@example.com", arg("add Rosa to my contacts with the email rosa@example.com", "email"))
    }

    @Test fun durations() {
        assertEquals(600, DeviceRules.parseDuration("10 minutes"))
        assertEquals(5400, DeviceRules.parseDuration("1 hour 30 minutes"))
        assertEquals(5400, DeviceRules.parseDuration("an hour and a half"))
        assertEquals(1800, DeviceRules.parseDuration("half an hour"))
        assertEquals(90, DeviceRules.parseDuration("90 seconds"))
        assertEquals(600, DeviceRules.parseDuration("ten min"))
        assertNull(DeviceRules.parseDuration("tomorrow"))
    }

    @Test fun looksLikeDeviceOnlyForCommands() {
        assertTrue(DeviceRules.looksLikeDevice("call the dentist's office"))
        assertTrue(DeviceRules.looksLikeDevice("write an email to Tom about Friday"))
        assertFalse(DeviceRules.looksLikeDevice("When did I call Daniel?"))
        assertFalse(DeviceRules.looksLikeDevice("Why did I turn down the Leeds job?"))
        assertFalse(DeviceRules.looksLikeDevice("write a poem about the sea"))
        // Casual verbs for sending something (found by B14 run 3, where the model then on the phone routed one to memory).
        assertTrue(DeviceRules.looksLikeDevice("Drop Priya a text about tonight"))
        assertTrue(DeviceRules.looksLikeDevice("Fire off an email to Tom about the deck"))
        assertFalse(DeviceRules.looksLikeDevice("I dropped my keys somewhere"))
    }

    @Test fun websites() {
        assertEquals(DeviceTool.OPEN_WEBSITE, tool("Go to youtube.com"))
        assertEquals("bbc.co.uk/news", arg("Visit bbc.co.uk/news", "site"))
        assertEquals("chrome", arg("Open youtube.com in Chrome", "browser"))
        assertEquals(DeviceTool.OPEN_WEBSITE, tool("Go to YouTube"))
        assertEquals(DeviceTool.OPEN_WEBSITE, tool("Open the Wikipedia website"))
        assertEquals("\"Open YouTube\" is the app", DeviceTool.OPEN_APP, tool("Open YouTube"))
        assertEquals(DeviceTool.DIRECTIONS, tool("Take me to the station"))
        assertEquals(DeviceTool.OPEN_SETTINGS, tool("Go to settings"))
        assertNull(tool("Go to the gym"))
    }

    @Test fun searchingInsideAnAppOrSite() {
        assertEquals(DeviceTool.SEARCH_APP, tool("Search YouTube for lo-fi music"))
        assertEquals("lo-fi music", arg("Search YouTube for lo-fi music", "query"))
        assertEquals("spotify", arg("Play lo-fi on Spotify", "app"))
        assertEquals("kettle", arg("Find a kettle on Amazon", "query"))
        assertEquals("running shoes", arg("Buy running shoes on Amazon", "query"))
        assertEquals("flights to Rome", arg("Google flights to Rome", "query"))
        assertEquals("web", arg("Search the web for best ramen in Brighton", "app"))
        assertEquals(DeviceTool.SEARCH_APP, tool("Look up photosynthesis on Wikipedia"))
        assertEquals("maps keep their own tool", DeviceTool.SHOW_MAP, tool("Show Brighton Pier on the map"))
        assertNull("a stored receipt is a memory request", tool("Find the receipt on Amazon"))
        assertEquals("bare play is still media", DeviceTool.MEDIA, tool("Play some music"))
    }

    @Test fun severalStepsInOneMessage() {
        fun tools(s: String) = DeviceRules.steps(s)?.map { it.call.tool }
        assertEquals(listOf(DeviceTool.FLASHLIGHT_ON, DeviceTool.SET_TIMER), tools("Turn on the flashlight and set a timer for 5 minutes"))
        assertEquals("\"an hour and a half\" is not split", listOf(DeviceTool.SET_TIMER, DeviceTool.OPEN_APP), tools("Set a timer for an hour and a half and open YouTube"))
        assertEquals(listOf(DeviceTool.FLASHLIGHT_OFF, DeviceTool.PLAY_MUSIC), tools("Turn off the flashlight, then open Spotify and play lo-fi"))
        assertEquals(listOf(DeviceTool.FLASHLIGHT_OFF, DeviceTool.SEARCH_APP), tools("Turn off the flashlight, then open YouTube and play lo-fi"))
        assertEquals(listOf(DeviceTool.CALL, DeviceTool.SEND_MESSAGE), tools("Call mum and text Daniel I'm running late"))
        assertEquals(listOf(DeviceTool.SET_ALARM, DeviceTool.FLASHLIGHT_ON), tools("Set an alarm for 7 and turn on the flashlight"))
    }

    @Test fun openingABrowserThenASiteIsOneStep() {
        val s = DeviceRules.steps("Open Chrome and go to YouTube")!!.single().call
        assertEquals(DeviceTool.OPEN_WEBSITE, s.tool); assertEquals("YouTube", s.arg("site")); assertEquals("Chrome", s.arg("browser"))
        val q = DeviceRules.steps("Open YouTube and search for lo-fi music")!!.single().call
        assertEquals(DeviceTool.SEARCH_APP, q.tool); assertEquals("YouTube", q.arg("app")); assertEquals("lo-fi music", q.arg("query"))
        val w = DeviceRules.steps("Open Chrome and search for cheap flights to Rome")!!.single().call
        assertEquals("web", w.arg("app")); assertEquals("Chrome", w.arg("browser"))
    }

    @Test fun messagesAndEventsWithAndInThemStayWhole() {
        assertNull(DeviceRules.steps("Text Daniel I'm late and I'll call later"))
        assertNull(DeviceRules.steps("Add lunch with Priya and Tom to my calendar tomorrow at 1"))
        assertNull(DeviceRules.steps("Why did I turn down the Leeds job and move to Brighton?"))
        assertNull(DeviceRules.steps("Call mum and dad"))
    }

    @Test fun `an unsure action is used only when the request names it`() {
        assertFalse(DeviceRules.namesAction(DeviceTool.RING, "Take a bow, spin, not seek your head, surge."))
        assertFalse(DeviceRules.namesAction(DeviceTool.TAKE_PHOTO, "Take a bowl."))
        assertTrue(DeviceRules.namesAction(DeviceTool.RING, "Where's my phone?"))
        assertTrue(DeviceRules.namesAction(DeviceTool.TAKE_PHOTO, "Snap a picture of this"))
        assertTrue(DeviceRules.namesAction(DeviceTool.READ_CALENDAR, "What have I got on Thursday?"))
    }
}
