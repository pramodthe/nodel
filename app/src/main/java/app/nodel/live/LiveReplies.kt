package app.nodel.live

import app.nodel.agent.device.DeviceResult
import app.nodel.agent.device.Understanding
import app.nodel.agent.general.GeneralAgent
import app.nodel.agent.tasks.AgentOutcome
import app.nodel.agent.tasks.TextTaskAgent
import app.nodel.chat.DeviceTurn
import app.nodel.chat.Turn
import app.nodel.health.Health
import app.nodel.retrieval.AskOutcome

/**
 * What Nodel says out loud in Live mode: a finished Ask turn as one short spoken reply, and the small text rules
 * around it (no citation marks or markdown, a few sentences at most, whether a question is about what the camera sees).
 * Code only, no model.
 */
object LiveReplies {
    /**
     * What is said out loud is at most this long, about ten seconds, and at most [MAX_SENTENCES] sentences; the rest is left
     * on the Ask screen. At 320 characters an answer listing someone's plans was read out for 28 seconds.
     */
    const val MAX_CHARS = 180
    const val MAX_SENTENCES = 2

    /**
     * The spoken reply to a finished [turn], from whichever agent answered it.
     *
     * @return One or a few sentences; "Done." when the agent left nothing to say, and a pointer to the Ask screen when
     *   the user has to tap something (a confirmation, a permission).
     */
    fun spoken(turn: Turn): String = spoken(turn, null)

    /**
     * The spoken reply to a finished [turn] that answered [said]. A few words that are neither a question nor a request
     * and found nothing in the notes ("Tomma flight", a misheard "turn off the light") were most likely heard wrong:
     * Nodel says it didn't catch them, so the user says it again, instead of saying the notes don't hold it.
     */
    fun spoken(turn: Turn, said: String?): String {
        // A password or an ID number isn't read aloud where others may hear it; the screen shows it.
        // A message that asked two things: what the notes answered is said after it.
        if (turn.sensitive) return listOfNotNull("It's on your screen. I don't read numbers and passwords aloud.", (turn.outcome as? AskOutcome.Answer)?.text)
            .joinToString(" ")
        turn.device?.let { return device(it) }
        (turn.general?.reply as? GeneralAgent.Reply.Text)?.let { return it.text }
        (turn.general?.reply as? GeneralAgent.Reply.Failed)?.let { return it.reason }
        turn.task?.result?.let { r -> return when (r) { is TextTaskAgent.Result.Done -> r.text; is TextTaskAgent.Result.Failed -> r.why } }
        turn.health?.let { h ->
            h.text?.let { return it }
            h.logged?.let { return it }
            when (val o = h.outcome) {
                is Health.Outcome.Ready -> return "I've worked out that meal. Check it on the Ask screen and log it."
                is Health.Outcome.NotFood -> return "That doesn't look like food."
                is Health.Outcome.Failed -> return o.reason
                null -> {}
            }
        }
        when (val o = turn.outcome) {
            // A message that asked two things: the part from the records, then the part from the notes.
            is AskOutcome.Answer -> return listOfNotNull(turn.pastReply, o.text).joinToString(" ")
            is AskOutcome.NotFound -> return turn.pastReply?.let { "$it I couldn't find the rest in your notes." }
                ?: if (said != null && heardWrong(said)) DIDNT_CATCH else "I couldn't find that in your notes."
            // The failure's name ("other", "model unavailable") is for the log, not to be spoken.
            is AskOutcome.Failed -> return "I couldn't answer that just now. Try again in a moment."
            is AskOutcome.Found -> return when (o.citations.size) {
                0 -> "I couldn't find any notes about that."
                1 -> "I found one note. It's on the Ask screen."
                else -> "I found ${count(o.citations.size, "note")}. They're on the Ask screen."
            }
            // A detail answered from the document ("came to £84.20") is the reply; otherwise, where to look.
            is AskOutcome.Documents -> return turn.pastReply ?: when (o.docs.size) {
                0 -> "I couldn't find that document."
                1 -> "I found it. It's on the Ask screen."
                else -> "I found ${count(o.docs.size, "document")}. They're on the Ask screen."
            }
            null -> {}
        }
        when (val a = turn.agent) {
            is AgentOutcome.Preview -> return "${a.summary.trimEnd('.')}. Confirm it on the Ask screen."
            is AgentOutcome.Clarify -> return a.question
            is AgentOutcome.Failed -> return a.reason
            else -> {}
        }
        turn.saved?.let { return "Got it. I'll remember that." }
        turn.done?.let { return it }
        // A "Who is" answer: who they are, said; the list of facts under it stays on the screen.
        turn.pastReply?.let { r -> return if ("\n• " in r) r.substringBefore('\n') + " The rest is on the Ask screen." else r }
        // A form to check and submit (a reminder, a plan): nothing happens until the user taps it.
        turn.screen?.let { return "It's ready on the Ask screen for you to check and confirm." }
        return "Done."
    }

    private fun device(d: DeviceTurn): String = when (val r = d.result) {
        // The calendar's events and free time are said with their times, not as the card's label ("1 event on Thu 17 Dec").
        is DeviceResult.Done -> r.events?.takeIf { it.isNotEmpty() }?.let { events(it) }
            ?: r.free?.takeIf { it.isNotEmpty() }?.let { free(it) } ?: r.message
        is DeviceResult.Opened -> r.message
        is DeviceResult.Failed -> r.reason
        is DeviceResult.NeedsPermission -> "${r.why.trimEnd('.')}. Allow it on the Ask screen."
        is DeviceResult.NeedsAccess -> "${r.why.trimEnd('.')}. Turn it on from the Ask screen."
        DeviceResult.OpenCamera -> "Opening the camera."
        null -> when (val u = d.understanding) {
            is Understanding.Clarify -> u.question
            is Understanding.NotUnderstood -> u.reason
            is Understanding.Ready -> "${u.plan.summary.trimEnd('.')}. Confirm it on the Ask screen."
            null -> "Done."
        }
    }

    /**
     * [text] made fit to say: no citation marks ("[2]"), markdown or links, on one line, and at most [MAX_SENTENCES]
     * sentences and [MAX_CHARS] characters, cut after a sentence (or, when the first is too long, after a clause), with a
     * pointer to the rest.
     */
    fun forSpeech(text: String, today: java.time.LocalDate = java.time.LocalDate.now()): String {
        val clean = spokenList(spokenTimes(text, today).replace(Regex("\\s*\\[\\d+(?:,\\s*\\d+)*]"), "").replace(Regex("https?://\\S+"), "")
            .replace(Regex("\\s*\\((?:from|in) (?:a |your |the )?(?:document|documents|notes?|calendar)\\)"), ""))
            .replace(Regex("[*_#`>|]"), "").replace(Regex("\\s+"), " ").trim()
        val all = sentences(clean)
        if (clean.length <= MAX_CHARS && all.size <= MAX_SENTENCES) return clean.ifEmpty { "Done." }
        val cut = all.take(MAX_SENTENCES).fold("") { acc, s -> if ((acc + " " + s).trim().length <= MAX_CHARS) (acc + " " + s).trim() else return@fold acc }
        return cut.ifEmpty { clause(all.first()) } + " The rest is on the Ask screen."
    }

    // A bulleted list said as a sentence: "Coming up: • a • b • c" → "Coming up: a; b; and c." (the bullets were read out).
    /**
     * [text] with its dates and times as they are said: a 24-hour time is said on the 12-hour clock ("19:30" is "7:30 pm",
     * "09:15" is "9:15 am"; "10:30" stays, since it could be either), a date within six months of [today] is said without
     * its year ("Thursday 17 December 2026" is "Thursday 17 December"), and an ISO date is said as a date ("2026-12-17"
     * is "17 December"). Answers written by the model and by rules for the screen use the year and the 24-hour clock.
     *
     * @param text What Nodel would say, e.g. "Dinner with Priya on Thursday 17 December 2026 at 19:30."
     * @param today The phone's date, e.g. 12 December 2026.
     */
    internal fun spokenTimes(text: String, today: java.time.LocalDate): String {
        var t = Regex("\\b(\\d{4})-(\\d{2})-(\\d{2})(?:T\\d{2}:\\d{2}(?::\\d{2})?)?\\b").replace(text) { m ->
            runCatching { java.time.LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
                ?.let { d -> "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]} ${d.year}" } ?: m.value
        }
        t = Regex("\\b(\\d{1,2})(?:st|nd|rd|th)? (${MONTHS.joinToString("|")}),? (\\d{4})\\b").replace(t) { m ->
            val d = runCatching { java.time.LocalDate.of(m.groupValues[3].toInt(), MONTHS.indexOf(m.groupValues[2]) + 1, m.groupValues[1].toInt()) }.getOrNull()
            if (d != null && kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(today, d)) <= 183) "${m.groupValues[1]} ${m.groupValues[2]}" else m.value
        }
        return Regex("\\b([01]?\\d|2[0-3]):([0-5]\\d)(?::[0-5]\\d)?\\b(?!\\s*(?:[ap]\\.?m\\b))", RegexOption.IGNORE_CASE).replace(t) { m ->
            val (h, min) = m.groupValues[1] to m.groupValues[2]
            val hour = h.toInt()
            // Only a time that can't be read on the 12-hour clock: after midday, or written with a leading zero.
            if (hour < 13 && !(h.length == 2 && h.startsWith("0"))) return@replace m.value
            val twelve = when { hour == 0 -> 12; hour > 12 -> hour - 12; else -> hour }
            twelve.toString() + (if (min == "00") "" else ":$min") + if (hour >= 12) " pm" else " am"
        }
    }

    private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

    private fun spokenList(text: String): String {
        val parts = text.replace(Regex("\\s+·\\s+"), ", ")   // "8:12am · Departure" is said "8:12am, Departure"
            .split(Regex("\\s*(?:^|\\n)\\s*[•▪-]\\s+|\\s+•\\s+")).map { it.trim().trimEnd(';', ',') }.filter { it.isNotEmpty() }
        if (!text.contains('•') && !text.contains('▪') && !Regex("(?m)^\\s*-\\s").containsMatchIn(text)) return text.replace(Regex("\\s+·\\s+"), ", ")
        val head = if (text.trimStart().startsWith("•")) "" else parts.first()
        val items = (if (head.isEmpty()) parts else parts.drop(1)).map { it.trimEnd('.') }
        if (items.isEmpty()) return text
        val list = if (items.size == 1) items[0] else items.dropLast(1).joinToString("; ") + "; and " + items.last()
        return (if (head.isEmpty()) "" else "${head.trimEnd(':')}: ") + list + "."
    }

    // A first sentence too long to say whole: up to its last comma, semicolon or "and" that fits, ended as a sentence.
    private fun clause(sentence: String): String {
        val head = sentence.take(MAX_CHARS)
        val at = listOf(head.lastIndexOf(", "), head.lastIndexOf("; "), head.lastIndexOf(" and ")).max()
        val part = if (at > MAX_CHARS / 3) head.substring(0, at) else head.substringBeforeLast(' ')
        return part.trimEnd(',', ';', ' ', ':') + "."
    }

    /**
     * Returns a day's calendar events as said: "On Thursday 17 December: Dinner with Priya at 7:30 pm, at Priya's, and
     * Christmas at Mum's, all day." At most three; the rest are on the screen.
     *
     * @param now For "today" and "tomorrow".
     */
    internal fun events(events: List<app.nodel.agent.device.CalEvent>, now: java.time.LocalDateTime = java.time.LocalDateTime.now()): String {
        val said = events.take(3).map { e ->
            e.title + (if (e.allDay) ", all day" else " at ${clock(e.start)}") + (e.place?.let { ", at $it" } ?: "")
        }
        val list = if (said.size == 1) said[0] else said.dropLast(1).joinToString("; ") + ", and " + said.last()
        val more = if (events.size > 3) " And ${events.size - 3} more on the screen." else ""
        return "${day(events.first().start.toLocalDate(), now).replaceFirstChar { it.uppercase() }}: $list.$more"
    }

    /** Returns free time as said: "On Thursday 17 December you're free from 5 pm to 7:30 pm and from 9:30 pm to 10 pm." */
    internal fun free(slots: List<Pair<java.time.LocalDateTime, java.time.LocalDateTime>>, now: java.time.LocalDateTime = java.time.LocalDateTime.now()): String {
        val said = slots.take(3).map { (a, b) -> "from ${clock(a)} to ${clock(b)}" }
        val list = if (said.size == 1) said[0] else said.dropLast(1).joinToString(", ") + " and " + said.last()
        return "${day(slots.first().first.toLocalDate(), now).replaceFirstChar { it.uppercase() }} you're free $list."
    }

    // "7:30 pm", "3 pm", "noon".
    private fun clock(t: java.time.LocalDateTime): String {
        if (t.hour == 12 && t.minute == 0) return "noon"
        val h = if (t.hour % 12 == 0) 12 else t.hour % 12
        return (if (t.minute == 0) "$h" else "$h:%02d".format(t.minute)) + if (t.hour < 12) " am" else " pm"
    }

    // "today", "tomorrow", "on Thursday 17 December".
    private fun day(d: java.time.LocalDate, now: java.time.LocalDateTime): String = when (d) {
        now.toLocalDate() -> "today"
        now.toLocalDate().plusDays(1) -> "tomorrow"
        else -> "on " + d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.UK))
    }

    /** [text] split into sentences, for speaking one at a time; a text without an end mark is one sentence. */
    fun sentences(text: String): List<String> =
        text.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }

    private val ABOUT_VIEW = Regex("(?i)\\b(this|that|these|those|here|see|seeing|look|looking|holding|in front of me|camera|picture|" +
        "read (?:it|this|that)|what does (?:it|this|that) say|what colou?r|describe)\\b")

    /** True when [said] asks about what the camera sees ("what is this?", "read this", "what colour is it?"). */
    fun asksAboutWhatItSees(said: String): Boolean = ABOUT_VIEW.containsMatchIn(said)

    // Asking Nodel to do something, not only to say something: keep, note, remind, log, send, buy…
    private val ACT = Regex("(?i)\\b(add|save|note|notes|remember|remind|keep|log|write (?:it|this|that) down|put|track|set|text|send|share|call|" +
        "book|schedule|buy|order|list)\\b")

    /**
     * A move the mascot makes in voice mode: asked for ("Dance for me!", "Wave"), or as a reaction (a giggle at "thank
     * you", a happy face when someone the user is close to comes up, dizzy at what it didn't catch).
     */
    enum class Move { DANCE, CHEER, SWAY, WAVE, NOD, SHAKE, SHRUG, BOW, SPIN, GIGGLE, HAPPY, SURPRISED, SAD, DIZZY, LOOK }

    /**
     * The mascot's reaction to Nodel's own spoken [reply]: a nod when it did or saved something ("Saved to your notes.",
     * "Done.", "Reminder set…"), a head shake when it hasn't got it ("I don't have that", "Your notes don't mention…"),
     * a shrug when it didn't catch what was said.
     *
     * @param reply What Nodel says, as spoken.
     * @return The move, or null for any other reply.
     */
    fun reaction(reply: String): Move? {
        val r = reply.trim()
        return when {
            r == DIDNT_CATCH -> Move.SHRUG
            r == app.nodel.chat.AnswerVerdicts.SORRY -> Move.SAD
            r == app.nodel.chat.AnswerVerdicts.THANKS -> Move.NOD
            DID.containsMatchIn(r) -> Move.NOD
            HASNT.containsMatchIn(r) -> Move.SHAKE
            else -> null
        }
    }

    private val DID = Regex("(?i)^(?:saved|done|got it|noted|added|reminder set|i've (?:added|saved|set|noted|turned)|turned (?:on|off)|ok(?:ay)?, (?:i've|done|saved))\\b")
    private val HASNT = Regex("(?i)^(?:i don't have|i couldn't find|i can't find|your notes don't|nothing in your notes|i didn't find|sorry, i don't)\\b")

    /** True when [said] thanks Nodel ("Thank you", "Thanks a lot", "Cheers"). */
    fun thanks(said: String): Boolean = Regex("(?i)^(?:thank you|thanks|thank u|cheers|ta)\\b").containsMatchIn(said.trim())

    /** Returns the move [said] asks the mascot for, or null when it asks for none. */
    fun move(said: String): Move? {
        val m = Regex("(?i)^(?:(?:can|could|will) you |please )?(?:do a |do the |give (?:me|us) a |take a )?" +
            "(dance|cheer|jump|spin|turn around|wave|sway|groove|nod|nord|shake your head|shrug|bow|(?<=take a )bowl)(?: (?:for|with) (?:me|us))?(?: please)?[.!?]*$")
            .matchEntire(said.trim()) ?: return null
        return when (m.groupValues[1].lowercase()) {
            "wave" -> Move.WAVE; "sway", "groove" -> Move.SWAY; "cheer", "jump" -> Move.CHEER; "spin", "turn around" -> Move.SPIN
            "nod", "nord" -> Move.NOD; "shake your head" -> Move.SHAKE; "shrug" -> Move.SHRUG; "bow", "bowl" -> Move.BOW
            else -> Move.DANCE
        }
    }

    /**
     * The moves in a request for several ("Take a bow, spin, nod and shrug"), in order, as voice mode hears them: once the
     * first is a clear move, a later one may be misheard ("not" for nod, "seek your head" for shake your head, "surge" for
     * shrug), and words that are no move are left out.
     *
     * @param said The request as written down.
     * @return The moves; a single move for a request of one ([move]); empty when the request doesn't start with a move.
     */
    fun moves(said: String): List<Move> {
        move(said)?.let { return listOf(it) }
        val parts = said.trim().trimEnd('.', '!', '?').split(Regex("(?i)\\s*(?:,|;|\\band then\\b|\\bthen\\b|\\band\\b)\\s*")).filter { it.isNotBlank() }
        if (parts.size < 2) return emptyList()
        val first = move(parts.first()) ?: return emptyList()
        return listOf(first) + parts.drop(1).mapNotNull { move(it) ?: misheard(it) }
    }

    // How a move is heard wrong when said in a list.
    private fun misheard(part: String): Move? {
        val p = part.trim().lowercase()
        return when {
            Regex("^(?:a )?(?:nod|not|knot|nought|nodd?)$").matches(p) -> Move.NOD
            Regex("\\b(?:shake|shook|seek|check|shaking|shake) (?:your|my|the) head\\b").containsMatchIn(p) -> Move.SHAKE
            Regex("^(?:a )?(?:shrug|shrugs|surge|shrub|trug)$").matches(p) -> Move.SHRUG
            Regex("^(?:a )?(?:bow|bowl|bough)$").matches(p) -> Move.BOW
            Regex("^(?:a )?(?:spin|spinning|spend)$").matches(p) -> Move.SPIN
            else -> null
        }
    }

    /** What Nodel says as it makes a move it was asked for ("Here's my best move!" for a dance). */
    fun moveLine(m: Move): String = when (m) {
        Move.WAVE -> "Hello!"
        Move.NOD -> "Yes, yes."
        Move.SHAKE -> "No, no, no."
        Move.SHRUG -> "Who knows?"
        Move.BOW -> "Thank you, thank you."
        Move.SPIN -> "Here I go!"
        else -> "Here's my best move!"
    }

    /** True when [said] asks Nodel to do something ("add this to my note", "remind me to buy this"), not just to describe. */
    fun asksToAct(said: String): Boolean = ACT.containsMatchIn(said)

    // The words that point at what's in view: "this medication", "that", "these", "it".
    private val POINTER = Regex("(?i)\\b(?:this|that|these|those)(?:\\s+(?:medication|medicine|tablets?|pills?|vitamins?|bottle|box|book|thing|one|item|stuff|product|plant|food))?\\b")

    /**
     * Returns [said] with what the camera shows in place of the first word pointing at it: "I'm taking this medication
     * for a few days, add it to my note" with "Kirkland Signature Daily Multi multivitamins" becomes "I'm taking Kirkland
     * Signature Daily Multi multivitamins for a few days, add it to my note". With no pointing word, the name is added.
     *
     * @param seen What the camera shows, as LFM3-Omni named it.
     */
    fun withSeen(said: String, seen: String): String {
        val thing = seen.trim().trimEnd('.', '!').removePrefix("It's ").removePrefix("it's ").trim()
        if (thing.isEmpty()) return said
        val m = POINTER.find(said) ?: return "${said.trim().trimEnd('.')} (it's $thing)."
        return said.replaceRange(m.range, thing)
    }

    /** What Nodel says when what it heard was most likely heard wrong. */
    const val DIDNT_CATCH = "Sorry, I didn't catch that. Could you say it again?"

    /**
     * Why Live leaves what it heard unanswered, or null to answer it: no words, no word in English letters (Hindi,
     * Chinese, Russian written in their own script), or only words people say to each other or to fill a pause ("Yes.
     * Yes. So", from people talking nearby) when Nodel hasn't just asked a question. [LiveHeard] adds d1's check.
     *
     * @param said What LFM3-Omni wrote down, e.g. "Who is Priya?".
     * @param asked True when Nodel's last line was a question, so "Yes" is an answer to it.
     * @return E.g. "no words", "only filler words"; null when Live should answer.
     */
    fun ignored(said: String, asked: Boolean): String? = when {
        said.isBlank() -> "no words"
        words(said).isEmpty() -> "no English letters"
        !asked && onlyFiller(said) -> "only filler words"
        else -> null
    }

    /** How many words [text] has in English letters and digits ("Call mom" has 2; "我们今天" has none). */
    fun wordCount(text: String): Int = words(text).size

    /**
     * True when [said] is only words people say to each other or to fill a pause ("Yes. Yes. So", "Um, okay"): Live
     * doesn't answer it, unless Nodel has just asked a question. Empty text counts too.
     */
    fun onlyFiller(said: String): Boolean = words(said).all { it in FILLER }

    /**
     * True when [said] is a few words, with no question mark, that don't start like a question or a request
     * ("Tomma flight"); false for "Who is Priya?" or "Turn off the light".
     */
    fun heardWrong(said: String): Boolean {
        val w = words(said)
        return w.isNotEmpty() && w.size <= SHORT_WORDS && '?' !in said && w.first() !in STARTS
    }

    /**
     * True when [said] is a fragment Nodel can't act on, most likely half heard ("Mid Friday and Thursday evening."):
     * no question or request, nothing a step reads by rule (a phone action, places near, a meal), no "I", "you" or verb
     * that makes it something told, and not a greeting or thanks. Voice mode says it didn't catch it, instead of an answer
     * from the notes about something else (the notes once answered that with a missed medicine).
     */
    fun fragment(said: String): Boolean {
        val t = said.trim()
        val w = words(t)
        if (w.isEmpty() || w.size > 9 || t.endsWith("?")) return false
        if (SOCIAL.containsMatchIn(t) || FOLLOW.containsMatchIn(t) || SAYS_SOMETHING.containsMatchIn(t)) return false
        if (app.nodel.agent.RouterRules.asksOrRequests(t) || app.nodel.agent.RouterRules.tells(t)) return false
        if (app.nodel.agent.device.DeviceRules.parse(t) != null || app.nodel.maps.NearbyRules.parse(t) != null || app.nodel.health.HealthRules.parse(t) != null) return false
        return true
    }

    /** True when [said] only asks Nodel to say its last answer again ("What?", "Sorry?", "Say that again"). */
    fun wantsRepeat(said: String): Boolean = REPEAT.matches(said.trim().lowercase())

    private val SOCIAL = Regex("(?i)^(?:hi|hello|hey|thanks|thank you|cheers|bye|goodbye|good (?:morning|afternoon|evening|night)|how are you|nice|great|cool|ok|okay|yes|no|sure|sorry)\\b")
    private val FOLLOW = Regex("(?i)^(?:and|what about|how about|also)\\b")
    // A subject or a verb: something told, even when the rules don't keep it ("I'm tired", "Tom called").
    private val SAYS_SOMETHING = Regex("(?i)\\b(?:i|i'm|i've|i'll|i'd|me|my|we|we're|you|you're|it's|he|she|they|is|are|was|were|am|be|been|have|has|had|" +
        "do|does|did|go|goes|went|need|needs|want|wants|like|likes|love|feel|feels|think|know|knows|can|could|will|would|should|" +
        "get|got|make|made|take|took|see|saw|tell|told|say|said|call|called|send|sent|buy|bought|meet|met|give|gave|let|put|keep|" +
        "come|came|leave|left|pay|paid|eat|ate|drink|drank)\\b|\\b[a-z]{3,}ed\\b")
    private val REPEAT = Regex("^(?:what|sorry|pardon|pardon me|come again|say (?:that|it) again|repeat (?:that|it)|what did you say)[?.!]*$")

    private fun words(text: String): List<String> =
        text.lowercase().replace('’', '\'').split(Regex("[^a-z0-9'-]+")).map { it.trim('\'', '-') }.filter { it.isNotEmpty() }

    private const val SHORT_WORDS = 3

    private val FILLER = setOf("yes", "yeah", "yep", "yup", "no", "nope", "nah", "ok", "okay", "so", "um", "umm", "uh",
        "uhh", "uh-huh", "er", "erm", "hmm", "hm", "mm", "mhm", "ah", "oh", "huh", "right", "well", "alright", "sure",
        "cool", "and", "but", "like", "wow")

    // The first words of a question or a request (a phone action, a note, a search).
    private val STARTS = setOf("who", "whose", "what", "what's", "whats", "when", "when's", "where", "where's", "why",
        "how", "how's", "which", "is", "are", "was", "were", "do", "does", "did", "can", "could", "will", "would",
        "should", "have", "has", "had", "tell", "show", "find", "search", "look", "read", "remind", "remember", "note",
        "add", "set", "turn", "switch", "open", "close", "start", "stop", "call", "text", "message", "email", "play",
        "pause", "skip", "send", "share", "take", "log", "go", "navigate", "directions", "translate", "summarise",
        "summarize", "help", "my", "i", "i'm", "i've", "please")

    private fun count(n: Int, noun: String) = if (n == 1) "one $noun" else "$n ${noun}s"
}
