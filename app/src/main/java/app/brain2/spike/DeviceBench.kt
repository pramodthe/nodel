package app.brain2.spike

import android.content.Context
import app.brain2.AppGraph
import app.brain2.agent.Intent
import app.brain2.agent.device.DevicePlan
import app.brain2.agent.device.DeviceTool
import app.brain2.agent.device.Understanding
import app.brain2.trace.Experiment
import kotlinx.coroutines.delay
import java.io.File
import java.time.LocalDateTime

/**
 * B14 — device actions and routing (spec/agent-architecture.md §8). Nothing is executed: each request goes through
 * the router and the device agent's understanding + validation only.
 *  - Device cases: exact tool + key arguments (after on-phone resolution).
 *  - Negative cases (memory, general, Brain2 actions): must never be routed to DEVICE (a wrong execution would be worse
 *    than a missed one).
 * Three configurations: the full pipeline (rules first), Needle + LLM without rules, and the on-device LLM alone, so
 * each engine's own accuracy is visible.
 *
 * With Opik running (debug build, `adb reverse tcp:5173 tcp:5173`, docs/tracing.md) each configuration is also an Opik
 * experiment: one trace per case (router, Needle/Qwen calls, validator), scored `exact`, `tool_correct`, `args_correct`,
 * `route_correct` and, for negatives, `no_device_leak`.
 */
class DeviceBench(private val context: Context, private val log: (String) -> Unit) {
    /** An argument check: [f] gets the plan and returns null when right, else what was wrong; [desc] is shown in Opik. */
    private class Check(val desc: String, val f: (DevicePlan) -> String?)
    private data class Case(val request: String, val tool: DeviceTool?, val check: Check = Check("") { null })

    private fun has(key: String, want: String) = Check("$key ~ '$want'") { p ->
        val v = p.text[key].orEmpty()
        if (v.contains(want, ignoreCase = true)) null else "$key='$v' (want ~'$want')"
    }
    private fun at(h: Int, m: Int = 0) = Check("at $h:${"%02d".format(m)}") { p -> if (p.at?.hour == h && p.at.minute == m) null else "at=${p.at} (want $h:${"%02d".format(m)})" }
    private fun secs(s: Int) = Check("seconds = $s") { p -> if (p.seconds == s) null else "seconds=${p.seconds} (want $s)" }
    private fun both(vararg cs: Check) = Check(cs.joinToString(", ") { it.desc }) { p -> cs.firstNotNullOfOrNull { it.f(p) } }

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

    /** [part]: all | pipeline | needle | llm | held — each part appends its lines to b14.txt as it goes. */
    suspend fun b14(part: String = "all") {
        val g = AppGraph.get(context)
        val now = LocalDateTime.now()
        val file = File(context.getExternalFilesDir(null), "b14.txt")
        fun line(s: String) { log(s); file.appendText(s + "\n") }
        fun on(p: String) = part == "all" || part == p
        line("---- B14 part=$part at $now")
        line("B14 device actions — ${device.size} device requests, ${negatives.size} negatives · Needle installed: ${g.ai.needle.isInstalled()} · LLM installed: ${g.ai.local.isInstalled()}")

        fun meta(rulesOn: Boolean, needleOn: Boolean) = mapOf("bench" to "B14", "rules" to rulesOn, "needle" to needleOn,
            "needle_threshold" to app.brain2.ai.Needle.CONFIDENT, "needle_installed" to g.ai.needle.isInstalled(),
            "llm" to g.ai.onDeviceModelName(), "device" to android.os.Build.MODEL, "app_version" to app.brain2.BuildConfig.VERSION_NAME)

        suspend fun score(label: String, dataset: String, rulesOn: Boolean, needleOn: Boolean, subset: List<Case>) {
            var right = 0; var wrongTool = 0; var wrongArgs = 0; var clarify = 0; var missed = 0; var routeMiss = 0
            val lat = mutableListOf<Long>()
            val exp = Experiment.start(dataset, label, meta(rulesOn, needleOn),
                subset.map { it.request to mapOf("request" to it.request, "expected_tool" to it.tool?.id, "expected_args" to it.check.desc.ifEmpty { null }) })
            for (c in subset) exp.case(c.request, mapOf("request" to c.request, "expected_tool" to c.tool?.id, "expected_args" to c.check.desc.ifEmpty { null }, "config" to label)) { s ->
                val route = g.router.route(c.request)
                if (rulesOn) s.score("route_correct", if (route.intent == Intent.DEVICE) 1.0 else 0.0, "${route.intent} by ${route.by}")
                if (rulesOn && route.intent != Intent.DEVICE) {
                    routeMiss++; line("  [$label] ROUTE ${route.intent}/${route.by}: ${c.request}")
                    s.output("outcome" to "routed elsewhere", "intent" to route.intent, "by" to route.by)
                    s.score("exact", 0.0, "routed to ${route.intent} by ${route.by}")
                    return@case
                }
                val t0 = System.currentTimeMillis()
                val u = g.device.understand(c.request, now, useRules = rulesOn, useNeedle = needleOn)
                lat += System.currentTimeMillis() - t0
                s.meta("understand_ms" to lat.last())
                when (u) {
                    is Understanding.Ready -> {
                        val p = u.plan
                        val err = if (p.tool != c.tool) "tool ${p.tool.id}" else c.check.f(p)
                        s.output("outcome" to if (err == null) "right" else if (p.tool != c.tool) "wrong tool" else "wrong args",
                            "tool" to p.tool.id, "args" to p.text, "at" to p.at?.toString(), "seconds" to p.seconds, "engine" to p.engine).tag("engine:${p.engine}")
                        s.score("tool_correct", if (p.tool == c.tool) 1.0 else 0.0, if (p.tool != c.tool) "got ${p.tool.id}" else null)
                        if (p.tool == c.tool) s.score("args_correct", if (err == null) 1.0 else 0.0, err)
                        s.score("exact", if (err == null) 1.0 else 0.0, err)
                        when { err == null -> right++; p.tool != c.tool -> { wrongTool++; line("  [$label] WRONG TOOL ${p.tool.id} (${p.engine}): ${c.request}") }
                            else -> { wrongArgs++; line("  [$label] WRONG ARGS $err (${p.engine}): ${c.request}") } }
                    }
                    is Understanding.Clarify -> {
                        clarify++; line("  [$label] CLARIFY \"${u.question}\" (${u.engine}): ${c.request}")
                        s.output("outcome" to "asked", "question" to u.question, "engine" to u.engine).tag("engine:${u.engine}")
                        s.score("tool_correct", 0.0, "asked instead"); s.score("exact", 0.0, "asked: ${u.question}")
                    }
                    is Understanding.NotUnderstood -> {
                        missed++; line("  [$label] MISSED ${u.reason}: ${c.request}")
                        s.output("outcome" to "not understood", "reason" to u.reason)
                        s.score("tool_correct", 0.0, "not understood"); s.score("exact", 0.0, u.reason)
                    }
                }
            }
            val n = subset.size
            val sorted = lat.sorted()
            line("[$label] exact tool+args ${right}/$n (${right * 100 / n}%) · wrong tool $wrongTool · wrong args $wrongArgs · asked $clarify · not understood $missed" +
                (if (rulesOn) " · routed elsewhere $routeMiss" else "") + " · understand p50 ${sorted.getOrNull(sorted.size / 2)} ms p90 ${sorted.getOrNull(sorted.size * 9 / 10)} ms")
        }

        /** Router only: none of [qs] may reach the device agent. Returns how many did. */
        suspend fun leaks(label: String, dataset: String, qs: List<String>): Int {
            var leaks = 0
            val exp = Experiment.start(dataset, label, meta(true, true), qs.map { it to mapOf("request" to it, "expected" to "not DEVICE") })
            for (q in qs) exp.case(q, mapOf("request" to q, "expected" to "not DEVICE", "config" to label)) { s ->
                val r = g.router.route(q)
                val leak = r.intent == Intent.DEVICE
                s.output("intent" to r.intent, "by" to r.by).tag("route:${r.by}")
                s.score("no_device_leak", if (leak) 0.0 else 1.0, if (leak) "routed to DEVICE by ${r.by}" else null)
                if (leak) { leaks++; line("  [$label] ROUTED TO DEVICE (${r.by}): $q") }
            }
            return leaks
        }

        if (on("pipeline")) {
        score("pipeline", "b14-device", rulesOn = true, needleOn = true, subset = device)
        line("[negatives] wrongly routed to DEVICE: ${leaks("negatives", "b14-negatives", negatives)}/${negatives.size}")
        }

        if (on("needle")) score("needle+llm (no rules)", "b14-device", rulesOn = false, needleOn = true, subset = device)
        if (on("llm")) score("llm-only", "b14-device", rulesOn = false, needleOn = false, subset = device)
        if (!on("held")) { line("B14 part $part done → $file"); return }
        score("held-out", "b14-held-out", rulesOn = true, needleOn = true, subset = heldOut)
        line("[held-out negatives] wrongly routed to DEVICE: ${leaks("held-out negatives", "b14-held-out-negatives", heldOutNegatives)}/${heldOutNegatives.size}")
        line("B14 part $part done → $file")
    }
}
