package app.nodel.agent.device

import app.nodel.core.time.DateResolver
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Model proposes, code verifies: every device call — from the rules or the phone's models —
 * passes through here. Required arguments are checked, dates and durations are resolved on the phone (models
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
                if (asReminder) ready("Remind you ${whenText(at, now)}", "Clock alarms can only ring at the next ${at.format(TIME).lowercase()}, so Nodel will remind you instead.",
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
                // "Am I free on Thursday evening?": the evening's hours, not the whole day's.
                val (from, to) = DeviceRules.partOfDay(c.arg("day")) ?: (8 to 20)
                ready("Free time ${dayWord(d, now)}", "Gaps of at least ${duration(s)} between ${hour(from)} and ${hour(to)}", day = d, seconds = s,
                    text = mapOf("from" to "$from", "to" to "$to"))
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
                // "Call my parents" names two people; a short reply ("mum") is appended to the request, so drop the group word.
                val p = (c.arg("person") ?: return ask("Who should I call?")).replace(Regex("^(?i)(?:parents|folks)\\s+(?=\\S)"), "").replaceFirstChar { it.uppercase() }
                if (GROUP.matches(p)) return ask("Who exactly? Say a name, like “Mum” or “Dad”.")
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
            DeviceTool.OPEN_WIFI -> ready("Open Wi-Fi settings", "Android doesn't let apps switch Wi-Fi themselves, so Nodel opens the panel.")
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
                val sound = soundOf(c.arg("sound"))
                // "Volume up" for media, as before; "Alarm volume up", "Mute notifications" for the others.
                val which = if (sound == "media") "" else "$sound "
                val muted = if (sound == "media") "" else " " + if (sound == "notification") "notifications" else sound
                ready(when (a) { "up" -> "${which}volume up"; "down" -> "${which}volume down"; "mute" -> "mute$muted"; "unmute" -> "unmute$muted"
                    else -> "${which}volume to maximum" }.replaceFirstChar { it.uppercase() }, text = mapOf("action" to a, "sound" to sound))
            }
            DeviceTool.OPEN_APP -> {
                val app = c.arg("app") ?: return ask("Which app?")
                ready("Open $app", text = mapOf("app" to app))
            }
            DeviceTool.TAKE_PHOTO -> ready("Take a photo", "It's kept as a note, organised on this phone.")
            DeviceTool.OPEN_WEBSITE -> {
                val site = c.arg("site") ?: c.arg("url") ?: return ask("Which website?")
                val t = WebTargets.site(site) ?: return ask("What's the web address for $site?")
                val browser = c.arg("browser")?.takeIf { WebTargets.browserPackage(it) != null }
                ready("Open ${t.label}" + (browser?.let { " in ${it.replaceFirstChar { ch -> ch.uppercase() }}" } ?: ""), null,
                    text = mapOf("url" to t.url, "label" to t.label, "browser" to browser))
            }
            DeviceTool.SEARCH_APP -> {
                val q = c.arg("query") ?: return ask("What should I search for?")
                val t = WebTargets.search(c.arg("app"), q)
                val browser = c.arg("browser")?.takeIf { WebTargets.browserPackage(it) != null }
                ready("Search ${t.label} for $q", if (t.shopping) "Nodel opens the results. You choose and pay." else null,
                    text = mapOf("url" to t.url, "alt" to t.alt, "label" to t.label, "query" to q, "browser" to browser))
            }
            DeviceTool.VIBRATE -> {
                val s = (DeviceRules.parseDuration(c.arg("duration")) ?: 1).coerceIn(1, 10)
                ready("Vibrate for ${duration(s)}", seconds = s)
            }
            DeviceTool.RING -> ready("Ring your phone", "Loudly for 30 seconds, even on silent. Tap Stop to end it.")
            DeviceTool.RINGER_MODE -> {
                val m = when (c.arg("mode")?.lowercase()) {
                    "ring", "sound", "normal", "loud", "on" -> "ring"; "vibrate", "vibration", "buzz" -> "vibrate"
                    "silent", "silence", "mute", "off", "quiet" -> "silent"; else -> return ask("Ring, vibrate or silent?")
                }
                ready(when (m) { "ring" -> "Turn the ringer on"; "vibrate" -> "Put your phone on vibrate"; else -> "Put your phone on silent" }, text = mapOf("mode" to m))
            }
            DeviceTool.BATTERY -> ready("Check the battery")
            DeviceTool.DISMISS_ALARM -> {
                val at = c.arg("time")?.let { alarmTime(it, now) }
                ready(at?.let { "Turn off the ${it.format(TIME).lowercase()} alarm" } ?: "Turn off your next alarm",
                    "Your clock app may show the alarm to confirm.", at = at)
            }
            DeviceTool.SNOOZE_ALARM -> {
                val s = DeviceRules.parseDuration(c.arg("duration"))
                ready("Snooze the alarm" + (s?.let { " for ${duration(it)}" } ?: ""), "Only while an alarm is ringing.", seconds = s)
            }
            DeviceTool.RECORD_VIDEO -> ready("Record a video", "Opens the camera in video mode.")
            DeviceTool.PLAY_MUSIC -> {
                val q = c.arg("query") ?: c.arg("title") ?: return ask("What should I play?")
                val app = c.arg("app")
                ready("Play $q" + (app?.let { " on ${it.replaceFirstChar { ch -> ch.uppercase() }}" } ?: ""), text = mapOf("query" to q, "app" to app))
            }
            DeviceTool.SHARE_TEXT -> {
                val text = lastAnswerOr(c.arg("text") ?: c.arg("message"))
                val who = c.arg("person")
                ready("Share" + (who?.let { " with $it" } ?: ""), if (text == LAST) "Nodel's last answer" else "“$text”", text = mapOf("text" to text, "person" to who))
            }
            DeviceTool.COPY_TEXT -> {
                val text = lastAnswerOr(c.arg("text") ?: c.arg("message"))
                ready("Copy to the clipboard", if (text == LAST) "Nodel's last answer" else "“$text”", text = mapOf("text" to text))
            }
            DeviceTool.LOOKUP_CONTACT -> {
                val who = c.arg("person") ?: return ask("Whose details?")
                val what = when (c.arg("what")?.lowercase()) { "number", "phone", "phone number", "mobile" -> "number"; "email", "e-mail", "email address" -> "email"; else -> "both" }
                ready("Look up $who", "In your contacts, on this phone", text = mapOf("person" to who, "what" to what))
            }
            DeviceTool.FLASHLIGHT_LEVEL -> {
                val l = levelOf(c.arg("level"), setOf("low", "medium", "high", "brighter", "dimmer", "max", "min"))
                    ?.let { mapOf("max" to "high", "min" to "low")[it] ?: it } ?: return ask("Brighter or dimmer?")
                ready("Flashlight " + when (l) { "brighter", "dimmer" -> l; "low", "medium", "high" -> "on $l"; else -> "at $l%" }, text = mapOf("level" to l))
            }
            DeviceTool.DO_NOT_DISTURB -> {
                val on = when (c.arg("mode")?.lowercase()) { "on", "enable", "start", "true" -> true; "off", "disable", "stop", "false" -> false; else -> return ask("Turn Do Not Disturb on or off?") }
                val until = if (on) c.arg("until")?.let { untilTime(it, now) ?: return ask("Until when?") } else null
                ready(if (on) "Turn on Do Not Disturb" else "Turn off Do Not Disturb", until?.let { "Until ${whenText(it, now)}" }, at = until,
                    text = mapOf("mode" to if (on) "on" else "off"))
            }
            DeviceTool.BRIGHTNESS -> {
                val l = levelOf(c.arg("level"), setOf("up", "down", "max", "min", "brighter", "dimmer", "high", "low"))
                    ?.let { mapOf("brighter" to "up", "dimmer" to "down", "high" to "max", "low" to "min")[it] ?: it }
                    ?: return ask("Brighter or dimmer?")
                ready("Screen " + when (l) { "up" -> "brighter"; "down" -> "dimmer"; "max" -> "at full brightness"; "min" -> "at lowest brightness"; else -> "at $l%" }, text = mapOf("level" to l))
            }
            DeviceTool.AUTO_ROTATE -> {
                val on = when (c.arg("mode")?.lowercase()) { "on", "enable", "unlock" -> true; "off", "disable", "lock" -> false; else -> return ask("Turn auto-rotate on or off?") }
                ready(if (on) "Turn on auto-rotate" else "Turn off auto-rotate", text = mapOf("mode" to if (on) "on" else "off"))
            }
            DeviceTool.MOVE_EVENT -> {
                val title = c.arg("title") ?: return ask("Which event should I move?")
                val w = c.arg("datetime") ?: c.arg("time") ?: return ask("When should \"$title\" be instead?")
                val start = startOf(w, now) ?: dayOf(w, now).takeIf { DateResolver.resolve(w, now) != null }?.atTime(9, 0) ?: return ask("When should \"$title\" be instead?")
                if (start.isBefore(now.minusMinutes(1))) return ask("That time has passed. When should \"$title\" be?")
                ready("Move “$title”", "To ${whenText(start, now)}. It keeps its length.", at = start, text = mapOf("title" to title))
            }
            DeviceTool.DELETE_EVENT -> {
                val title = c.arg("title") ?: return ask("Which event should I delete?")
                val day = c.arg("day")?.let { dayOf(it, now) }
                ready("Delete “$title” from your calendar", day?.let { "On ${dayWord(it, now).removePrefix("on ")}" } ?: "The next one", day = day, text = mapOf("title" to title))
            }
            DeviceTool.SHARE_LOCATION -> {
                val p = c.arg("person") ?: return ask("Who should I send your location to?")
                ready("Send $p your location", "Your location is read on this phone and put in the message. You send it.", text = mapOf("person" to p))
            }
        }
    }

    /** Stands for Nodel's last answer in [DevicePlan.text] ("share that"); the chat fills it in before running. */
    const val LAST = "@last"

    private fun lastAnswerOr(text: String?): String =
        if (text == null || Regex("^(?i)(?:this|that|it|the answer|the last answer|your answer|what you said|this note|that note|the text|that text)$").matches(text.trim())) LAST else text

    internal fun soundOf(s: String?): String = when (s?.lowercase()?.trim()) {
        "ringtone", "ringer", "ring", "call", "calls", "phone" -> "ringtone"; "alarm", "alarms" -> "alarm"
        "notification", "notifications", "notification sound" -> "notification"; else -> "media"
    }

    private val LEVEL_WORDS = mapOf("maximum" to "max", "full" to "max", "minimum" to "min", "lowest" to "min", "highest" to "max",
        "dim" to "dimmer", "lower" to "dimmer", "darker" to "dimmer", "higher" to "brighter", "half" to "50")

    /** A level word from [words] (after plain synonyms: "full" → "max"), or a percentage as its number ("30%" → "30"); null if neither. */
    internal fun levelOf(s: String?, words: Set<String>): String? {
        val raw = s?.lowercase()?.trim() ?: return null
        val l = LEVEL_WORDS[raw] ?: raw
        if (l in words) return l
        return Regex("^(\\d{1,3})\\s*(?:%|percent)?$").matchEntire(l)?.groupValues?.get(1)?.toInt()?.coerceIn(1, 100)?.toString()
    }

    /** "9am", "until 9", "in 2 hours", "for an hour" → when it ends; null if it can't be read. */
    internal fun untilTime(phrase: String, now: LocalDateTime): LocalDateTime? {
        val p = phrase.lowercase().trim().removePrefix("until ").removePrefix("till ")
        // "for 2 hours" and "in 2 hours" are lengths; anything else is a clock time ("9am" is not nine minutes).
        Regex("^(?:for |in )(.+)$").matchEntire(p)?.let { m -> return DeviceRules.parseDuration(m.groupValues[1])?.let { now.plusSeconds(it.toLong()).withSecond(0).withNano(0) } }
        return alarmTime(p, now)
    }

    /** Words for several people at once: a call needs one. */
    private val GROUP = Regex("^(?i)(?:parents|folks|family|everyone|everybody|them|the kids|kids)$")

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

    /** The rules and the phone's model copy the phrase (an ISO date-time is accepted too), resolved here. */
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

    // "8 am", "12 pm", "5 pm", "11 pm".
    private fun hour(h: Int) = when { h == 0 || h == 24 -> "midnight"; h == 12 -> "12 pm"; h < 12 -> "$h am"; else -> "${h - 12} pm" }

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
