package app.nodel.agent.device

/**
 * The fast path: common phone commands understood by rules, with no model call (instant, private, deterministic).
 * Anything these rules don't fully parse goes to the phone's models (d1, then LFM3 for the fields).
 */
object DeviceRules {

    /** Lower-cases and strips politeness: "Hey Nodel, could you please turn on the torch for me?" → "turn on the torch". */
    /**
     * Whether [text] names what [tool] acts on, for actions that are never guessed: turning off an alarm needs "alarm".
     * True for every other action.
     */
    fun namesItsObject(tool: DeviceTool, text: String): Boolean = when (tool) {
        DeviceTool.DISMISS_ALARM -> Regex("\\balarms?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
        else -> true
    }

    /**
     * Whether [text] names the action [tool] takes, in the words people use for it ("ring" or "find my phone" for ringing
     * the phone, "photo" or "camera" for a photo). d1's choice is acted on below [UNSURE] only when it does: voice mode
     * heard "Take a bow, spin, nod…" as "…not seek your head, surge.", d1 chose ringing the phone at 0.21, and the phone
     * rang at alarm volume; "Take a bowl." opened the camera at 0.28.
     *
     * @param tool The action d1 chose.
     * @param text The request.
     * @return True when the request says what the action is.
     */
    fun namesAction(tool: DeviceTool, text: String): Boolean = ACTION_WORDS[tool]?.containsMatchIn(norm(text)) ?: true

    /** Below this, d1's choice of action is used only when the request names it ([namesAction]). */
    const val UNSURE = 0.5

    private val DAYS = "today|tonight|tomorrow|monday|tuesday|wednesday|thursday|friday|saturday|sunday|weekend|week"
    private val ACTION_WORDS: Map<DeviceTool, Regex> = mapOf(
        DeviceTool.FLASHLIGHT_ON to "flash|torch|light", DeviceTool.FLASHLIGHT_OFF to "flash|torch|light", DeviceTool.FLASHLIGHT_LEVEL to "flash|torch|light|bright",
        DeviceTool.SET_TIMER to "timer|countdown|minute|second|hour", DeviceTool.SET_ALARM to "alarm|wake|get up",
        DeviceTool.SHOW_ALARMS to "alarm|timer", DeviceTool.DISMISS_ALARM to "alarm", DeviceTool.SNOOZE_ALARM to "alarm|snooze",
        DeviceTool.CREATE_EVENT to "calendar|event|meeting|appointment|schedule|diary|book|$DAYS",
        DeviceTool.READ_CALENDAR to "calendar|event|meeting|appointment|schedule|diary|plans|on|$DAYS",
        DeviceTool.MOVE_EVENT to "calendar|event|meeting|appointment|move|reschedule|push|$DAYS",
        DeviceTool.DELETE_EVENT to "calendar|event|meeting|appointment|cancel|delete|remove",
        DeviceTool.FREE_TIME to "free|busy|available|time",
        DeviceTool.CREATE_CONTACT to "contact|number|save|add", DeviceTool.LOOKUP_CONTACT to "contact|number|email|address|phone",
        DeviceTool.CALL to "call|ring|phone|dial", DeviceTool.SEND_MESSAGE to "text|message|sms|whatsapp|tell|send|let \\w+ know|ask",
        DeviceTool.SEND_EMAIL to "e-?mail|mail", DeviceTool.SHOW_MAP to "map|where|show|find",
        DeviceTool.DIRECTIONS to "direction|take me|navigate|way|route|get to|go to|drive|walk|home",
        DeviceTool.OPEN_WIFI to "wi-?fi|internet|network", DeviceTool.OPEN_SETTINGS to "setting|bluetooth|display|storage|location|privacy|battery",
        DeviceTool.MEDIA to "play|pause|skip|next|previous|resume|stop|music|song|track|podcast",
        DeviceTool.PLAY_MUSIC to "play|put on|music|song|track|playlist|album|listen",
        DeviceTool.VOLUME to "volume|louder|quieter|loud|quiet|up|down|mute", DeviceTool.OPEN_APP to "open|launch|start|app",
        DeviceTool.TAKE_PHOTO to "photo|picture|pic|snap|selfie|camera", DeviceTool.RECORD_VIDEO to "video|record|film|camera",
        DeviceTool.OPEN_WEBSITE to "website|site|web|\\.com|\\.org|\\.co|open|go to",
        DeviceTool.SEARCH_APP to "search|look up|look for|find|google|youtube|spotify|amazon|wikipedia|play store",
        DeviceTool.VIBRATE to "vibrat|buzz", DeviceTool.RING to "ring|find (?:my )?phone|where(?:'s| is) my phone|lost",
        DeviceTool.RINGER_MODE to "silent|silence|vibrat|ring|sound|mute", DeviceTool.BATTERY to "battery|charge|charging|power",
        DeviceTool.SHARE_TEXT to "share|send", DeviceTool.COPY_TEXT to "copy|clipboard",
        DeviceTool.DO_NOT_DISTURB to "disturb|dnd|focus|quiet", DeviceTool.BRIGHTNESS to "bright|dim|screen",
        DeviceTool.AUTO_ROTATE to "rotat|landscape|portrait", DeviceTool.SHARE_LOCATION to "location|where i am|share",
    ).mapValues { Regex("\\b(?:${it.value})") }

    /**
     * The whole request a bare "Turn off." or "Switch it on" means right after a phone action that can be turned on and off
     * ([last]: the flashlight, Do Not Disturb); null for anything else.
     */
    fun followOn(text: String, last: DeviceTool?): String? {
        val m = Regex("^(?:please )?(?:(?:turn|switch) )?(?:it |that )?(on|off)(?: again)?(?: please)?$").matchEntire(norm(text)) ?: return null
        val on = m.groupValues[1] == "on"
        return when (last) {
            DeviceTool.FLASHLIGHT_ON, DeviceTool.FLASHLIGHT_OFF, DeviceTool.FLASHLIGHT_LEVEL -> if (on) "Turn on the flashlight" else "Turn off the flashlight"
            DeviceTool.DO_NOT_DISTURB -> if (on) "Turn on Do Not Disturb" else "Turn off Do Not Disturb"
            else -> null
        }
    }

    fun norm(text: String): String {
        var s = text.lowercase().replace('’', '\'').replace('“', '"').replace('”', '"').trim()
        s = s.replace(Regex("[.!?]+$"), "").trim()
        repeat(4) {
            s = s.replace(Regex("^(?:hey|hi|ok|okay|yo)?,? ?(?:nodel)?,? ?"), "")
                .replace(Regex("^(?:please|pls|can you|could you|would you|will you|can u|i want you to|i need you to|i'd like you to|go ahead and|just)\\b,? ?"), "")
                .trim()
        }
        s = s.replace(Regex("(?:,? ?(?:please|pls|for me|now|thanks|thank you))+$"), "").trim()
        return s
    }

    private const val LIGHT = "(?:the |my |a )?(?:flash ?light|torch|lights?)"
    private val FLASH_ON = Regex("^(?:(?:turn|switch|put|flip) on $LIGHT|(?:turn|switch|put|flip) $LIGHT on|$LIGHT on|i need (?:some )?light|it's (?:too )?dark(?: in here)?)$")
    private val FLASH_OFF = Regex("^(?:(?:turn|switch|put|flip|shut) off $LIGHT|(?:turn|switch|put|flip|shut) $LIGHT off|$LIGHT off|kill $LIGHT)$")

    // ---- the phone itself: find it, buzz it, its sound mode and volumes, battery, Do Not Disturb, screen
    private const val PHONE = "(?:my |the )?(?:phone|mobile|device)"
    private val FIND_PHONE = Regex("^(?:find|locate) $PHONE$|^(?:ring|beep|sound) $PHONE$|^where(?:'s| is) $PHONE$|^make $PHONE (?:ring|beep)$|^i can't find $PHONE$")
    private val VIBRATE = Regex("^(?:vibrate|buzz)(?: $PHONE)?(?: for (.+))?$|^make $PHONE (?:vibrate|buzz)(?: for (.+))?$")
    private val RINGER = Regex("^(?:put|set|switch|turn) $PHONE (?:on|to|into) (silent|vibrate|vibration|ring|sound|normal|loud)(?: mode)?$" +
        "|^(silent|vibrate|ring|sound|normal) mode(?: on)?$|^(?:turn|switch|go) (?:on |to )?(silent|vibrate|ring) mode$")
    private val SILENCE = Regex("^(?:silence|mute|quiet) $PHONE$|^(?:turn|switch) (?:the |my )?ringer off$|^(?:turn|switch) off (?:the |my )?ringer$")
    private val UNSILENCE = Regex("^(?:unmute|unsilence) $PHONE$|^(?:turn|switch) (?:the |my )?ringer (?:back )?on$|^(?:turn|switch) on (?:the |my )?ringer$")
    private const val SOUND = "(ringtone|ringer|ring|alarm|alarms|notification|notifications|call|calls)"
    private val VOL_SOUND_A = Regex("^(?:turn|crank|put|set) (?:the |my )?$SOUND (?:volume |sound )?(up|down|to max|to maximum|to full|all the way up)$")
    private val VOL_SOUND_B = Regex("^(?:turn|crank) (up|down) (?:the |my )?$SOUND(?: volume| sound)?$")
    private val VOL_SOUND_C = Regex("^(mute|silence|unmute|louder|quieter|increase|raise|decrease|lower|reduce) (?:the |my )?$SOUND(?: volume| sound)?$")
    private val VOL_SOUND_D = Regex("^$SOUND volume (up|down|max)$")
    private val BATTERY = Regex("^(?:how much|what's my|whats my|what is my|check(?: my| the)?|show(?: me)?(?: my| the)?|what's the|what is the) battery(?: level| left| life| percentage| status| percent)?$" +
        "|^how much battery(?: do i have| have i got| is left| left| does my phone have)?$|^is (?:my |the )?(?:phone|battery) charging$|^(?:battery|battery level|battery status)$" +
        "|^how (?:charged|full) is (?:my |the )?(?:phone|battery)$")
    // Looser: a short question now about the battery or charging ("how charged is my phone right now?"), not about the past.
    private val BATTERY_NOW = Regex("^(?:how|what's|whats|what is|is|check|tell me)\\b.{0,30}\\b(?:battery|charged|charging)\\b.{0,25}$")
    private val PAST = Regex("\\b(?:was|were|did|yesterday|last|ago|used to)\\b")
    private val DND = Regex("^(?:(?:turn|switch|put) (?:on |off )?|enable |disable |start |stop |end |activate |deactivate )?(?:the )?(?:do not disturb|dnd)(?: mode)?(?: (?:on|off))?(?: (?:until|till|for) .+)?$" +
        "|^don'?t disturb me(?: (?:until|till|for) .+)?$")
    private val BRIGHTNESS = Regex("^(?:turn|make|set|put) (?:the |my )?(?:screen |display )?brightness (?:up|down|to .+|all the way up|all the way down)$" +
        "|^(?:turn |make )?(?:the |my )?(?:screen|display) (?:brighter|dimmer|darker)$|^(?:brighter|dimmer|darker) screen$" +
        "|^(?:increase|raise|decrease|lower|reduce) (?:the |my )?(?:screen )?brightness$|^(?:max|maximum|full|min|minimum|lowest|highest) brightness$|^brightness (?:to )?.+$")
    private val ROTATE = Regex("^(?:turn|switch) (?:on|off) (?:the )?(?:auto[ -]?rotat(?:e|ion)|screen rotation|rotation)$" +
        "|^(?:turn|switch) (?:the )?(?:auto[ -]?rotat(?:e|ion)|screen rotation|rotation) (?:on|off)$|^(?:lock|unlock) (?:the )?(?:screen )?(?:rotation|orientation)$" +
        "|^(?:enable|disable) auto[ -]?rotat(?:e|ion)$")
    private val TORCH_LEVEL = Regex("^(?:dim|brighten) $LIGHT$|^(?:make|turn|set) $LIGHT (?:brighter|dimmer|lower|higher|up|down|(?:to |on )?(?:low|medium|high|max|maximum|full|\\d{1,3} ?%))$" +
        "|^$LIGHT (?:to |on )?(?:low|medium|high|max|\\d{1,3} ?%)$")
    private val DISMISS = Regex("^(?:cancel|dismiss|delete|remove|turn off|switch off|stop|disable|kill) (?:my |the )?(?:(\\d{1,2}(?::\\d{2})?(?: ?[ap]\\.?m\\.?)?|morning|next) )?alarm(?: (?:for|at|set for) (.+))?$" +
        "|^(?:turn|switch) (?:my |the )?(?:(\\d{1,2}(?::\\d{2})?(?: ?[ap]\\.?m\\.?)?|morning|next) )?alarm off$")
    private val SNOOZE = Regex("^snooze(?: (?:the |my |this )?alarm)?(?: (?:for|by) (.+))?$")
    private val VIDEO = Regex("^(?:record|take|shoot|film|capture|make)(?: me)? (?:a )?video(?: of .+)?$|^start (?:recording|filming)(?: a video)?$")
    private const val MUSIC_APP = "spotify|youtube music|yt music|apple music|deezer|soundcloud|amazon music|tidal"
    private val MUSIC_ON = Regex("^(?:play|put on|listen to) (.+?) (?:on|in|from|with) ($MUSIC_APP)$")
    private val MUSIC = Regex("^(?:play|put on) (?:the )?(?:song |album |artist |playlist |track )?(.+)$")
    private val NOT_MUSIC = Regex("^(?:a |the |some )?(?:game|games|video|videos|movie|film|music|something|it|that|this)\\b")
    private val SHARE_LOC = Regex("^(?:share|send) (?:my )?(?:current )?location (?:with|to) (.+)$|^send (.+?) my (?:current )?location$|^(?:tell|show|let) (.+?)(?: know)? where i am$|^(?:text|message|sms|whatsapp) (.+?) (?:where i am|my (?:current )?location)$")
    private val SHARE_THIS = Regex("^(?:share|send) (this|that|it|the answer|the last answer|your answer|this note|that note)(?: (?:with|to) (.+))?$")
    private val SHARE_WITH = Regex("^share (.+?) with (.+)$")
    private val COPY = Regex("^copy (this|that|it|the answer|the last answer|your answer|the text|that text|what you said)(?: to (?:the |my )?clipboard)?$|^copy (.+?) to (?:the |my )?clipboard$")
    private val LOOKUP = Regex("^(?:what(?:'s| is)|look up|find|get|show me|give me|tell me) (.+?)(?:'s|’s) (?:phone |mobile |cell )?(number|email|email address|e-mail|contact details|details)$" +
        "|^what(?:'s| is) the (?:phone )?number for (.+)$")
    private val MOVE_EVENT = Regex("^(?:move|reschedule|push|shift|change|postpone) (?:my |the )?(.+?) (?:to|till|until|for) (.+)$")
    private val DELETE_EVENT_A = Regex("^(?:cancel|delete|remove|clear) (?:my |the )?(.+?) (?:from|in|off) (?:my |the )?$CAL_WORD$")
    private val DELETE_EVENT_B = Regex("^(?:cancel|delete|remove) (?:my |the )?(.+?) (?:event|meeting|appointment)(?: (?:on|for) (.+))?$")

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
    private const val CAL_WORD = "(?:calendar|schedule|agenda|diary)"
    private val CAL_READ_A = Regex("^(?:what's|whats|what is|anything|is there anything|is anything) (?:on |in )?(?:my |the )?$CAL(?: (?:for|on))?(?: (.+))?$")
    private val CAL_READ_B = Regex("^(?:show|check|read|look at)(?: me)? (?:my |the )?$CAL(?: (?:for|on))?(?: (.+))?$")
    private val CAL_READ_C = Regex("^(?:what do i have|what have i got|do i have anything|have i got anything) (?:on |in )?(?:my |the )?$CAL(?: (?:for|on))?(?: (.+))?$")
    private val FREE_A = Regex("^(?:am i|are we) free (.+)$")
    private val FREE_C = Regex("^(?:find|get|give)(?: me)? (an? \\w+(?: and a half)?|\\d+ \\w+|half an hour|some|a bit) (?:of )?free time(?: (?:on|for))?(?: (.+))?$")
    private val FREE_B = Regex("^(?:when am i free|find (?:me )?(?:some )?free time|find (?:me )?a free slot|when do i have (?:some )?free time)(?: (?:on|for))?(?: (.+))?$")

    /**
     * Returns the hours a part of the day in [phrase] covers, for free time: "Thursday evening" → 17 to 22, "tomorrow
     * morning" → 8 to 12, "tonight" → 17 to 23, "lunchtime" → 12 to 14, "afternoon" → 12 to 17.
     *
     * @return The first and last hour; null when [phrase] names no part of the day (the whole day, 8 to 20, is meant).
     */
    fun partOfDay(phrase: String?): Pair<Int, Int>? {
        val p = phrase?.lowercase() ?: return null
        return when {
            Regex("\\btonight\\b").containsMatchIn(p) -> 17 to 23
            Regex("\\bevening\\b").containsMatchIn(p) -> 17 to 22
            Regex("\\bmorning\\b").containsMatchIn(p) -> 8 to 12
            Regex("\\blunch(?:time)?\\b").containsMatchIn(p) -> 12 to 14
            Regex("\\bafternoon\\b").containsMatchIn(p) -> 12 to 17
            else -> null
        }
    }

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
    // Search inside an app or site: "find a kettle on Amazon", "search YouTube for lo-fi", "google flights to Rome".
    private val SEARCH_ON = Regex("^(?:search|search for|look up|look for|find|find me|play|watch|listen to|shop for|buy|browse)(?: for)? (.+?) (?:on|in|at|from) (?:the )?(${WebTargets.SEARCHABLE})(?: app| website| site)?$")
    private val SEARCH_APP_FOR = Regex("^(?:search|check)(?: on| in)? (?:the )?(${WebTargets.SEARCHABLE})(?: app| website| site)? for (.+)$")
    private val GOOGLE_IT = Regex("^google (.+)$")
    private val SEARCH_ONLINE = Regex("^(?:search|search for|look up) (.+?) online$")
    // A website: "go to youtube.com", "open bbc.co.uk in Chrome", "go to YouTube", "open the Wikipedia website".
    private val WEBSITE = Regex("^(go to|open|visit|browse to|take me to|load|bring up|pull up)(?: the)? (.+?)( website| site| web ?page| homepage)?(?: (?:in|on|with|using) (${WebTargets.BROWSER_WORDS}))?$")
    /** The second half of "open YouTube and search for lo-fi": a search with no app named. */
    private val SEARCH_BARE = Regex("^(?:search|search for|look up|look for|find|play|watch|listen to)(?: for)? (.+)$")

    private val OPEN_APP = Regex("^(?:open|launch|start|run|fire up) (?:the |my )?(.+?)(?: app| application)?$")
    private val NOT_AN_APP = Regex("\\b(?:note|notes|memory|memories|graph|timeline|ledger|to-?dos?|reminders?|nodel|brief|file|door|window)\\b")

    /** Parses a complete command, or returns null when a model is needed. */
    fun parse(text: String): DeviceCall? {
        val n = norm(text)
        fun call(t: DeviceTool, vararg a: Pair<String, String?>) =
            DeviceCall(t, a.mapNotNull { (k, v) -> v?.trim()?.takeIf { it.isNotEmpty() }?.let { k to it } }.toMap(), Engine.RULES)

        if (FLASH_ON.matches(n)) return call(DeviceTool.FLASHLIGHT_ON)
        if (FLASH_OFF.matches(n)) return call(DeviceTool.FLASHLIGHT_OFF)
        if (TORCH_LEVEL.matches(n)) return call(DeviceTool.FLASHLIGHT_LEVEL, "level" to levelWord(n, torch = true))

        // The phone itself.
        if (FIND_PHONE.matches(n)) return call(DeviceTool.RING)
        VIBRATE.matchEntire(n)?.let { m -> return call(DeviceTool.VIBRATE, "duration" to m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }) }
        RINGER.matchEntire(n)?.let { m -> return call(DeviceTool.RINGER_MODE, "mode" to m.groupValues.drop(1).first { it.isNotEmpty() }) }
        if (SILENCE.matches(n)) return call(DeviceTool.RINGER_MODE, "mode" to "silent")
        if (UNSILENCE.matches(n)) return call(DeviceTool.RINGER_MODE, "mode" to "ring")
        DISMISS.matchEntire(n)?.let { m ->
            val which = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() && it != "next" && it != "morning" }
            return call(DeviceTool.DISMISS_ALARM, "time" to which)
        }
        SNOOZE.matchEntire(n)?.let { return call(DeviceTool.SNOOZE_ALARM, "duration" to it.groupValues[1]) }
        VOL_SOUND_A.matchEntire(n)?.let { return call(DeviceTool.VOLUME, "sound" to it.groupValues[1], "action" to volumeWord(it.groupValues[2])) }
        VOL_SOUND_B.matchEntire(n)?.let { return call(DeviceTool.VOLUME, "action" to it.groupValues[1], "sound" to it.groupValues[2]) }
        VOL_SOUND_C.matchEntire(n)?.let { return call(DeviceTool.VOLUME, "action" to volumeWord(it.groupValues[1]), "sound" to it.groupValues[2]) }
        VOL_SOUND_D.matchEntire(n)?.let { return call(DeviceTool.VOLUME, "sound" to it.groupValues[1], "action" to it.groupValues[2]) }
        if (BATTERY.matches(n) || (BATTERY_NOW.matches(n) && !PAST.containsMatchIn(n))) return call(DeviceTool.BATTERY)
        if (DND.matches(n)) {
            val off = Regex("\\b(?:off|disable|stop|end|deactivate)\\b").containsMatchIn(n) && !n.startsWith("don")
            val until = Regex("\\b(until|till|for) (.+)$").find(n)?.let { m -> if (m.groupValues[1] == "for") "for " + m.groupValues[2] else m.groupValues[2] }
            return call(DeviceTool.DO_NOT_DISTURB, "mode" to if (off) "off" else "on", "until" to until)
        }
        if (BRIGHTNESS.matches(n)) return call(DeviceTool.BRIGHTNESS, "level" to levelWord(n, torch = false))
        if (ROTATE.matches(n)) return call(DeviceTool.AUTO_ROTATE, "mode" to if (Regex("\\b(?:off|lock|disable)\\b").containsMatchIn(n) && !n.contains("unlock")) "off" else "on")

        // Contacts, sharing, the clipboard.
        LOOKUP.matchEntire(n)?.let { m ->
            val who = m.groupValues[1].ifEmpty { m.groupValues[3] }
            if (!Regex("^(?:my|your|our|me)$").matches(who)) return call(DeviceTool.LOOKUP_CONTACT, "person" to person(text, who),
                "what" to when { m.groupValues[2].startsWith("e") -> "email"; m.groupValues[2] == "number" || m.groupValues[3].isNotEmpty() -> "number"; else -> null })
        }
        SHARE_LOC.matchEntire(n)?.let { m ->
            val who = m.groupValues.drop(1).first { it.isNotEmpty() }
            if (!Regex("^(?:me|us)$").matches(who)) return call(DeviceTool.SHARE_LOCATION, "person" to person(text, who))
        }
        SHARE_THIS.matchEntire(n)?.let { m -> return call(DeviceTool.SHARE_TEXT, "text" to "that", "person" to m.groupValues[2].takeIf { it.isNotEmpty() }?.let { person(text, it) }) }
        SHARE_WITH.matchEntire(n)?.let { m -> return call(DeviceTool.SHARE_TEXT, "text" to originalTail(text, m.groupValues[1]), "person" to person(text, m.groupValues[2])) }
        COPY.matchEntire(n)?.let { m -> return call(DeviceTool.COPY_TEXT, "text" to if (m.groupValues[1].isNotEmpty()) "that" else originalTail(text, m.groupValues[2])) }
        if (VIDEO.matches(n)) return call(DeviceTool.RECORD_VIDEO)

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

        // An event already in the calendar: move it, or delete it.
        MOVE_EVENT.matchEntire(n)?.let { m ->
            val what = m.groupValues[1]
            if (TIME_TOKEN.containsMatchIn(m.groupValues[2]) && !NOT_AN_APP.containsMatchIn(what) && !what.contains("alarm"))
                return call(DeviceTool.MOVE_EVENT, "title" to originalTail(text, what), "datetime" to originalTail(text, m.groupValues[2]))
        }
        DELETE_EVENT_A.matchEntire(n)?.let { m -> if (!NOT_AN_APP.containsMatchIn(m.groupValues[1])) return call(DeviceTool.DELETE_EVENT, "title" to originalTail(text, m.groupValues[1])) }
        DELETE_EVENT_B.matchEntire(n)?.let { m ->
            if (!NOT_AN_APP.containsMatchIn(m.groupValues[1])) return call(DeviceTool.DELETE_EVENT, "title" to originalTail(text, m.groupValues[1]),
                "day" to m.groupValues[2].takeIf { it.isNotEmpty() }?.let { originalTail(text, it) })
        }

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
        MUSIC_ON.matchEntire(n)?.let { m -> return call(DeviceTool.PLAY_MUSIC, "query" to originalTail(text, m.groupValues[1]), "app" to m.groupValues[2]) }

        VOL_UPDOWN.matchEntire(n)?.let { return call(DeviceTool.VOLUME, "action" to it.groupValues.drop(1).first { g -> g.isNotEmpty() }) }
        if (VOL_UP.matches(n)) return call(DeviceTool.VOLUME, "action" to "up")
        if (VOL_DOWN.matches(n)) return call(DeviceTool.VOLUME, "action" to "down")
        if (VOL_MUTE.matches(n)) return call(DeviceTool.VOLUME, "action" to "mute")
        if (VOL_UNMUTE.matches(n)) return call(DeviceTool.VOLUME, "action" to "unmute")
        if (VOL_MAX.matches(n)) return call(DeviceTool.VOLUME, "action" to "max")

        if (PHOTO.matches(n)) return call(DeviceTool.TAKE_PHOTO)

        for (r in listOf(MAP_A, MAP_B, MAP_C)) r.matchEntire(n)?.let { return call(DeviceTool.SHOW_MAP, "query" to originalTail(text, it.groupValues[1])) }
        // "Play Coldplay": music, unless it names an app or site to search ("play lo-fi on YouTube" stays a search).
        MUSIC.matchEntire(n)?.let { m ->
            val q = m.groupValues[1]
            if (!NOT_MUSIC.containsMatchIn(q) && !Regex(" (?:on|in) (?:the )?(?:${WebTargets.SEARCHABLE})(?: app| website| site)?$").containsMatchIn(q))
                return call(DeviceTool.PLAY_MUSIC, "query" to originalTail(text, q))
        }
        if (!RETRIEVE.containsMatchIn(n)) {
            SEARCH_APP_FOR.matchEntire(n)?.let { return call(DeviceTool.SEARCH_APP, "app" to it.groupValues[1], "query" to originalTail(text, it.groupValues[2])) }
            SEARCH_ON.matchEntire(n)?.let { return call(DeviceTool.SEARCH_APP, "app" to it.groupValues[2],
                "query" to originalTail(text, it.groupValues[1].replace(Regex("^(?:a |an |some |me a |me an |me some )"), ""))) }
            SEARCH_ONLINE.matchEntire(n)?.let { return call(DeviceTool.SEARCH_APP, "app" to "web", "query" to originalTail(text, it.groupValues[1])) }
            GOOGLE_IT.matchEntire(n)?.let { return call(DeviceTool.SEARCH_APP, "app" to "google", "query" to originalTail(text, it.groupValues[1])) }
        }
        WEBSITE.matchEntire(n)?.let { m ->
            val verb = m.groupValues[1]; val target = m.groupValues[2]; val saysSite = m.groupValues[3].isNotEmpty(); val browser = m.groupValues[4].ifEmpty { null }
            // "Open YouTube" stays an app; a web address, the word "website", a named browser, or "go to / visit" make it a website.
            val address = WebTargets.looksLikeAddress(target)
            val known = WebTargets.isKnownSite(target)
            if (address || (known && (saysSite || browser != null || verb != "open")))
                return call(DeviceTool.OPEN_WEBSITE, "site" to originalTail(text, target), "browser" to browser)
        }

        DIRECTIONS.matchEntire(n)?.let { m ->
            val mode = when (m.groupValues[2].ifEmpty { m.groupValues[3] }) {
                "foot", "walking" -> "walking"; "bike", "bicycle", "cycling" -> "bicycling"
                "train", "bus", "transit", "public transport" -> "transit"; else -> "driving"
            }
            return call(DeviceTool.DIRECTIONS, "destination" to originalTail(text, m.groupValues[1]), "mode" to mode)
        }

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

    /** The volume word a rule matched, as set_volume's action: "louder" → "up", "to max" → "max", "silence" → "mute". */
    private fun volumeWord(w: String) = when {
        w in setOf("up", "louder", "increase", "raise") -> "up"; w in setOf("down", "quieter", "decrease", "lower", "reduce") -> "down"
        w.contains("max") || w.contains("full") || w.contains("all the way") -> "max"; w == "unmute" -> "unmute"; else -> "mute"
    }

    /** The level asked for in a brightness or flashlight request: a percentage, or brighter / dimmer / max / min (the flashlight: high / low). */
    private fun levelWord(n: String, torch: Boolean): String {
        Regex("(\\d{1,3}) ?(?:%|percent)").find(n)?.let { return it.groupValues[1] + "%" }
        return when {
            Regex("\\b(?:max|maximum|full|highest|all the way up)\\b").containsMatchIn(n) -> if (torch) "high" else "max"
            Regex("\\b(?:min|minimum|lowest|all the way down)\\b").containsMatchIn(n) -> if (torch) "low" else "min"
            torch && Regex("\\bmedium\\b").containsMatchIn(n) -> "medium"
            torch && Regex("\\bhigh\\b").containsMatchIn(n) -> "high"
            torch && Regex("\\blow\\b").containsMatchIn(n) -> "low"
            Regex("\\b(?:dim|dimmer|darker|down|lower|decrease|reduce)\\b").containsMatchIn(n) -> if (torch) "dimmer" else "down"
            else -> if (torch) "brighter" else "up"
        }
    }

    // ------------------------------------------------------------------ several steps in one message

    /** One step of a multi-step request: its own words and the call they parse to. */
    data class Step(val text: String, val call: DeviceCall)

    private val STEP_SEP = Regex("\\s*(?:,\\s*|;\\s*|\\s)(?:and then|and also|and after that|after that|then|and)\\s+|\\s*;\\s*", RegexOption.IGNORE_CASE)
    /** Tools whose words may themselves contain "and" (a message, an email, an event title): never split those. */
    private val FREE_TEXT = setOf(DeviceTool.SEND_MESSAGE, DeviceTool.SEND_EMAIL, DeviceTool.CREATE_EVENT, DeviceTool.CREATE_CONTACT,
        DeviceTool.SHARE_TEXT, DeviceTool.COPY_TEXT, DeviceTool.PLAY_MUSIC, DeviceTool.MOVE_EVENT, DeviceTool.DELETE_EVENT)

    /**
     * "Turn on the flashlight and set a timer for five minutes" → two steps. Returns null unless the message splits
     * into 2–4 parts that the rules each understand completely; then each part runs as its own command, in order.
     * "Open Chrome and go to YouTube" becomes one step: YouTube, in Chrome.
     */
    fun steps(text: String): List<Step>? {
        val whole = parse(text)
        if (whole != null && whole.tool in FREE_TEXT) return null
        val clean = text.trim().trimEnd('.', '!', '?')
        val seps = STEP_SEP.findAll(clean).toList().take(6)
        if (seps.isEmpty()) return null
        // Try the fewest cuts first, so "an hour and a half" is only split where every part still makes sense.
        val masks = (1 until (1 shl seps.size)).sortedBy { Integer.bitCount(it) }
        for (mask in masks) {
            if (Integer.bitCount(mask) > 3) continue
            val parts = ArrayList<String>(); var from = 0
            seps.forEachIndexed { i, m -> if (mask and (1 shl i) != 0) { parts += clean.substring(from, m.range.first).trim(); from = m.range.last + 1 } }
            parts += clean.substring(from).trim()
            if (parts.any { it.isEmpty() }) continue
            val out = ArrayList<Step>()
            var ok = true
            for (p in parts) {
                val prev = out.lastOrNull()
                val c = parse(p) ?: followUp(p, prev?.call)
                if (c == null) { ok = false; break }
                val merged = prev?.let { merge(it.call, c) }
                if (merged != null) out[out.lastIndex] = Step(prev.text + " and " + p, merged) else out += Step(p, c)
            }
            if (ok && (out.size >= 2 || (out.size == 1 && parts.size >= 2))) return out
        }
        return null
    }

    /** "…and search for lo-fi" right after "open YouTube": the search belongs to that app. */
    private fun followUp(part: String, prev: DeviceCall?): DeviceCall? {
        if (prev?.tool != DeviceTool.OPEN_APP) return null
        val m = SEARCH_BARE.matchEntire(norm(part)) ?: return null
        return DeviceCall(DeviceTool.SEARCH_APP, mapOf("app" to (prev.arg("app") ?: return null), "query" to originalTail(part, m.groupValues[1])), Engine.RULES)
    }

    /** Opening a browser and then a site or a search is one action in that browser; opening an app and searching it is one search. */
    private fun merge(a: DeviceCall, b: DeviceCall): DeviceCall? {
        if (a.tool != DeviceTool.OPEN_APP) return null
        val app = a.arg("app") ?: return null
        return when {
            WebTargets.isBrowser(app) && b.tool == DeviceTool.OPEN_WEBSITE -> b.copy(args = b.args + ("browser" to app))
            WebTargets.isBrowser(app) && b.tool == DeviceTool.SEARCH_APP && b.arg("app")?.let { WebTargets.isBrowser(it) } == true ->
                b.copy(args = b.args + ("app" to "web") + ("browser" to app))
            WebTargets.isBrowser(app) && b.tool == DeviceTool.SEARCH_APP -> b.copy(args = b.args + ("browser" to app))
            b.tool == DeviceTool.SEARCH_APP && b.arg("app").equals(app, true) -> b
            // "Open Spotify and play lo-fi" plays it there; "open YouTube and play lo-fi" searches YouTube.
            b.tool == DeviceTool.PLAY_MUSIC && b.arg("app") == null ->
                if (Regex("^(?:$MUSIC_APP)$").matches(app.lowercase().trim())) b.copy(args = b.args + ("app" to app))
                else DeviceCall(DeviceTool.SEARCH_APP, mapOf("app" to app, "query" to (b.arg("query") ?: return null)), Engine.RULES)
            else -> null
        }
    }

    private val DEVICE_START = Regex("^(?:turn|switch|flip|set|start|make|create|add|put|schedule|book|call|ring|phone|dial|text|message|sms|whatsapp|email|e-mail|mail|send|navigate|take me|drive me|directions|show|find|open|launch|play|pause|resume|skip|stop|mute|unmute|volume|wake me|save|snap|take|give|draft|write|compose|shoot|drop|fire off|ping|vibrate|buzz|dim|brighten|snooze|dismiss|cancel|copy|share|record|lock|unlock|move|reschedule|delete|silence)\\b")
    private val DEVICE_NOUN = Regex("\\b(?:flash ?light|torch|lights?|alarm|timer|calendar|diary|schedule|agenda|meeting|appointment|event|wi-?fi|bluetooth|nfc|volume|sound|music|song|track|playlist|podcast|maps?|directions|route|contact|number|photo|picture|camera|app|settings|text|message|sms|email|e-mail|call|ring|battery|brightness|screen|rotation|vibrat\\w*|ringer|silent|do not disturb|dnd|location|clipboard|video)\\b")

    /** "Find / show me / where's … my receipt, the photo of the letter, the scan…": retrieving something Nodel stored. */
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
        val o = original.trim().trimEnd('.', '!', '?').replace(Regex("^(?i)(?:hey nodel,? |please |can you |could you )+"), "")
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
