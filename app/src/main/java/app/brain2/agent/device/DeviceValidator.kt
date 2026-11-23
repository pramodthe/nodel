package app.brain2.agent.device

import app.brain2.agent.DateResolver
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Model proposes, code verifies (design.md §9.2): every device call — from rules, Needle, the on-device LLM or the
 * cloud — passes through here. Required arguments are checked, dates and durations are resolved on the phone (models
 * copy phrases; they never compute dates), and anything unclear becomes one short question instead of a guess.
 */
object DeviceValidator {
    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
    private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)

    fun validate(c: DeviceCall, now: LocalDateTime = LocalDateTime.now()): Understanding {
        fun ask(q: String) = Understanding.Clarify(q, c.engine)
        fun ready(summary: String, detail: String? = null, at: LocalDateTime? = null, end: LocalDateTime? = null, day: LocalDate? = null,
                  seconds: Int? = null, text: Map<String, String?> = emptyMap(), asReminder: Boolean = false, tier: Tier = c.tool.tier) =
            Understanding.Ready(DevicePlan(c.tool, c.engine, tier, summary, detail, at, end, day, seconds,
                text.mapNotNull { (k, v) -> v?.let { k to it } }.toMap(), asReminder))

        return when (c.tool) {
            DeviceTool.FLASHLIGHT_ON -> ready("Turn on the flashlight")
            DeviceTool.FLASHLIGHT_OFF -> ready("Turn off the flashlight")
            DeviceTool.SET_TIMER -> {
                val s = DeviceRules.parseDuration(c.arg("duration")) ?: return ask("How long should the timer be?")
                ready("Set a timer for ${duration(s)}", c.arg("label")?.let { "For ${it.trimStart()}" }, seconds = s, text = mapOf("label" to c.arg("label")))
            }
            DeviceTool.SET_ALARM -> {
                val phrase = c.arg("time") ?: c.arg("datetime") ?: return ask("What time should the alarm ring?")
                val at = alarmTime(phrase, now) ?: return ask("What time should the alarm ring?")
                val asReminder = nextOccurrence(at.toLocalTime(), now) != at
                if (asReminder) ready("Remind you ${whenText(at, now)}", "Clock alarms can only ring at the next ${at.format(TIME).lowercase()}, so Brain2 will remind you instead.",
                    at = at, text = mapOf("label" to (c.arg("label") ?: "Alarm")), asReminder = true, tier = Tier.T1)
                else ready("Set an alarm for ${whenText(at, now)}", c.arg("label"), at = at, text = mapOf("label" to c.arg("label")))
            }
            DeviceTool.SHOW_ALARMS -> ready("Open your alarms")
            DeviceTool.CREATE_EVENT -> {
                val title = c.arg("title") ?: return ask("What should the event be called?")
                val w = c.arg("datetime") ?: return ask("When is \"$title\"?")
                val start = startOf(w, now) ?: return ask("What time is \"$title\"?")
                if (start.isBefore(now.minusMinutes(1))) return ask("That time has passed. When is \"$title\"?")
                val mins = (DeviceRules.parseDuration(c.arg("duration")) ?: 3600) / 60
                val end = start.plusMinutes(mins.toLong())
                val place = c.arg("place")
                ready("Add to calendar: $title", "${whenText(start, now)} – ${end.format(TIME).lowercase()}" + (place?.let { " · $it" } ?: ""),
                    at = start, end = end, text = mapOf("title" to title, "place" to place))
            }
            DeviceTool.READ_CALENDAR -> { val d = dayOf(c.arg("day"), now); ready("Your calendar ${dayWord(d, now)}", day = d) }
            DeviceTool.FREE_TIME -> {
                val d = dayOf(c.arg("day"), now)
                val s = DeviceRules.parseDuration(c.arg("duration")) ?: 1800
                ready("Free time ${dayWord(d, now)}", "Gaps of at least ${duration(s)} between 8 am and 8 pm", day = d, seconds = s)
            }
            DeviceTool.CREATE_CONTACT -> {
                var first = c.arg("first_name") ?: c.arg("name") ?: return ask("What's the contact's name?")
                var last = c.arg("last_name")
                if (last == null && first.contains(' ')) { last = first.substringAfter(' '); first = first.substringBefore(' ') }
                val phone = c.arg("phone_number"); val email = c.arg("email")
                ready("New contact: ${listOfNotNull(first, last).joinToString(" ")}", listOfNotNull(phone, email).joinToString(" · ").ifEmpty { null },
                    text = mapOf("first_name" to first, "last_name" to last, "phone_number" to phone, "email" to email))
            }
            DeviceTool.CALL -> {
                val p = c.arg("person") ?: return ask("Who should I call?")
                ready("Call $p", null, text = mapOf("person" to p))
            }
            DeviceTool.SEND_MESSAGE -> {
                val p = c.arg("person") ?: return ask("Who should the message go to?")
                val m = c.arg("message") ?: return ask("What should the message to $p say?")
                ready("Text $p", "“$m”", text = mapOf("person" to p, "message" to m))
            }
            DeviceTool.SEND_EMAIL -> {
                val to = c.arg("to") ?: return ask("Who should the email go to?")
                val subject = c.arg("subject"); val body = c.arg("body")
                if (subject == null && body == null) return ask("What should the email to $to say?")
                ready("Email $to", listOfNotNull(subject, body?.let { "“$it”" }).joinToString(" · "),
                    text = mapOf("to" to to, "subject" to (subject ?: ""), "body" to body))
            }
            DeviceTool.SHOW_MAP -> {
                val q = c.arg("query") ?: return ask("Which place should I show?")
                ready("Show $q on the map", text = mapOf("query" to q))
            }
            DeviceTool.DIRECTIONS -> {
                val d = c.arg("destination") ?: c.arg("query") ?: return ask("Where do you want to go?")
                val mode = when (c.arg("mode")?.lowercase()) {
                    "walking", "walk", "foot", "on foot" -> "walking"; "bicycling", "cycling", "bike" -> "bicycling"
                    "transit", "train", "bus", "public transport" -> "transit"; else -> "driving"
                }
                ready("Directions to $d", mode.replaceFirstChar { it.uppercase() }, text = mapOf("destination" to d, "mode" to mode))
            }
            DeviceTool.OPEN_WIFI -> ready("Open Wi-Fi settings", "Android doesn't let apps switch Wi-Fi themselves, so Brain2 opens the panel.")
            DeviceTool.OPEN_SETTINGS -> {
                val p = DeviceRules.panelOf((c.arg("panel") ?: "settings").lowercase())
                ready("Open ${PANEL_LABEL[p] ?: "settings"}", text = mapOf("panel" to p))
            }
            DeviceTool.MEDIA -> {
                val a = c.arg("action")?.lowercase()?.let { if (it == "resume") "play" else if (it == "stop") "pause" else if (it == "skip") "next" else it }
                if (a !in setOf("play", "pause", "next", "previous")) return ask("Play, pause, next or previous?")
                ready(when (a) { "play" -> "Play"; "pause" -> "Pause"; "next" -> "Next track"; else -> "Previous track" }, text = mapOf("action" to a))
            }
            DeviceTool.VOLUME -> {
                val a = c.arg("action")?.lowercase()?.let { if (it == "louder" || it == "increase") "up" else if (it == "quieter" || it == "decrease") "down" else it }
                if (a !in setOf("up", "down", "mute", "unmute", "max")) return ask("Volume up, down or mute?")
                ready(when (a) { "up" -> "Volume up"; "down" -> "Volume down"; "mute" -> "Mute"; "unmute" -> "Unmute"; else -> "Volume to maximum" }, text = mapOf("action" to a))
            }
            DeviceTool.OPEN_APP -> {
                val app = c.arg("app") ?: return ask("Which app?")
                ready("Open $app", text = mapOf("app" to app))
            }
            DeviceTool.TAKE_PHOTO -> ready("Take a photo", "It's stored as a note, organised on this phone.")
        }
    }

    private val PANEL_LABEL = mapOf("wifi" to "Wi-Fi settings", "bluetooth" to "Bluetooth settings", "internet" to "internet settings",
        "volume" to "volume controls", "nfc" to "NFC settings", "battery" to "battery settings", "display" to "display settings",
        "location" to "location settings", "settings" to "settings")

    private val WORD_HOURS = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")

    /**
     * Spoken times → what DateResolver reads: "quarter past six" → "at 6:15", "half seven" → "at 7:30",
     * "seven thirty" → "at 7:30", "6" → "at 6".
     */
    internal fun spoken(phrase: String): String {
        var s = phrase.lowercase().trim()
        WORD_HOURS.forEachIndexed { i, w -> s = s.replace(Regex("\\b$w\\b"), "${i + 1}") }
        s = s.replace(Regex("\\b(?:a )?quarter past (\\d{1,2})\\b")) { "${it.groupValues[1]}:15" }
            .replace(Regex("\\bhalf past (\\d{1,2})\\b")) { "${it.groupValues[1]}:30" }
            .replace(Regex("\\b(?:a )?quarter to (\\d{1,2})\\b")) { m -> val h = m.groupValues[1].toInt(); "${if (h == 1) 12 else h - 1}:45" }
            .replace(Regex("\\bhalf (\\d{1,2})\\b(?!:)")) { "${it.groupValues[1]}:30" }
            .replace(Regex("\\b(\\d{1,2}) o'?clock\\b")) { it.groupValues[1] }
            .replace(Regex("\\b(\\d{1,2}) (thirty|fifteen|forty[ -]five)\\b")) { m ->
                "${m.groupValues[1]}:" + when { m.groupValues[2] == "thirty" -> "30"; m.groupValues[2] == "fifteen" -> "15"; else -> "45" } }
        // A bare hour ("6", "6:30" is already fine) needs "at" for DateResolver.
        if (!Regex("\\bat \\d").containsMatchIn(s))
            Regex("(?<![\\d:])\\b(\\d{1,2})\\b(?!\\s*(?:st|nd|rd|th|am|pm|a\\.m|p\\.m|:|minutes?|mins?|hours?|days?|weeks?|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec))").find(s)?.let { m ->
                s = s.substring(0, m.range.first) + "at " + s.substring(m.range.first)
            }
        return s
    }

    /** Alarm time: "in 20 minutes" → now + 20 min; "6" or "6:30" without am/pm means the morning (alarms, unlike reminders). */
    internal fun alarmTime(phrase: String, now: LocalDateTime): LocalDateTime? {
        val p = spoken(phrase)
        Regex("^in (.+)$").matchEntire(p)?.let { m -> DeviceRules.parseDuration(m.groupValues[1])?.let { return now.plusSeconds(it.toLong()).withSecond(0).withNano(0) } }
        val r = DateResolver.resolve(p, now) ?: return null
        if (!r.hadTime) return null
        var at = r.at
        val saidEvening = Regex("(?:\\b|(?<=\\d))(?:pm|p\\.m\\.|evening|tonight|night|afternoon)\\b").containsMatchIn(p)
        val saidMorning = Regex("(?:\\b|(?<=\\d))(?:am|a\\.m\\.|morning)\\b").containsMatchIn(p)
        if (!saidEvening && !saidMorning && at.hour in 13..19 && Regex("\\b([1-7])(?::\\d{2})?\\b").containsMatchIn(p)) {
            at = at.minusHours(12)
            if (!at.isAfter(now)) at = at.plusDays(1)
        }
        return at
    }

    internal fun nextOccurrence(t: LocalTime, now: LocalDateTime): LocalDateTime =
        LocalDateTime.of(now.toLocalDate(), t).let { if (it.isAfter(now)) it else it.plusDays(1) }

    /** Models may return ISO date-times; rules and models also copy the phrase; both are resolved here. */
    internal fun startOf(w: String, now: LocalDateTime): LocalDateTime? {
        runCatching { return LocalDateTime.parse(w.trim()).withSecond(0) }
        val r = DateResolver.resolve(spoken(w), now) ?: return null
        return if (r.hadTime) r.at else null
    }

    internal fun dayOf(phrase: String?, now: LocalDateTime): LocalDate {
        if (phrase.isNullOrBlank()) return now.toLocalDate()
        runCatching { return LocalDate.parse(phrase.trim().take(10)) }
        return DateResolver.resolve(phrase, now)?.at?.toLocalDate() ?: now.toLocalDate()
    }

    fun dayWord(d: LocalDate, now: LocalDateTime) = when (d) {
        now.toLocalDate() -> "today"; now.toLocalDate().plusDays(1) -> "tomorrow"; else -> "on ${d.format(DAY)}"
    }

    fun whenText(at: LocalDateTime, now: LocalDateTime) = "${dayWord(at.toLocalDate(), now)} at ${at.format(TIME).lowercase()}"

    fun duration(s: Int): String {
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return listOfNotNull(h.takeIf { it > 0 }?.let { "$it h" }, m.takeIf { it > 0 }?.let { "$it min" }, sec.takeIf { it > 0 && h == 0 }?.let { "$it s" })
            .joinToString(" ").ifEmpty { "$s s" }
    }
}
