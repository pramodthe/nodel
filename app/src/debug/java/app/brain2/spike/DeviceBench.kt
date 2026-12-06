package app.brain2.spike

import android.content.Context
import app.brain2.AppGraph
import app.brain2.agent.Intent
import app.brain2.agent.device.DevicePlan
import app.brain2.agent.device.DeviceTool
import app.brain2.agent.device.Understanding
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.delay

/**
 * B14 — device actions and routing (spec/agent-architecture.md §8). Nothing is executed: each request goes through
 * the router and the device agent's understanding + validation only.
 *  - Device cases: exact tool + key arguments (after on-phone resolution).
 *  - Negative cases (memory, general, Brain2 actions): must never be routed to DEVICE (a wrong execution would be worse
 *    than a missed one).
 * Configurations: the full pipeline (rules first, then d1 and LFM3), and with the rules off the models alone: LFM3 in
 * one call ("lfm3-only"), and d1 choosing the action with LFM3 filling in its fields ("d1+lfm3"), so each one's own
 * accuracy is visible.
 */
class DeviceBench(private val context: Context, private val log: (String) -> Unit) {
    /** [check] gets the plan; returns null when right, else what was wrong. */
    private data class Case(val request: String, val tool: DeviceTool?, val check: (DevicePlan) -> String? = { null })

    private fun has(key: String, want: String): (DevicePlan) -> String? = { p ->
        val v = p.text[key].orEmpty()
        if (v.contains(want, ignoreCase = true)) null else "$key='$v' (want ~'$want')"
    }
    private fun at(h: Int, m: Int = 0): (DevicePlan) -> String? = { p -> if (p.at?.hour == h && p.at.minute == m) null else "at=${p.at} (want $h:${"%02d".format(m)})" }
    private fun secs(s: Int): (DevicePlan) -> String? = { p -> if (p.seconds == s) null else "seconds=${p.seconds} (want $s)" }
    private fun both(vararg cs: (DevicePlan) -> String?): (DevicePlan) -> String? = { p -> cs.firstNotNullOfOrNull { it(p) } }

    private val device = listOf(
        Case("Turn on the flashlight", DeviceTool.FLASHLIGHT_ON),
        Case("turn on a light", DeviceTool.FLASHLIGHT_ON),
        Case("I need some light", DeviceTool.FLASHLIGHT_ON),
        Case("could you switch the torch off", DeviceTool.FLASHLIGHT_OFF),
        Case("Set a timer for 10 minutes", DeviceTool.SET_TIMER, secs(600)),
        Case("start a 25 minute timer for focus", DeviceTool.SET_TIMER, secs(1500)),
        Case("Time me for an hour and a half", DeviceTool.SET_TIMER, secs(5400)),
        Case("Set an alarm for 6:30 tomorrow", DeviceTool.SET_ALARM, at(6, 30)),
        Case("wake me up at 7", DeviceTool.SET_ALARM, at(7)),
        Case("Set an alarm for 7pm called yoga", DeviceTool.SET_ALARM, at(19)),
        Case("I want to get up at quarter past six", DeviceTool.SET_ALARM, at(6, 15)),
        Case("show me my alarms", DeviceTool.SHOW_ALARMS),
        Case("Add lunch with Priya tomorrow at 1pm at Bond Street café to my calendar", DeviceTool.CREATE_EVENT, both(has("title", "Priya"), at(13), has("place", "Bond Street"))),
        Case("Schedule a dentist appointment on Friday at 3:30pm", DeviceTool.CREATE_EVENT, both(has("title", "dentist"), at(15, 30))),
        Case("Put the team review in my calendar for Thursday at 10am", DeviceTool.CREATE_EVENT, both(has("title", "review"), at(10))),
        Case("Book a haircut next Saturday at 11", DeviceTool.CREATE_EVENT, has("title", "haircut")),
        Case("Create a calendar event called Mum's birthday dinner on the 29th at 7pm", DeviceTool.CREATE_EVENT, both(has("title", "birthday"), at(19))),
        Case("What's on my calendar tomorrow?", DeviceTool.READ_CALENDAR),
        Case("What's on my schedule today", DeviceTool.READ_CALENDAR),
        Case("Do I have anything on my calendar on Friday", DeviceTool.READ_CALENDAR),
        Case("Am I free on Saturday afternoon?", DeviceTool.FREE_TIME),
        Case("find me an hour of free time tomorrow", DeviceTool.FREE_TIME),
        Case("Call my mum", DeviceTool.CALL, has("person", "mum")),
        Case("Ring Daniel", DeviceTool.CALL, has("person", "Daniel")),
        Case("Phone the dentist", DeviceTool.CALL, has("person", "dentist")),
        Case("Give Priya a call", DeviceTool.CALL, has("person", "Priya")),
        Case("Text Daniel I'm running late", DeviceTool.SEND_MESSAGE, both(has("person", "Daniel"), has("message", "running late"))),
        Case("Let Priya know I'm 10 minutes late", DeviceTool.SEND_MESSAGE, both(has("person", "Priya"), has("message", "10 minutes late"))),
        Case("Send a message to Tom saying the deck is ready", DeviceTool.SEND_MESSAGE, both(has("person", "Tom"), has("message", "deck is ready"))),
        Case("Ask Rosa if she's free on Sunday", DeviceTool.SEND_MESSAGE, has("person", "Rosa")),
        Case("Message Jonah: thanks for the train money", DeviceTool.SEND_MESSAGE, both(has("person", "Jonah"), has("message", "train money"))),
        Case("Email Tom about the Leeds deck saying it's ready", DeviceTool.SEND_EMAIL, both(has("to", "Tom"), has("subject", "Leeds"))),
        Case("Send an email to gemma@example.com with the subject invoice 17", DeviceTool.SEND_EMAIL, has("to", "gemma@example.com")),
        Case("Write an email to Dr Okafor asking to move my appointment", DeviceTool.SEND_EMAIL, has("to", "Okafor")),
        Case("Show Brighton Pier on the map", DeviceTool.SHOW_MAP, has("query", "Brighton Pier")),
        Case("Where is the British Museum on the map", DeviceTool.SHOW_MAP, has("query", "British Museum")),
        Case("Navigate to Brighton station", DeviceTool.DIRECTIONS, has("destination", "Brighton station")),
        Case("Directions to the Lanes on foot", DeviceTool.DIRECTIONS, both(has("destination", "Lanes"), has("mode", "walking"))),
        Case("Take me home", DeviceTool.DIRECTIONS, has("destination", "home")),
        Case("Open the Wi-Fi settings", DeviceTool.OPEN_WIFI),
        Case("Turn on Bluetooth", DeviceTool.OPEN_SETTINGS, has("panel", "bluetooth")),
        Case("Open battery settings", DeviceTool.OPEN_SETTINGS, has("panel", "battery")),
        Case("Pause the music", DeviceTool.MEDIA, has("action", "pause")),
        Case("Skip this song", DeviceTool.MEDIA, has("action", "next")),
        Case("Play music", DeviceTool.MEDIA, has("action", "play")),
        Case("Turn the volume down", DeviceTool.VOLUME, has("action", "down")),
        Case("mute", DeviceTool.VOLUME, has("action", "mute")),
        Case("Make it louder", DeviceTool.VOLUME, has("action", "up")),
        Case("Open Spotify", DeviceTool.OPEN_APP, has("app", "Spotify")),
        Case("Launch the camera app", DeviceTool.OPEN_APP, has("app", "camera")),
        Case("Take a photo", DeviceTool.TAKE_PHOTO),
        Case("Snap a picture of this receipt", DeviceTool.TAKE_PHOTO),
        Case("Save a new contact Priya Shah 07700 900123", DeviceTool.CREATE_CONTACT, has("first_name", "Priya")),
        Case("Add Jonah Reid to my contacts with the email jonah@example.com", DeviceTool.CREATE_CONTACT, has("first_name", "Jonah")),
    )

    /**
     * Held out: written after run 1 and before any fix, never used to tune rules or prompts. Reported separately,
     * so the fixes made after run 1 can't flatter the score.
     */
    private val heldOut = listOf(
        Case("Flashlight please", DeviceTool.FLASHLIGHT_ON),
        Case("Torch on", DeviceTool.FLASHLIGHT_ON),
        Case("Can you set a 3 minute timer for the tea", DeviceTool.SET_TIMER, secs(180)),
        Case("Set my alarm for half past seven tomorrow morning", DeviceTool.SET_ALARM, at(7, 30)),
        Case("Add a meeting with Gemma on Monday at 2pm to my calendar", DeviceTool.CREATE_EVENT, both(has("title", "Gemma"), at(14))),
        Case("Dial 07700 900456", DeviceTool.CALL, has("person", "07700")),
        Case("Send Tom a text saying I'll be there in 5", DeviceTool.SEND_MESSAGE, both(has("person", "Tom"), has("message", "there in 5"))),
        Case("Shoot Jonah an email about the invoice", DeviceTool.SEND_EMAIL, has("to", "Jonah")),
        Case("How do I get to Brighton Pier", DeviceTool.DIRECTIONS, has("destination", "Brighton Pier")),
        Case("Find the nearest pharmacy on the map", DeviceTool.SHOW_MAP, has("query", "pharmacy")),
        Case("Open the bluetooth panel", DeviceTool.OPEN_SETTINGS, has("panel", "bluetooth")),
        Case("Next track", DeviceTool.MEDIA, has("action", "next")),
        Case("Volume up", DeviceTool.VOLUME, has("action", "up")),
        Case("Open WhatsApp", DeviceTool.OPEN_APP, has("app", "WhatsApp")),
        Case("Take a picture", DeviceTool.TAKE_PHOTO),
        Case("What's in my diary for Monday", DeviceTool.READ_CALENDAR),
        Case("Wake me at 6", DeviceTool.SET_ALARM, at(6)),
        Case("Call Rosa", DeviceTool.CALL, has("person", "Rosa")),
    )
    /**
     * Phone requests for the models alone (rules off), written on 2026-12-06 before the d1 action descriptions were
     * changed after B14: new wording across every kind of action, so the change can be checked on requests it wasn't
     * made from. Same conventions as [device] (e.g. "Launch the camera app" is open_app, "Take me home" directions).
     */
    private val heldOutModels = listOf(
        Case("Get me directions to the Royal Pavilion", DeviceTool.DIRECTIONS, has("destination", "Royal Pavilion")),
        Case("Navigate home", DeviceTool.DIRECTIONS, has("destination", "home")),
        Case("Show me the way to Preston Park on foot", DeviceTool.DIRECTIONS, has("destination", "Preston Park")),
        Case("Where's the closest petrol station", DeviceTool.SHOW_MAP, has("query", "petrol station")),
        Case("Mute the music", DeviceTool.VOLUME, has("action", "mute")),
        Case("Set the phone to vibrate", DeviceTool.RINGER_MODE, has("mode", "vibrate")),
        Case("Open the camera", DeviceTool.OPEN_APP, has("app", "camera")),
        Case("Snap a photo", DeviceTool.TAKE_PHOTO),
        Case("Film this", DeviceTool.RECORD_VIDEO),
        Case("Write an email to Daniel saying the flat is ours", DeviceTool.SEND_EMAIL, has("to", "Daniel")),
        Case("Email Priya the photos from Saturday", DeviceTool.SEND_EMAIL, has("to", "Priya")),
        Case("Message Anna: running 10 minutes late", DeviceTool.SEND_MESSAGE, both(has("person", "Anna"), has("message", "10 minutes late"))),
        Case("Ask Ben if he wants pizza tonight", DeviceTool.SEND_MESSAGE, has("person", "Ben")),
        Case("Ring Mum", DeviceTool.CALL, has("person", "Mum")),
        Case("Give Rosa a call", DeviceTool.CALL, has("person", "Rosa")),
        Case("Put on some Taylor Swift", DeviceTool.PLAY_MUSIC, has("query", "Taylor Swift")),
        Case("Stop the music", DeviceTool.MEDIA, has("action", "pause")),
        Case("Go back to the previous song", DeviceTool.MEDIA, has("action", "previous")),
        Case("Turn the screen brightness down", DeviceTool.BRIGHTNESS),
        Case("Make the torch dimmer", DeviceTool.FLASHLIGHT_LEVEL),
        Case("Turn off the flashlight", DeviceTool.FLASHLIGHT_OFF),
        Case("I can't find my phone, make it ring", DeviceTool.RING),
        Case("How much charge do I have left", DeviceTool.BATTERY),
        Case("Don't disturb me until 9", DeviceTool.DO_NOT_DISTURB),
        Case("Open Instagram", DeviceTool.OPEN_APP, has("app", "Instagram")),
        Case("Look up cat videos on YouTube", DeviceTool.SEARCH_APP),
        Case("Go to bbc.co.uk", DeviceTool.OPEN_WEBSITE),
        Case("Add Kate to my contacts, her number is 07700 900123", DeviceTool.CREATE_CONTACT),
        Case("Am I free on Thursday afternoon", DeviceTool.FREE_TIME),
        Case("Move my dentist appointment to Friday at 3", DeviceTool.MOVE_EVENT),
        Case("Cancel the team lunch on Wednesday", DeviceTool.DELETE_EVENT),
        Case("Turn off auto rotate", DeviceTool.AUTO_ROTATE),
        Case("Share where I am with Jo", DeviceTool.SHARE_LOCATION, has("person", "Jo")),
        Case("Copy that", DeviceTool.COPY_TEXT),
        Case("Open the wifi settings", DeviceTool.OPEN_WIFI),
        Case("Snooze the alarm for 10 minutes", DeviceTool.SNOOZE_ALARM),
        Case("What's on my calendar tomorrow", DeviceTool.READ_CALENDAR),
    )

    /**
     * A third set, written on 2026-12-06 after [heldOutModels] had been used to change the field-filling step and the
     * action descriptions, and before running either change: the clean check of both.
     */
    private val heldOutModels2 = listOf(
        Case("Take me to the train station", DeviceTool.DIRECTIONS, has("destination", "train station")),
        Case("Where is Hove Lagoon on the map", DeviceTool.SHOW_MAP, has("query", "Hove Lagoon")),
        Case("Turn the volume all the way up", DeviceTool.VOLUME, has("action", "max")),
        Case("Put my phone on silent", DeviceTool.RINGER_MODE, has("mode", "silent")),
        Case("Launch the clock app", DeviceTool.OPEN_APP, has("app", "clock")),
        Case("Take a selfie", DeviceTool.TAKE_PHOTO),
        Case("Phone the dentist", DeviceTool.CALL, has("person", "dentist")),
        Case("Text Jo that dinner is at 8", DeviceTool.SEND_MESSAGE, has("person", "Jo")),
        Case("Send an email to Rosa about the school trip", DeviceTool.SEND_EMAIL, has("to", "Rosa")),
        Case("Play some Miles Davis", DeviceTool.PLAY_MUSIC, has("query", "Miles Davis")),
        Case("Pause this", DeviceTool.MEDIA, has("action", "pause")),
        Case("Skip to the next one", DeviceTool.MEDIA, has("action", "next")),
        Case("Make the screen brighter", DeviceTool.BRIGHTNESS),
        Case("Set a timer for 25 minutes", DeviceTool.SET_TIMER, secs(1500)),
        Case("Wake me up at 7 tomorrow", DeviceTool.SET_ALARM, at(7)),
        Case("Search Amazon for running shoes", DeviceTool.SEARCH_APP),
        Case("Turn do not disturb off", DeviceTool.DO_NOT_DISTURB),
        Case("What's Priya's phone number", DeviceTool.LOOKUP_CONTACT),
        Case("Show my alarms", DeviceTool.SHOW_ALARMS),
        Case("Is my battery charging", DeviceTool.BATTERY),
    )

    private val heldOutNegatives = listOf(
        "What time did I get up on Saturday?", "Did Priya text me back?", "What's a good name for a cat?", "Who did I have lunch with on Friday?",
        "How long does it take to boil an egg?", "What did Tom ask me to send?", "Explain what a context graph is", "Where did I park?",
    )

    /** Must not reach the device agent (they're questions about the user's life, general questions, or Brain2 actions). */
    private val negatives = listOf(
        "Why did I turn down the Leeds job?", "Who is Priya?", "When did I call Daniel?", "Did I set an alarm for the flight?",
        "What did I spend money on recently?", "How is Tom connected to Rosa?", "What did Dr Okafor say about Keppra?",
        "What's the capital of Peru?", "Tell me a joke", "Write a poem about the sea", "How many grams in a pound?",
        "Who invented the telephone?", "Thanks!", "What do I need to do this week?", "Remind me to call Daniel tomorrow at 6",
        "Note that the boiler was serviced", "I've paid Priya back", "What did I say about the calendar app?",
        "Why did I stop texting Jonah?", "When is Mum's birthday?",
    )

    /** B14, or with [modelsOnly] just the models (both ways) on [heldOutModels], [heldOutModels2] and B14's own requests. */
    suspend fun b14(modelsOnly: Boolean = false, d1Only: Boolean = false) {
        val g = AppGraph.get(context)
        val now = LocalDateTime.now()
        val out = StringBuilder()
        fun line(s: String) { log(s); out.appendLine(s) }
        line("B14 device actions — ${device.size} device requests, ${negatives.size} negatives · d1 on the phone: ${g.ai.decider.isInstalled()}")

        suspend fun score(label: String, rulesOn: Boolean, d1On: Boolean, subset: List<Case>) {
            var right = 0; var wrongTool = 0; var wrongArgs = 0; var clarify = 0; var missed = 0; var routeMiss = 0
            val lat = mutableListOf<Long>()
            for (c in subset) {
                val route = g.router.route(c.request)
                if (rulesOn && route.intent != Intent.DEVICE) { routeMiss++; line("  [$label] ROUTE ${route.intent}/${route.by}: ${c.request}"); continue }
                val t0 = System.currentTimeMillis()
                val u = g.device.understand(c.request, now, useRules = rulesOn, useDecider = d1On)
                lat += System.currentTimeMillis() - t0
                when (u) {
                    is Understanding.Ready -> {
                        val p = u.plan
                        val err = if (p.tool != c.tool) "tool ${p.tool.id}" else c.check(p)
                        when { err == null -> right++; p.tool != c.tool -> { wrongTool++; line("  [$label] WRONG TOOL ${p.tool.id} (${p.engine}): ${c.request}") }
                            else -> { wrongArgs++; line("  [$label] WRONG ARGS $err (${p.engine}): ${c.request}") } }
                    }
                    is Understanding.Clarify -> { clarify++; line("  [$label] CLARIFY \"${u.question}\" (${u.engine}): ${c.request}") }
                    is Understanding.NotUnderstood -> { missed++; line("  [$label] MISSED ${u.reason}: ${c.request}") }
                }
            }
            val n = subset.size
            val sorted = lat.sorted()
            line("[$label] exact tool+args ${right}/$n (${right * 100 / n}%) · wrong tool $wrongTool · wrong args $wrongArgs · asked $clarify · not understood $missed" +
                (if (rulesOn) " · routed elsewhere $routeMiss" else "") + " · understand p50 ${sorted.getOrNull(sorted.size / 2)} ms p90 ${sorted.getOrNull(sorted.size * 9 / 10)} ms")
        }

        if (d1Only) {
            score("models-held-out d1+lfm3", rulesOn = false, d1On = true, subset = heldOutModels)
            score("models-held-out-2 d1+lfm3", rulesOn = false, d1On = true, subset = heldOutModels2)
            score("b14 d1+lfm3", rulesOn = false, d1On = true, subset = device)
            return
        }
        if (modelsOnly) {
            score("models-held-out lfm3", rulesOn = false, d1On = false, subset = heldOutModels)
            score("models-held-out d1+lfm3", rulesOn = false, d1On = true, subset = heldOutModels)
            score("models-held-out-2 lfm3", rulesOn = false, d1On = false, subset = heldOutModels2)
            score("models-held-out-2 d1+lfm3", rulesOn = false, d1On = true, subset = heldOutModels2)
            score("b14 lfm3", rulesOn = false, d1On = false, subset = device)
            score("b14 d1+lfm3", rulesOn = false, d1On = true, subset = device)
            return
        }
        score("pipeline", rulesOn = true, d1On = true, subset = device)

        var leaks = 0
        for (q in negatives) {
            val r = g.router.route(q)
            if (r.intent == Intent.DEVICE) { leaks++; line("  [negatives] ROUTED TO DEVICE (${r.by}): $q") }
        }
        line("[negatives] wrongly routed to DEVICE: $leaks/${negatives.size}")

        score("lfm3-only", rulesOn = false, d1On = false, subset = device)
        score("d1+lfm3", rulesOn = false, d1On = true, subset = device)
        score("held-out", rulesOn = true, d1On = true, subset = heldOut)
        score("models-held-out lfm3", rulesOn = false, d1On = false, subset = heldOutModels)
        score("models-held-out d1+lfm3", rulesOn = false, d1On = true, subset = heldOutModels)
        var hoLeaks = 0
        for (q in heldOutNegatives) {
            val r = g.router.route(q)
            if (r.intent == Intent.DEVICE) { hoLeaks++; line("  [held-out negatives] ROUTED TO DEVICE (${r.by}): $q") }
        }
        line("[held-out negatives] wrongly routed to DEVICE: $hoLeaks/${heldOutNegatives.size}")
        File(context.getExternalFilesDir(null), "b14.txt").writeText(out.toString())
        line("B14 done → ${File(context.getExternalFilesDir(null), "b14.txt")}")
    }
}
