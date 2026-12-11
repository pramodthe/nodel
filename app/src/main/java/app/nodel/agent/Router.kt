package app.nodel.agent

import app.nodel.agent.device.DeviceRules
import app.nodel.agent.tasks.Agent
import app.nodel.core.ai.AiClient
import app.nodel.core.time.WorldClock

/**
 * Which agent handles a turn. SAVE: the user told Nodel something to keep
 * ("Mum's birthday is 3 March"); it becomes a note at once, with Undo.
 */
enum class Intent { DEVICE, NODEL_ACTION, MEMORY, GENERAL, HEALTH, SAVE }

/**
 * The router's deterministic part: decides most turns without a model call (every call saved is time, and the phone's
 * models are busy learning). Returns null when only a model can tell.
 */
object RouterRules {
    // "Hey Nodel, …", "OK Nodel: …", "Nodel, …": the app's name used as a wake word at the start of a message.
    private val WAKE = Regex("^\\s*(?:(?:hey|hi|hello|ok|okay|yo)[,!]?\\s+)?nodel\\b[,:!.]?\\s*", RegexOption.IGNORE_CASE)

    /**
     * Removes the app's name used as a wake word at the start of a message, so every agent reads the request itself.
     *
     * @param text What the user typed or said, e.g. "Hey Nodel, who is Priya?".
     * @return The request with its first letter capitalised, e.g. "Who is Priya?". Unchanged when nothing follows the
     *   name ("Hey Nodel" stays a greeting) or the message doesn't start with it.
     */
    fun withoutWakeWord(text: String): String {
        val m = WAKE.find(text) ?: return text
        val rest = text.substring(m.range.last + 1).trim()
        return if (rest.isEmpty()) text else rest.replaceFirstChar { it.uppercaseChar() }
    }

    private val GREETING = Regex("^(?:hi|hello|hey|hiya|yo|good (?:morning|afternoon|evening|night)|thanks|thank you|cheers|how are you|who are you|what can you do|what are you|are you there)\\b")
    private val STRONG_GENERAL = Regex("^(?:tell me (?:a|another) (?:joke|story|fun fact)|(?:write|compose)\\b|translate\\b|spell\\b|calculate\\b|convert\\b|what(?:'s| is) \\d|[\\d\\s+*/x().%-]+=?$)")
    private val WORLD = Regex("^(?:what is (?:a|an|the)\\b|what's (?:a|an|the)\\b|what are\\b|who (?:was|were|invented|wrote|discovered|painted|founded)\\b|when (?:was|did (?!i\\b|we\\b))|where (?:is|are) the\\b|how (?:many|much is|far|tall|old is|do you|does|long does it take)\\b|define\\b|explain\\b|what does .+ mean|why (?:is|are|do|does) (?:the|a|an)\\b)")
    private val FIRST_PERSON = Regex("\\b(?:i|i'm|i've|i'd|i'll|me|my|mine|myself|we|we're|we've|our|ours|us)\\b")
    /** "me" after a command verb ("time me", "wake me", "find me") is not a sign of a question about the user's life. */
    private val HELPER_ME = Regex("\\b(?:tell|give|show|help|let|teach|time|wake|find|get|take|send|bring|call|text|email|remind) me\\b")
    /** "Remember that…", "Note: …", "Add a note to…": keep it as a note. ("Remember to…" is a to-do.) */
    private val SAVE_START = Regex("^(?:please\\s+)?(?:remember(?: that\\b|\\s*:|\\s+(?!to\\b|when\\b|what\\b|who\\b|where\\b|how\\b|why\\b|which\\b|if\\b))|don't forget that\\b|note(?: that\\b|\\s*:)|note to self\\b|jot (?:this |that )?down\\b|write (?:this |that )?down\\b|(?:add|take|make|create|write|new) (?:a |an |another )?(?:quick )?note\\b|save (?:this|that)\\b|keep (?:this|that)\\b)")
    /** Chit-chat that looks like a statement ("That's great", "It's raining", "I'm tired"): not something to keep. */
    private val CHAT = Regex("^(?:it'?s|it is|that'?s|that is|this is|there'?s|i'?m|i am|ok|okay|cool|great|nice|sure|yes|no|yeah|nope|lol|haha|wow|oh|hmm|good|fine|sorry|please)\\b")
    /** A request, not a statement: an instruction or a wish ("Buy milk", "I need to call the bank", "Can you…"). */
    private val REQUEST = Regex("^(?:can|could|would|will) you\\b|^(?:let'?s|lets|i (?:need|have|want|would like|'d like|wanna|gotta|should|must|ought) to|i'?d like|i want|i need|i wish|i hope|help|tell|show|give|find|search|look up|google|get|buy|pick up|book|pay|send|email|call|text|message|check|open|play|set|turn|start|stop|make|write|draft|plan|schedule|translate|explain|summari[sz]e|list|read|go|take|bring|cancel|order|fix|clean|do|try|ask|add|put|move|delete|remove|share|track|log|record|create|compare|suggest|recommend|teach|describe)\\b")
    /** What a fact usually contains: a verb of being, having, doing or saying, or a possessive. A number alone isn't one ("tomorrow at 1pm"). */
    private val FACT = Regex("\\b(?:is|are|was|were|has|have|had|takes?|took|will|won't|isn't|aren't|wasn't|likes?|loves?|hates?|prefers?|lives?|works?|moved|bought|paid|got|met|saw|went|said|says|told|promised|agreed|decided|lent|borrowed|owes?|parked|left|put|started|finished|booked|ordered|called|gave|sent|took|starts|ends|costs?|due|born|allergic|expires?|expired|renews?|arrives?|arrived|lands|leaves|opens|closes|lost|found|broke|broken|changed|fixed)\\b|'s\\b")

    /** A lasting fact about the user that starts like chit-chat: "I'm allergic to peanuts", "I am vegetarian", "I'm from Leeds". */
    private val ABOUT_ME = Regex("^(?:i'?m|i am) (?:also |really |severely |very |mildly )?(?:allergic|intolerant|vegetarian|vegan|pescatarian|coeliac|celiac|diabetic|asthmatic|from|born|married|engaged|divorced)\\b")

    /** True for a lasting fact about the user, e.g. "I'm allergic to peanuts"; false for a question or a passing remark ("I'm tired"). */
    fun isAboutMe(text: String) = !text.trim().endsWith("?") && ABOUT_ME.containsMatchIn(DeviceRules.norm(text))

    /** A regular past-tense verb ("recommended", "visited"); short words that only end in -ed ("need", "bed") don't count. */
    private val PAST = Regex("\\b[a-z]{3,}ed\\b")

    /** A plain statement worth keeping: no question, no request, no chit-chat, at least three words, and fact-shaped. */
    fun isStatement(text: String): Boolean {
        val raw = text.lowercase().replace('’', '\'').trim()
        val n = DeviceRules.norm(text)
        if (asksOrRequests(text) || CHAT.containsMatchIn(n)) return false
        val words = n.split(Regex("\\s+")).size
        if (words < 3) return false
        if (FACT.containsMatchIn(raw)) return true
        // The verb list can't name every verb: a past-tense sentence about the user's own life is a statement too
        // ("My sister Anna recommended Hotel Granvia in Kyoto").
        return words >= 4 && PAST.containsMatchIn(raw) && FIRST_PERSON.containsMatchIn(n.replace(HELPER_ME, " "))
    }

    /** A question, or a request ("Book a haircut…", "Can you…", "I need to…"): never something to keep as a note. */
    fun asksOrRequests(text: String): Boolean {
        val raw = text.lowercase().replace('’', '\'').trim()
        val n = DeviceRules.norm(text)
        return raw.endsWith("?") || QUESTION.containsMatchIn(n) || REQUEST.containsMatchIn(n)
    }

    /**
     * A request to keep what was just said, anywhere in the message: "I'm taking these vitamins for a week. Can you add
     * this on my note?", "…, make a note of that", "…, put it in my notes". (Asked at the end, it read as a question and
     * was searched for in the notes instead.)
     */
    private val SAVE_REQUEST = Regex("(?:^|[.!?,;]\\s*|\\b(?:can|could|would|will) you (?:please )?|\\bplease )(?:" +
        "(?:add|put|save|keep|write|jot) (?:this|that|it)(?: down)? (?:on|to|in|into|onto) (?:my |the )?(?:notes?|memory)\\b|" +
        "make (?:a )?note of (?:this|that|it)\\b|note (?:this|that|it) down\\b|(?:add|save) (?:this|that|it) as a note\\b)")

    fun isSave(text: String) = SAVE_START.containsMatchIn(DeviceRules.norm(text)) || saveRequest(text)

    /** True when [text] asks, anywhere in it, to keep what it says ("…, can you add this on my note?"). */
    fun saveRequest(text: String) = SAVE_REQUEST.containsMatchIn(text.lowercase().replace('’', '\''))

    // The request itself, with what joins it to the rest: removed, so the note keeps only what was said.
    private val SAVE_REQUEST_CLAUSE = Regex("(?i)(?:^|[\\s.!?,;]+)(?:(?:can|could|would|will) you (?:please )?|please )?(?:" +
        "(?:add|put|save|keep|write|jot) (?:this|that|it)(?: down)? (?:on|to|in|into|onto) (?:my |the )?(?:notes?|memory)|" +
        "make (?:a )?note of (?:this|that|it)|note (?:this|that|it) down|(?:add|save) (?:this|that|it) as a note)(?:,? please)?[.!?]*\\s*$")

    /** Returns [text] without a request at its end to keep it: "I'm taking these vitamins. Can you add this on my note?" → "I'm taking these vitamins." */
    fun withoutSaveRequest(text: String): String = text.replace('’', '\'').replace(SAVE_REQUEST_CLAUSE, "").trim()

    /** True when [text] is in the first person ("my", "I", "we"); "remind me", "tell me" and the like don't count. */
    fun inFirstPerson(text: String): Boolean = FIRST_PERSON.containsMatchIn(DeviceRules.norm(text).replace(HELPER_ME, " "))

    // A question, or "remind me what…", "tell me my…"; not "Remind me to call the dentist", a request for a reminder,
    // nor "Can you call Rosa?", a request asked as a question.
    private val ASKS = Regex("^(?:what|what's|whats|when|when's|where|where's|who|who's|which|how|do|does|did|is|are|was|were|have|has|am|" +
        "(?:can you )?(?:remind|tell) me (?:what|of|how|when|where|who|my|the|about))\\b")
    private val ASKS_TO_DO = Regex("^(?:(?:can|could|would|will) you (?:please )?)?(?:remind me to|remind me that|set|add|call|text|send|email|ring|" +
        "make|book|create|schedule)\\b")

    /**
     * True when [text] asks for something the user's records hold ("What's my NHS number?", "Remind me of the bike lock
     * code"), not a request ("Remind me tomorrow at 8 to take the Keppra refill", "Can you call Rosa?") or a statement
     * ("I've paid Priya back for the concert"). Health, Finance and Personal answer only questions.
     */
    fun isQuestion(text: String): Boolean {
        val lower = text.trim().lowercase().replace('’', '\'')
        return !ASKS_TO_DO.containsMatchIn(lower) && (ASKS.containsMatchIn(lower) || lower.endsWith("?"))
    }

    // An explicit request for a note: "Note: …", "Add a note …", "Jot down …", "Write this down", "Save this".
    private val NOTE_START = Regex("^(?:please\\s+)?(?:note(?: that\\b|\\s*:)|note to self\\b|jot (?:this |that )?down\\b|write (?:this |that )?down\\b|" +
        "(?:add|take|make|create|write|new) (?:a |an |another )?(?:quick )?note\\b|save (?:this|that)\\b|keep (?:this|that)\\b)")

    /** True for an explicit request to write a note ("Add a note to call my parents", "Note: gate code 4590"). */
    fun isNote(text: String) = NOTE_START.containsMatchIn(DeviceRules.norm(text)) || saveRequest(text)

    /**
     * True if [text] tells Nodel something about the user's life rather than asking or requesting: "My name is Pramod,
     * I'm an engineer", "Remember that the spare key is under the blue pot", "I'm allergic to peanuts", "I work at a
     * construction company but my dream is to work for Google". Memory learns it; it is not a note.
     */
    fun tells(text: String): Boolean = !isNote(text) && (isSave(text) || isAboutMe(text) || isStatement(text) || isPersonal(text) ||
        (!text.trim().endsWith("?") && TASTE.containsMatchIn(DeviceRules.norm(text))))

    // A first-person statement of five words or more that isn't a question or a request ("I'm learning Japanese because
    // I want to visit Kyoto", "I am work at the construction company…"): about the user's life, for memory to learn
    // from; memory's extractor decides what in it is worth keeping. A short remark ("I'm tired") is not.
    private fun isPersonal(text: String): Boolean {
        val n = DeviceRules.norm(text)
        if (asksOrRequests(text)) return false
        return n.split(Regex("\\s+")).size >= 5 && FIRST_PERSON.containsMatchIn(n.replace(HELPER_ME, " "))
    }

    /** What the user likes or can't stand ("I love eating apples", "I hate coriander"): told to memory, never a meal to log. */
    private val TASTE = Regex("^(?:i|i'?m|i am|i really|i do)\\s+(?:really\\s+|absolutely\\s+|just\\s+)?(?:love|like|enjoy|adore|hate|dislike|prefer|can'?t stand|don'?t like|am (?:a )?fan of)\\b")

    /**
     * Needs today's information from the web: weather, news, scores, prices and rates, opening hours, what's on.
     * The general agent says it can't see live data rather than guess.
     */
    fun needsWeb(text: String): Boolean {
        val n = text.lowercase().replace('’', '\'')
        if (Regex("\\b(?:my|our|i|i'm|i've|we)\\b").containsMatchIn(n) && !Regex("\\b(?:near me|for me)\\b").containsMatchIn(n)) return false
        return WEB.containsMatchIn(n)
    }

    /** Names something only live data answers (weather, news, scores, prices, opening hours), whoever asks. */
    fun webWords(text: String): Boolean = WEB.containsMatchIn(text.lowercase().replace('’', '\''))
    private val WEB = Regex("\\b(?:weather|forecast|temperature (?:in|outside|today|tomorrow)|going to rain|will it rain|is it raining|rain (?:today|tomorrow)|snow (?:today|tomorrow)|" +
        "news|headlines?|latest on|what happened (?:in|at|with|to)|score|scores|who won|who is winning|result of the|fixtures?|kick ?off|" +
        "stock price|share price|shares? of|exchange rate|in (?:dollars|pounds|euros|rupees|yen)|bitcoin|price of (?:a |an |the )?(?:gold|oil|petrol|gas|bitcoin)|" +
        "opening hours|open (?:now|today|tomorrow|on sunday|until)|is .{2,40} open|what time does .{2,40} (?:open|close)|closing time|" +
        "traffic|flight (?:status|[a-z]{2}\\s?\\d{2,4})|train times|delays? on|what's on|showtimes|tickets for|events? (?:in|near)|near me|" +
        "right now in|currently in|today in|this week in|population of|ceo of|president of|prime minister of|release date|new (?:iphone|pixel|galaxy))\\b")

    /**
     * R7.8: a question about how things have been across weeks or months ("What's been draining me lately?", "Who have
     * I seen most these past months?"). The phone's model answers from a handful of notes; the answer offers Reflect.
     */
    fun spansWeeks(text: String): Boolean = SPANS.containsMatchIn(text.lowercase().replace('’', '\''))
    private val SPANS = Regex("\\b(?:lately|recently|these days|these (?:past )?(?:weeks|months)|this (?:month|year|autumn|summer|winter|spring)|" +
        "(?:the )?(?:past|last) (?:few |couple of |\\d+ |two |three |six )?(?:weeks|months|year)|over time|patterns?|draining|drained|going well|" +
        "how have i been|how am i doing|how was my (?:month|year)|keeps? coming up|spending (?:my )?time with|what(?:'s| has) changed)\\b")

    private val QUESTION = Regex("^(?:what|what's|when|where|who|who's|whom|whose|why|how|which|did|do|does|was|were|is|are|am|have|has|had|can|could|should|would|will)\\b")

    /** Punctuation doesn't matter when matching a name: "Dr Okafor" is "Dr. Okafor". */
    private fun bare(s: String) = s.lowercase().replace('’', '\'').replace(Regex("[^\\p{L}\\p{N}' ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** True when the text names someone or something Nodel knows (whole name or a distinctive part of one). */
    fun mentions(text: String, names: Collection<String>): Boolean {
        val t = " ${bare(text)} "
        return names.any { val k = bare(it); k.length >= 3 && Regex("(?<![\\p{L}\\p{N}])${Regex.escape(k)}(?:'s)?(?![\\p{L}\\p{N}])").containsMatchIn(t) }
    }

    /** Names to look for: every alias, plus the distinctive parts of each ("Okafor" of "Dr. Okafor", "Carol" of "Aunt Carol"). */
    fun nameKeys(aliases: Collection<String>): List<String> =
        (aliases + app.nodel.core.privacy.NameSpotter.nameParts(aliases)).map { it.lowercase() }.distinct()

    /** The to-do list, asked for however it was heard: "to do"/"to-dos" with "my" or "list" ("my to-dos", "the list of my to do"). */
    private val TODO_LIST = Regex("\\bmy\\b.*\\bto[- ]?dos?\\b|\\blist\\b.*\\bto[- ]?dos?\\b|\\bto[- ]?dos?\\b.*\\blist\\b")

    // Anchored at the start: "remind me to buy flowers before I see Priya" stays a reminder.
    private val WHAT_HAPPENED = Regex("\\bwhat happened\\b")
    private val BRIEF = Regex("^(?:please )?(?:prepare me for|prep me for|brief me on|catch me up on|get me ready for)\\b")

    fun quick(text: String, names: Collection<String>): Intent? {
        val raw = text.lowercase().replace('’', '\'').trim()
        if (GREETING.containsMatchIn(raw) && raw.split(Regex("\\s+")).size <= 6) return Intent.GENERAL
        // "Note: …", "Add a note to call my parents": the user asked for a note. Notes are otherwise written in Notes.
        if (isNote(text)) return Intent.SAVE
        // "Remember that…", "I'm allergic to peanuts": told to memory, which learns it (see tells()), not a note.
        if (isSave(text) || isAboutMe(text)) return Intent.MEMORY
        // "What time is it in San Francisco?": the phone's clock answers, in the general agent.
        if (WorldClock.asks(text)) return Intent.GENERAL
        // "I love eating apples": a taste, told to memory, before food words would make it a meal to log.
        if (!raw.endsWith("?") && TASTE.containsMatchIn(DeviceRules.norm(text))) return Intent.MEMORY
        // Food, weight and questions about calories or steps: the health agent answers from the user's own logs.
        val device = DeviceRules.parse(text)
        val health = app.nodel.health.HealthRules.parse(text)
        // "Add lunch with Priya to my calendar tomorrow at 1" is a calendar event, not a meal: a complete phone command wins over logging food.
        if (health != null && !(health is app.nodel.health.HealthRequest.LogFood && device != null)) return Intent.HEALTH
        if (device != null || DeviceRules.steps(text) != null) return Intent.DEVICE
        // Retrieving something Nodel stored (a receipt, a letter, a photo) is a memory request, never a phone command.
        if (DeviceRules.isRetrieval(text)) return Intent.MEMORY
        // "Prepare me for Priya", "catch me up on Daniel", "what happened last week": a briefing from memory, never a message.
        if (BRIEF.containsMatchIn(DeviceRules.norm(text))) return Intent.MEMORY
        if (Agent.looksLikeAction(text)) return Intent.NODEL_ACTION
        // "What's on my to-do list?", and the same misheard ("table for the list of my to do"): the to-do agent lists them.
        if (TODO_LIST.containsMatchIn(DeviceRules.norm(text))) return Intent.NODEL_ACTION
        if (DeviceRules.looksLikeDevice(text)) return Intent.DEVICE
        val n = DeviceRules.norm(text)
        // Weather, news, scores, opening hours: the web (on tap), even when it names a place Nodel knows ("weather in Brighton").
        // "What happened with Halcyon in September?" names something memory knows: the user's own life, not the news.
        if (needsWeb(text) && !app.nodel.health.HealthRules.isHealthTopic(text) && !(WHAT_HAPPENED.containsMatchIn(n) && mentions(n, names)))
            return Intent.GENERAL
        // Food, diet, weight, steps or exercise, about the user and naming nobody: the health agent, with the health log.
        if (app.nodel.health.HealthRules.isHealthTopic(text) && !mentions(n, names))
            return Intent.HEALTH
        if (STRONG_GENERAL.containsMatchIn(n)) return Intent.GENERAL
        val personal = FIRST_PERSON.containsMatchIn(n.replace(HELPER_ME, " "))
        val named = mentions(n, names)
        // Questions about the user's life go to memory; statements ("I want to get up at six") are left to the model.
        val question = raw.endsWith("?") || QUESTION.containsMatchIn(n)
        if ((personal || named) && question) return Intent.MEMORY
        if (WORLD.containsMatchIn(n)) return Intent.GENERAL
        // Told, not asked: "Mum's birthday is 3 March", "My name is Pramod, I'm an engineer". Memory learns it.
        if (isStatement(text) || isPersonal(text)) return Intent.MEMORY
        return null
    }
}

/**
 * A route the user corrected comes first ([precedent], see [RouteMemory]); then rules; for what the rules can't place,
 * d1 chooses the helper (the language model when d1 isn't on the phone). Defaults to the memory agent. On a benchmark of
 * 39 messages asked alone (RouterBench), d1 chose right 37 times in about 100 ms, the language model 32 times in about
 * 375 ms.
 *
 * @param knownNames The names memory knows for people, places and organisations, with their aliases (see
 *     [app.nodel.memory.KnownNames]); read on every message.
 * @param precedent The route the user gave for a message like this one, if any (see [RouteMemory.precedent]).
 */
class Router(
    private val ai: AiClient,
    private val precedent: suspend (String) -> RouteMemory.Precedent? = { null },
    private val knownNames: suspend () -> List<String> = { emptyList() },
) {
    /**
     * Where a message goes, and why.
     *
     * @param by Who chose: "precedent", "rules", "d1", "lfm3" or "default".
     * @param asked For memory: answer it as a question, even if it reads as something to keep.
     * @param confidence d1's probability for its choice.
     * @param like With "precedent": the earlier message the user corrected, e.g. "what was that ramen place".
     */
    data class Decision(val intent: Intent, val by: String, val asked: Boolean = false, val confidence: Double? = null, val like: String? = null)

    /**
     * Whether [text] may be about the user's own records, before Health, Finance or Personal answer it: "Is it rude to
     * text after 10pm?" isn't, though Personal's words ("text") matched it.
     *
     * A message in the first person, or naming someone or something memory knows, may be; for any other, d1 chooses
     * among Nodel's agents ([RouterPrompts.AGENTS]), and it may be only if d1 chooses one that answers from memory. On
     * the 244 labelled messages this stopped every graph agent's answer to a message for another agent, and none of the
     * graph agents' right answers ("What's the Wi-Fi password?" names no one and isn't in the first person, and d1 chose
     * Personal); on 45 held out it stopped "What is an NHS number used for?" but not "How does a holding deposit work in
     * the UK?" (d1 chose Finance). Without d1, or when it fails, it may be.
     *
     * @return False only when d1 says another agent should answer.
     */
    suspend fun mayBeAboutUser(text: String): Boolean {
        if (RouterRules.inFirstPerson(text)) return true
        val names = RouterRules.nameKeys(runCatching { knownNames() }.getOrDefault(emptyList()))
        if (RouterRules.mentions(text, names) || !ai.decider.isInstalled()) return true
        val p = runCatching { ai.decider.choose("Message: $text", RouterPrompts.AGENT_QUESTION, RouterPrompts.AGENTS) }.getOrNull() ?: return true
        val top = p.maxByOrNull { it.value } ?: return true
        return (top.key in RouterPrompts.MEMORY_AGENTS).also { if (!it) android.util.Log.i("NodelRouter", "\"$text\" isn't the user's records: d1 chose ${top.key} %.2f".format(top.value)) }
    }

    /** [allowSave] false: the user said "I was asking", so a statement goes to the model as a question. */
    suspend fun route(text: String, allowSave: Boolean = true): Decision {
        // A message like one the user corrected goes where they said, before any rule or model.
        runCatching { precedent(text) }.getOrNull()?.let { p ->
            return Decision(p.route.intent, "precedent", p.route.asked, like = p.message)
        }
        // The names Nodel's memory knows: a question that mentions one is about the user's own life.
        val names = RouterRules.nameKeys(runCatching { knownNames() }.getOrDefault(emptyList()))
        RouterRules.quick(text, names)?.takeIf { allowSave || it != Intent.SAVE }?.let { return Decision(it, "rules") }
        val withD1 = ai.decider.isInstalled()
        val named = names.filter { RouterRules.mentions(text, listOf(it)) }
        var confidence: Double? = null
        suspend fun ask(withSave: Boolean): String? = runCatching {
            if (withD1) ai.decider.choose(RouterPrompts.state(text, named), RouterPrompts.QUESTION, RouterPrompts.helpers(withSave))
                .maxByOrNull { it.value }?.also { confidence = it.value }?.key
            else ai.route(text, withSave).value.intent.trim().lowercase()
        }.getOrNull()
        var choice = ask(withSave = true) ?: return Decision(Intent.MEMORY, "default")
        // A model sometimes files a request or a question as something to keep ("Book a haircut next Saturday at 11",
        // "where did I put the spare key"). A request or a question never is, and neither is anything after "I was
        // asking": ask once more without that option.
        if (choice == "save" && (!allowSave || RouterRules.asksOrRequests(text))) choice = ask(withSave = false) ?: "memory"
        // The model's "save" means something told to keep: memory learns it; only an explicit request makes a note.
        val intent = when (choice) {
            "device" -> Intent.DEVICE; "general" -> Intent.GENERAL; "health" -> Intent.HEALTH
            "save" -> if (RouterRules.isNote(text)) Intent.SAVE else Intent.MEMORY; else -> Intent.MEMORY
        }
        return Decision(intent, if (withD1) "d1" else "lfm3", confidence = confidence)
    }
}
