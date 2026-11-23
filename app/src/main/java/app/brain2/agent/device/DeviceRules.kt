package app.brain2.agent.device

/**
 * The fast path: common phone commands understood by rules, with no model call (instant, private, deterministic).
 * Anything these rules don't fully parse goes to Cactus Needle, then the on-device LLM.
 */
object DeviceRules {

    /** Lower-cases and strips politeness: "Hey Brain2, could you please turn on the torch for me?" → "turn on the torch". */
    fun norm(text: String): String {
        var s = text.lowercase().replace('’', '\'').replace('“', '"').replace('”', '"').trim()
        s = s.replace(Regex("[.!?]+$"), "").trim()
        repeat(4) {
            s = s.replace(Regex("^(?:hey|hi|ok|okay|yo)?,? ?(?:brain ?2|brain two)?,? ?"), "")
                .replace(Regex("^(?:please|pls|can you|could you|would you|will you|can u|i want you to|i need you to|i'd like you to|go ahead and|just)\\b,? ?"), "")
                .trim()
        }
        s = s.replace(Regex("(?:,? ?(?:please|pls|for me|now|thanks|thank you))+$"), "").trim()
        return s
    }

    private const val LIGHT = "(?:the |my |a )?(?:flash ?light|torch|lights?)"
    private val FLASH_ON = Regex("^(?:(?:turn|switch|put|flip) on $LIGHT|(?:turn|switch|put|flip) $LIGHT on|$LIGHT on|i need (?:some )?light|it's (?:too )?dark(?: in here)?)$")
    private val FLASH_OFF = Regex("^(?:(?:turn|switch|put|flip|shut) off $LIGHT|(?:turn|switch|put|flip|shut) $LIGHT off|$LIGHT off|kill $LIGHT)$")

    private val TIMER_A = Regex("^(?:set|start|make|create|put on)(?: me)? (?:a |an )?(.+?) timer(?: for (?:the |my )?(.+))?$")
    private val TIMER_B = Regex("^(?:set|start|make|create|put on)(?: me)? (?:a |an )?timer (?:for |of )?(.+?)(?: for (?:the |my )?(.+))?$")
    private val TIMER_C = Regex("^timer (?:for )?(.+)$")
    private val TIME_ME = Regex("^time me(?: for)? (.+)$")
    private val WANT_UP = Regex("^i (?:want|need|have|'d like) to (?:get up|wake up|be up|be woken(?: up)?)(?: (?:at|by))? (.+)$")

    private val ALARM = Regex("^(?:set|make|create|put|add)(?: me)? (?:an |a )?alarm(?: (?:for|at|on))? (.+?)(?: (?:called|labell?ed|named|for) ([a-z].*))?$")
    private val ALARM_BARE = Regex("^(?:set|make|create|add)(?: me)? (?:an |a )?alarm$")
    private val WAKE = Regex("^wake me(?: up)?(?: (?:at|by))? (.+)$")
    private val SHOW_ALARMS = Regex("^(?:show|open|list|check|see)(?: me)? (?:my |the |all )?(?:alarms?|timers?)$")

    private const val CAL = "(?:calendar|schedule|agenda|diary)"
    private val CAL_READ_A = Regex("^(?:what's|whats|what is|anything|is there anything|is anything) (?:on |in )?(?:my |the )?$CAL(?: (?:for|on))?(?: (.+))?$")
    private val CAL_READ_B = Regex("^(?:show|check|read|look at)(?: me)? (?:my |the )?$CAL(?: (?:for|on))?(?: (.+))?$")
    private val CAL_READ_C = Regex("^(?:what do i have|what have i got|do i have anything|have i got anything) (?:on |in )?(?:my |the )?$CAL(?: (?:for|on))?(?: (.+))?$")
    private val FREE_A = Regex("^(?:am i|are we) free (.+)$")
    private val FREE_C = Regex("^(?:find|get|give)(?: me)? (an? \\w+(?: and a half)?|\\d+ \\w+|half an hour|some|a bit) (?:of )?free time(?: (?:on|for))?(?: (.+))?$")
    private val FREE_B = Regex("^(?:when am i free|find (?:me )?(?:some )?free time|find (?:me )?a free slot|when do i have (?:some )?free time)(?: (?:on|for))?(?: (.+))?$")

    private val EVENT_A = Regex("^(?:add|put|schedule|create|book|set up|make)(?: an?)?(?: (?:event|meeting|appointment))?(?: (?:for|called))? (.+?) (?:to|in|on|into) (?:my |the )?$CAL(?: (?:for|on|at))?(?: (.+))?$")
    private val EVENT_B = Regex("^(?:add|create|schedule|book|make|set up) (?:an? )?(?:calendar )?(?:event|meeting|appointment)(?: (?:for|called))? (.+)$")
    private val EVENT_C = Regex("^schedule (.+)$")

    private val SETTINGS_TOGGLE = Regex("^(?:turn|switch) (?:on|off) (?:the |my )?(wi-?fi|bluetooth|nfc|location|mobile data|data|airplane mode|aeroplane mode)$|^(wi-?fi|bluetooth|nfc) (?:on|off)$")
    private val SETTINGS_OPEN = Regex("^(?:open|show|go to|take me to)(?: the| my)? (wi-?fi|bluetooth|internet|network|mobile data|volume|sound|nfc|battery|display|brightness|location|airplane mode)(?: settings| panel| options| menu)?$")
    private val SETTINGS_ALL = Regex("^(?:open|show|go to)(?: the| my)? (?:phone )?settings$")

    private val PLAY = Regex("^(?:play|resume|unpause|start)(?: the| my| some)?(?: music| song| playlist| podcast| audio| video| track)?$")
    private val PAUSE = Regex("^(?:pause|stop)(?: the| my)?(?: music| song| playback| audio| video| podcast| track)?$")
    private val NEXT = Regex("^(?:next|skip)(?: (?:this |the )?(?:song|track))?$|^(?:play )?(?:the )?next (?:song|track)$")
    private val PREV = Regex("^(?:previous|go back|last)(?: song| track)$|^(?:play )?(?:the )?previous (?:song|track)$")

    private val VOL_UPDOWN = Regex("^(?:turn|crank) (?:it |the volume |the sound |the music )?(up|down)$|^(?:turn|crank) (up|down) (?:the )?(?:volume|sound|music)$|^(?:volume|sound) (up|down)$")
    private val VOL_UP = Regex("^(?:increase|raise) (?:the )?(?:volume|sound)$|^louder$")
    private val VOL_DOWN = Regex("^(?:decrease|lower|reduce) (?:the )?(?:volume|sound)$|^(?:quieter|softer)$")
    private val VOL_MUTE = Regex("^(?:mute|silence)(?: the)?(?: volume| sound| music| media)?$")
    private val VOL_UNMUTE = Regex("^unmute(?: the)?(?: volume| sound| music| media)?$")
    private val VOL_MAX = Regex("^(?:max|maximum|full) volume$|^(?:turn|set|put) (?:the )?volume (?:all the way up|to (?:max|maximum|full))$")

    private val PHOTO = Regex("^(?:take|snap|capture|shoot)(?: me)? (?:a |an )?(?:photo|picture|pic|snapshot)(?: of .+)?$")

    private val DIRECTIONS = Regex("^(?:navigate|take me|drive me|get me|directions|give me directions|show me (?:the )?(?:way|route|directions)|how do i get|route me|find (?:the )?(?:way|route))(?: to)? (.+?)(?: (?:by|on) (car|foot|bike|bicycle|train|bus|transit|public transport)| (walking|driving|cycling))?$")
    private val MAP_A = Regex("^(?:show|find|search for|look up|where is|where's)(?: me)? (.+?) on (?:the |a )?maps?$")
    private val MAP_B = Regex("^(?:show|open|find) (.+?) in (?:google )?maps$")
    private val MAP_C = Regex("^(?:show me|find|open) (?:a |the )?map of (.+)$")

    private val CALL = Regex("^(?:call|ring|phone|dial|facetime|video call)(?: up)? (.+?)(?: (?:on speaker|now|back))?$")
    private val CALL_GIVE = Regex("^give (.+?) a (?:call|ring|bell)$")
    private val TEXT_SEP = Regex("^(?:text|message|sms|whatsapp|send (?:a )?(?:text|message|sms)(?: message)? to|write (?:a )?(?:text|message) to|tell) (.+?)(?: (?:saying|that|to say)|:|,) (.+)$")
    private val EMAIL_SUBJ = Regex("^(?:email|e-mail|mail|send an? (?:email|e-mail) to|write an? (?:email|e-mail) to) (.+?) (?:about|re|regarding|with (?:the )?subject|subject) (.+?)(?:,? (?:saying|that|and say|and tell (?:him|her|them)) (.+))?$")
    private val EMAIL_BODY = Regex("^(?:email|e-mail|mail|send an? (?:email|e-mail) to|write an? (?:email|e-mail) to) (.+?)(?: (?:saying|that|to say)|:|,) (.+)$")

    private val LET_KNOW = Regex("^let (.+?) know(?: that)? (.+)$")
    private val ASK_X = Regex("^ask (.+?) (if|whether|to) (.+)$")
    private val CONTACT_A = Regex("^(?:save|add|create|make)(?: a)?(?: new)? contact(?: for| called)? (.+?)(?:,? (?:with )?(?:the )?(?:number|phone|mobile)?:? ?([+\\d][\\d ()-]{6,}\\d))?(?:,? (?:with |and )?(?:the )?(?:email|e-mail)?:? ?([\\w.+-]+@[\\w-]+\\.[\\w.]+))?$")
    private val CONTACT_B = Regex("^(?:add|save) (.+?) (?:to|in|as) (?:my |a )?(?:contacts?|new contact)(?: with (?:the )?(?:number|phone|mobile) ([+\\d][\\d ()-]{6,}\\d))?(?:,? (?:with|and) (?:the )?(?:email|e-mail) ([\\w.+-]+@[\\w-]+\\.[\\w.]+))?$")
    /** Messages addressed through someone else's name: "let Priya know…", "tell Daniel I'm…", "ask Tom if…". */
    private val MESSAGE_VIA = Regex("^(?:let [a-z'-]+(?: [a-z'-]+)? know\\b|ask [a-z'-]+(?: [a-z'-]+)? (?:if|whether|to|what|when|where|how)\\b|tell [a-z'-]+(?: [a-z'-]+)? (?:that|i|i'm|i'll|i've|we|we're)\\b)")
    private val OPEN_APP = Regex("^(?:open|launch|start|run|fire up) (?:the |my )?(.+?)(?: app| application)?$")
    private val NOT_AN_APP = Regex("\\b(?:note|notes|memory|memories|graph|timeline|ledger|to-?dos?|reminders?|brain ?2|brief|file|door|window)\\b")

    /** Parses a complete command, or returns null when a model is needed. */
    fun parse(text: String): DeviceCall? {
        val n = norm(text)
        fun call(t: DeviceTool, vararg a: Pair<String, String?>) =
            DeviceCall(t, a.mapNotNull { (k, v) -> v?.trim()?.takeIf { it.isNotEmpty() }?.let { k to it } }.toMap(), Engine.RULES)

        if (FLASH_ON.matches(n)) return call(DeviceTool.FLASHLIGHT_ON)
        if (FLASH_OFF.matches(n)) return call(DeviceTool.FLASHLIGHT_OFF)

        for (r in listOf(TIMER_A, TIMER_B, TIMER_C, TIME_ME)) r.matchEntire(n)?.let { m ->
            val d = m.groupValues[1]
            if (parseDuration(d) != null) return call(DeviceTool.SET_TIMER, "duration" to d, "label" to m.groupValues.getOrNull(2))
        }
        if (SHOW_ALARMS.matches(n)) return call(DeviceTool.SHOW_ALARMS)
        ALARM.matchEntire(n)?.let { return call(DeviceTool.SET_ALARM, "time" to it.groupValues[1], "label" to it.groupValues[2]) }
        if (ALARM_BARE.matches(n)) return call(DeviceTool.SET_ALARM)
        WAKE.matchEntire(n)?.let { return call(DeviceTool.SET_ALARM, "time" to it.groupValues[1]) }
        WANT_UP.matchEntire(n)?.let { return call(DeviceTool.SET_ALARM, "time" to it.groupValues[1]) }

        for (r in listOf(CAL_READ_A, CAL_READ_B, CAL_READ_C)) r.matchEntire(n)?.let { return call(DeviceTool.READ_CALENDAR, "day" to it.groupValues[1]) }
        FREE_A.matchEntire(n)?.let { return call(DeviceTool.FREE_TIME, "day" to it.groupValues[1]) }
        FREE_B.matchEntire(n)?.let { return call(DeviceTool.FREE_TIME, "day" to it.groupValues[1]) }
        FREE_C.matchEntire(n)?.let { return call(DeviceTool.FREE_TIME, "duration" to it.groupValues[1].takeIf { d -> parseDuration(d) != null }, "day" to it.groupValues[2]) }

        for (r in listOf(EVENT_A, EVENT_B, EVENT_C)) r.matchEntire(n)?.let { m ->
            val tail = m.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { " " + originalTail(text, it) } ?: ""
            val parts = splitEvent(originalTail(text, m.groupValues[1]) + tail)
            if (parts.time != null) return call(DeviceTool.CREATE_EVENT, "title" to parts.title, "datetime" to parts.time,
                "duration" to parts.duration, "place" to parts.place)
        }

        SETTINGS_TOGGLE.matchEntire(n)?.let { m ->
            val what = (m.groupValues[1].ifEmpty { m.groupValues[2] })
            return if (what.startsWith("wi")) call(DeviceTool.OPEN_WIFI) else call(DeviceTool.OPEN_SETTINGS, "panel" to panelOf(what))
        }
        SETTINGS_OPEN.matchEntire(n)?.let { m ->
            val p = panelOf(m.groupValues[1])
            return if (p == "wifi") call(DeviceTool.OPEN_WIFI) else call(DeviceTool.OPEN_SETTINGS, "panel" to p)
        }
        if (SETTINGS_ALL.matches(n)) return call(DeviceTool.OPEN_SETTINGS, "panel" to "settings")

        if (PLAY.matches(n)) return call(DeviceTool.MEDIA, "action" to "play")
        if (PAUSE.matches(n)) return call(DeviceTool.MEDIA, "action" to "pause")
        if (NEXT.matches(n)) return call(DeviceTool.MEDIA, "action" to "next")
        if (PREV.matches(n)) return call(DeviceTool.MEDIA, "action" to "previous")

        VOL_UPDOWN.matchEntire(n)?.let { return call(DeviceTool.VOLUME, "action" to it.groupValues.drop(1).first { g -> g.isNotEmpty() }) }
        if (VOL_UP.matches(n)) return call(DeviceTool.VOLUME, "action" to "up")
        if (VOL_DOWN.matches(n)) return call(DeviceTool.VOLUME, "action" to "down")
        if (VOL_MUTE.matches(n)) return call(DeviceTool.VOLUME, "action" to "mute")
        if (VOL_UNMUTE.matches(n)) return call(DeviceTool.VOLUME, "action" to "unmute")
        if (VOL_MAX.matches(n)) return call(DeviceTool.VOLUME, "action" to "max")

        if (PHOTO.matches(n)) return call(DeviceTool.TAKE_PHOTO)

        DIRECTIONS.matchEntire(n)?.let { m ->
            val mode = when (m.groupValues[2].ifEmpty { m.groupValues[3] }) {
                "foot", "walking" -> "walking"; "bike", "bicycle", "cycling" -> "bicycling"
                "train", "bus", "transit", "public transport" -> "transit"; else -> "driving"
            }
            return call(DeviceTool.DIRECTIONS, "destination" to originalTail(text, m.groupValues[1]), "mode" to mode)
        }
        for (r in listOf(MAP_A, MAP_B, MAP_C)) r.matchEntire(n)?.let { return call(DeviceTool.SHOW_MAP, "query" to originalTail(text, it.groupValues[1])) }

        CALL_GIVE.matchEntire(n)?.let { return call(DeviceTool.CALL, "person" to person(text, it.groupValues[1])) }
        CALL.matchEntire(n)?.let { m ->
            val who = m.groupValues[1]
            if (!Regex("^(?:it|it a day|off|me|back)$").matches(who)) return call(DeviceTool.CALL, "person" to person(text, who))
        }
        EMAIL_SUBJ.matchEntire(n)?.let { m ->
            return call(DeviceTool.SEND_EMAIL, "to" to person(text, m.groupValues[1]), "subject" to originalTail(text, m.groupValues[2]),
                "body" to m.groupValues[3].takeIf { it.isNotEmpty() }?.let { originalTail(text, it) })
        }
        EMAIL_BODY.matchEntire(n)?.let { m ->
            val body = originalTail(text, m.groupValues[2])
            return call(DeviceTool.SEND_EMAIL, "to" to person(text, m.groupValues[1]), "subject" to subjectFrom(body), "body" to body)
        }
        TEXT_SEP.matchEntire(n)?.let { m ->
            if (!m.groupValues[1].matches(Regex("^(?:me|us)$")))
                return call(DeviceTool.SEND_MESSAGE, "person" to person(text, m.groupValues[1]), "message" to originalTail(text, m.groupValues[2]))
        }
        LET_KNOW.matchEntire(n)?.let { m ->
            if (!m.groupValues[1].matches(Regex("^(?:me|us)$")))
                return call(DeviceTool.SEND_MESSAGE, "person" to person(text, m.groupValues[1]), "message" to originalTail(text, m.groupValues[2]).replaceFirstChar { it.uppercase() })
        }
        ASK_X.matchEntire(n)?.let { m ->
            if (!m.groupValues[1].matches(Regex("^(?:me|us|you)$")))
                return call(DeviceTool.SEND_MESSAGE, "person" to person(text, m.groupValues[1]), "message" to askMessage(m.groupValues[2], originalTail(text, m.groupValues[3])))
        }
        for (r in listOf(CONTACT_A, CONTACT_B)) r.matchEntire(n)?.let { m ->
            val name = originalTail(text, m.groupValues[1]).split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            return call(DeviceTool.CREATE_CONTACT, "first_name" to name.substringBefore(' '), "last_name" to name.substringAfter(' ', "").ifBlank { null },
                "phone_number" to m.groupValues[2].ifBlank { null }, "email" to m.groupValues[3].ifBlank { null })
        }
        textWithoutSeparator(text)?.let { (who, msg) -> return call(DeviceTool.SEND_MESSAGE, "person" to who, "message" to msg) }

        OPEN_APP.matchEntire(n)?.let { m ->
            val app = m.groupValues[1]
            if (!NOT_AN_APP.containsMatchIn(app) && app.split(' ').size <= 3) return call(DeviceTool.OPEN_APP, "app" to originalTail(text, app))
        }
        return null
    }

    private val DEVICE_START = Regex("^(?:turn|switch|flip|set|start|make|create|add|put|schedule|book|call|ring|phone|dial|text|message|sms|whatsapp|email|e-mail|mail|send|navigate|take me|drive me|directions|show|find|open|launch|play|pause|resume|skip|stop|mute|unmute|volume|wake me|save|snap|take|give|draft|write|compose)\\b")
    private val DEVICE_NOUN = Regex("\\b(?:flash ?light|torch|lights?|alarm|timer|calendar|diary|schedule|agenda|meeting|appointment|event|wi-?fi|bluetooth|nfc|volume|sound|music|song|track|playlist|podcast|maps?|directions|route|contact|number|photo|picture|camera|app|settings|text|message|sms|email|e-mail|call|ring)\\b")

    /** "Find / show me / where's … my receipt, the photo of the letter, the scan…": retrieving something Brain2 stored. */
    private val RETRIEVE = Regex("^(?:find|show|where's|where is|where are|open|look up|pull up|get|bring up|dig out|search for|search|i need|i'm looking for|looking for|do i (?:still )?have|have i got)(?: me)?\\b.*\\b(?:receipts?|photos?|pictures?|pics?|letters?|documents?|docs?|scans?|pdfs?|results?|prescriptions?|invoices?|bills?|statements?|tickets?|warrant(?:y|ies)|notes?|screenshots?|reports?|forms?|contracts?|certificates?|passport|insurance|recordings?|voice notes?)\\b")

    fun isRetrieval(text: String): Boolean {
        val n = norm(text)
        return RETRIEVE.containsMatchIn(n) && !Regex("\\bon (?:the |a )?maps?$|\\bin (?:google )?maps$").containsMatchIn(n)
    }

    /** Reads like a phone command (imperative device verb + device noun), even if the rules can't fill it in. */
    fun looksLikeDevice(text: String): Boolean {
        val n = norm(text)
        if (parse(text) != null) return true
        if (isRetrieval(text)) return false
        if (Regex("^(?:call|ring|phone|dial|text|message|email|e-mail|navigate)\\b").containsMatchIn(n)) return true
        if (MESSAGE_VIA.containsMatchIn(n) && !Regex("^(?:tell|ask) (?:me|us)\\b").containsMatchIn(n)) return true
        return DEVICE_START.containsMatchIn(n) && DEVICE_NOUN.containsMatchIn(n)
    }

    fun panelOf(s: String) = when {
        s.startsWith("wi") -> "wifi"; s.startsWith("blue") -> "bluetooth"; s == "nfc" -> "nfc"
        s == "internet" || s == "network" || s.contains("data") || s.contains("airplane") || s.contains("aeroplane") -> "internet"
        s == "volume" || s == "sound" -> "volume"; s == "battery" -> "battery"; s == "display" || s == "brightness" -> "display"
        s == "location" -> "location"; else -> "settings"
    }

    // ------------------------------------------------------------------ helpers

    /** The same words as [lowerPart] but with the user's own capitalisation (names, places). */
    internal fun originalTail(original: String, lowerPart: String): String {
        val i = original.lowercase().replace('’', '\'').indexOf(lowerPart)
        return (if (i >= 0) original.substring(i, i + lowerPart.length) else lowerPart).trim().trimEnd('.', '!', '?')
    }

    /** "my mum" → "Mum"; keeps a phone number as it is. */
    internal fun person(original: String, lowerPart: String): String {
        val p = originalTail(original, lowerPart).replace(Regex("^(?i:my |the )"), "").trim()
        return if (p.any { it.isDigit() }) p else p.replaceFirstChar { it.uppercase() }
    }

    /**
     * "ask Rosa if she's free on Sunday" → "Are you free on Sunday?"; "ask Tom to send the deck" → "Can you send the deck?".
     * The user sees the message before anything is sent (T2: they send it from Messages).
     */
    internal fun askMessage(kind: String, rest: String): String {
        var r = rest.trim().trimEnd('.', '?', '!')
        if (kind == "to") return "Can you ${r.replaceFirstChar { it.lowercase() }}?"
        val swaps = listOf("(?:she|he|they)(?:'s| is| are)" to "are you", "(?:she|he|they) (?:can|could)" to "can you", "(?:she|he|they) (?:will|'ll)" to "will you",
            "(?:she|he|they) wants?" to "do you want", "(?:she|he|they) needs?" to "do you need", "(?:she|he|they) (?:has|have)" to "have you",
            "(?:she|he|they) knows?" to "do you know", "(?:she|he|they) (?:likes?|fancies|fancy)" to "do you fancy")
        for ((pat, to) in swaps) Regex("^(?i)$pat\\b").find(r)?.let { m -> r = to + r.substring(m.range.last + 1); return r.replaceFirstChar { it.uppercase() } + "?" }
        return r.replaceFirstChar { it.uppercase() } + "?"
    }

    private fun subjectFrom(body: String) = body.split(' ').take(6).joinToString(" ").trimEnd(',', '.').replaceFirstChar { it.uppercase() }

    /** "Text Daniel I'm running late" → (Daniel, I'm running late): the name is the capitalised word(s) after the verb. */
    internal fun textWithoutSeparator(original: String): Pair<String, String>? {
        val o = original.trim().trimEnd('.', '!', '?').replace(Regex("^(?i)(?:hey brain ?2,? |please |can you |could you )+"), "")
        val m = Regex("^(?i:text|message|sms|whatsapp|tell) ((?:my )?[A-Z][\\w'’-]*(?: (?!I(?:'m|’m|'ll|'ve|'d)?\\b)[A-Z][\\w'’-]*)?) (.+)$").matchEntire(o) ?: return null
        return m.groupValues[1].removePrefix("my ").replaceFirstChar { it.uppercase() } to m.groupValues[2]
    }

    data class EventParts(val title: String, val time: String?, val duration: String?, val place: String?)

    private const val MONTH = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*"
    private const val WEEKDAY = "(?:mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun)(?:day|nesday|sday|urday|rsday)?"
    private val TIME_TOKEN = Regex(
        "\\b(?:(?:on |this |next )?$WEEKDAY(?: (?:morning|afternoon|evening|night))?|today|tonight|tomorrow(?: (?:morning|afternoon|evening|night))?|" +
            "day after tomorrow|this (?:morning|afternoon|evening)|next week|in \\d+ (?:days?|weeks?)|" +
            "(?:on )?(?:the )?\\d{1,2}(?:st|nd|rd|th)?(?: of)? $MONTH|(?:on )?$MONTH \\d{1,2}(?:st|nd|rd|th)?|" +
            "(?:at |from |@ ?)?\\d{1,2}(?::\\d{2})? ?(?:am|pm|a\\.m\\.|p\\.m\\.)|at \\d{1,2}(?::\\d{2})?|(?:at )?(?:noon|midday|midnight))\\b",
        RegexOption.IGNORE_CASE)
    private val DURATION_TOKEN = Regex("\\bfor (?:\\d+(?:\\.\\d+)?|an?|one|two|three|half an?) (?:hours?|hrs?|minutes?|mins?)(?: and a half)?\\b", RegexOption.IGNORE_CASE)
    private val PLACE_TOKEN = Regex("\\b(?:at|in) ((?:the )?[A-Z][\\w'’&-]*(?: [A-Z\\d][\\w'’&-]*)*(?: (?:café|cafe|caf\\u00e9|street|road|park|station))?)")

    /** "lunch with Priya tomorrow at 1pm at Bond Street café for 2 hours" → title, time phrase, duration, place. */
    fun splitEvent(content: String): EventParts {
        var rest = content
        val times = TIME_TOKEN.findAll(rest).map { it.value }.toList()
        times.forEach { rest = rest.replaceFirst(it, " ") }
        val dur = DURATION_TOKEN.find(rest)?.value
        dur?.let { rest = rest.replaceFirst(it, " ") }
        val place = PLACE_TOKEN.find(rest)?.let { m -> rest = rest.replaceFirst(m.value, " "); m.groupValues[1] }
        val title = rest.replace(Regex("\\s+"), " ").trim().trim(',', '-')
            .replace(Regex("^(?i)(?:an? |the )"), "").replace(Regex("(?i)\\s+(?:on|at|for|from|to)$"), "").trim()
            .replaceFirstChar { it.uppercase() }
        return EventParts(title.ifBlank { "Event" }, times.joinToString(" ").takeIf { it.isNotBlank() }, dur?.removePrefix("for ")?.trim(), place)
    }

    private val WORD_NUM = mapOf("a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "fifteen" to 15, "twenty" to 20, "thirty" to 30,
        "forty" to 40, "forty five" to 45, "forty-five" to 45, "fifty" to 50, "sixty" to 60, "ninety" to 90)

    /** "10 minutes", "1 hour 30 minutes", "an hour and a half", "half an hour", "90 seconds", "ten min" → seconds. */
    fun parseDuration(s: String?): Int? {
        if (s.isNullOrBlank()) return null
        var p = s.lowercase().replace('-', ' ').replace(Regex("\\s+"), " ").trim()
        if (Regex("^(?:half an? hour|half hour|30 mins?)$").matches(p)) return 1800
        if (Regex("^(?:a )?quarter (?:of an )?hour$").matches(p)) return 900
        var total = 0.0; var found = false
        if (p.contains("and a half")) { p = p.replace("and a half", "").trim(); total += 0.5 * unitSeconds(p.split(' ').last()) }
        Regex("(\\d+(?:\\.\\d+)?|forty five|${WORD_NUM.keys.sortedByDescending { it.length }.joinToString("|")})\\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\\b").findAll(p).forEach { m ->
            val n = m.groupValues[1].toDoubleOrNull() ?: WORD_NUM[m.groupValues[1]]?.toDouble() ?: return@forEach
            total += n * unitSeconds(m.groupValues[2]); found = true
        }
        return if (found && total in 1.0..86_400.0) total.toInt() else null
    }

    private fun unitSeconds(u: String) = when {
        u.startsWith("h") -> 3600.0; u.startsWith("m") -> 60.0; u.startsWith("s") -> 1.0; else -> 0.0
    }
}
