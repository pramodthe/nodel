package app.nodel.actions

import android.util.Log
import app.nodel.memory.NodelMemory
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Answers a question about what the user asked Nodel to do on the phone ("When did I last ask you to call Mum?", "What
 * did I text Daniel about the flat?", "What alarms have I asked you to set?") from Actions' part of the graph
 * ([ActionsGraph]).
 *
 * Rules read the question: its tool words ("text", "alarm", "directions"), the person, a day or a month, and the other
 * words (the topic). Code picks the actions that match; with a person named, the topic only narrows them, without one it
 * must match (so "the alarm for the dentist" isn't answered with other alarms). It answers only questions about what the
 * user asked Nodel to do (see [ASKS_ME]); with nothing matching, it says so. The facts say what Nodel did: it opened the
 * dialler, Messages or email for the user to finish, so it never says a call happened or a message was sent.
 */
class ActionsAsk(private val memory: NodelMemory, private val graph: ActionsGraph) {
    /**
     * What the answer found, and the same as labelled facts, one a line. [mine]: the question asks what the user did
     * ("Who did I message…?"), not what they asked Nodel to do ("Did I ask you to call…?").
     */
    data class Answer(val text: String, val fn: String, val facts: String, val mine: Boolean = false)

    /** True when [question] is a question about what the user asked Nodel to do (a past action, never a command). */
    fun asks(question: String): Boolean = ASKS_ME.containsMatchIn(question.lowercase().replace('’', '\''))

    /** The answer to [question]; null when it isn't about what the user asked Nodel to do. */
    suspend fun answer(question: String): Answer? {
        val q = question.lowercase().replace('’', '\'')
        if (!ASKS_ME.containsMatchIn(q)) return null
        val all = load()
        val tools = TOOLS.filter { (re, _) -> re.containsMatchIn(q) }.flatMap { it.second }.toSet()
        val people = all.mapNotNull { it.person }.distinct().filter { p -> Regex("(?<![\\p{L}])" + Regex.escape(p.lowercase()) + "(?![\\p{L}])").containsMatchIn(q) }
        val asked = mentioned(q, all)
        val days = dates(q)
        val topic = stems(q) - STOP - people.flatMap { stems(it.lowercase()) }.toSet() - TOOL_WORDS - days.second
        var rs = all.filter { r -> (tools.isEmpty() || r.tool in tools) && (people.isEmpty() || r.person in people) && days.first(r.at.toLocalDate()) }
        // Named someone (or a tool) Nodel never acted for: nothing, rather than another person's actions.
        if (asked.isNotEmpty() && people.isEmpty()) rs = emptyList()
        if (topic.isNotEmpty()) {
            val best = rs.maxOfOrNull { score(it, topic) } ?: 0
            rs = when {
                best > 0 -> rs.filter { score(it, topic) == best }
                people.isNotEmpty() -> rs          // "Did I text Jonah about the money?": the person is enough
                else -> emptyList()                // "What alarm did I set for the dentist?": not another alarm
            }
        }
        rs = rs.sortedByDescending { it.at }
        Log.i(TAG, "\"$question\" → tools=$tools people=$people topic=$topic → ${rs.size}")
        // Nothing matched: "I don't have that" when the question names a phone tool or asks about Nodel ("did you",
        // "ask you"); otherwise it may be another agent's ("What did I set as my Wi-Fi password?").
        if (rs.isEmpty()) return if (tools.isNotEmpty() || ABOUT_ME.containsMatchIn(q)) Answer(NOT_FOUND, "none", NOT_FOUND, mine = !ABOUT_ME.containsMatchIn(q)) else null
        val chosen = if (LAST.containsMatchIn(q)) rs.take(1) else rs.take(8)
        // A "when" question gets the day first: these sentences are the reply as they are.
        val facts = chosen.map { fact(it, whenFirst = WHEN.containsMatchIn(q)) }.toMutableList()
        if (COUNT.containsMatchIn(q)) facts.add(0, "Number of times: ${rs.size}.")
        return Answer(facts.joinToString(" "), if (COUNT.containsMatchIn(q)) "count" else if (LAST.containsMatchIn(q)) "last" else "list",
            facts.joinToString("\n") { "- $it" })
    }

    private suspend fun load(): List<ActionsGraph.Rec> = run {
        memory.use { m ->
            m.client.db.runRaw("MATCH (a:Action) RETURN a.audit AS audit, a.tool AS tool, a.summary AS summary, toString(a.on) AS on, a.time AS time, " +
                "a.state AS state, a.person AS person, a.content AS content, a.label AS label, a.said AS said", emptyMap())
        }.mapNotNull { r ->
            val on = runCatching { LocalDate.parse(r["on"] as String) }.getOrNull() ?: return@mapNotNull null
            val (h, mi) = (r["time"] as? String)?.split(':')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 } ?: listOf(0, 0)
            ActionsGraph.Rec((r["audit"] as Number).toLong(), r["tool"] as String, r["summary"] as String, on.atTime(h, mi), r["state"] as String,
                r["person"] as? String, r["content"] as? String, r["label"] as? String, r["said"] as? String)
        }
    }

    // The names in the question that look like a person Nodel could have acted for, though none of its actions has
    // them: "Did I text Sam?" (a capitalised word after the tool word), so the answer is "no", not someone else's text.
    private fun mentioned(q: String, all: List<ActionsGraph.Rec>): List<String> =
        Regex("\\b(?:call|ring|phone|text|message|email|send|texted|called|emailed|messaged)\\s+([a-z][a-z'-]+)").findAll(q)
            .map { it.groupValues[1] }.filter { it !in NOT_PEOPLE }.toList()

    private fun score(r: ActionsGraph.Rec, topic: Set<String>) =
        (stems(listOfNotNull(r.summary, r.content, r.label, r.said).joinToString(" ").lowercase()) intersect topic).size

    companion object {
        const val TAG = "NodelActions"
        const val NOT_FOUND = "I don't have that in what you've asked me to do on this phone."

        /**
         * A question about what the user asked Nodel to do: "ask you", "did I text", "what alarms", "whose number". A verb
         * takes only its own endings ("set" matched "settled" in "Have I settled up with Priya…?"), and "put" counts
         * only as "put on" or "put … in my calendar" ("When did I put money into savings?" is Finance's).
         */
        internal val ASKS_ME = Regex("\\b(?:ask(?:ed)? you|through you|did you|have you|" +
            "(?:did|have) i (?:last )?(?:call|ring|rang|phone|text|message|email|e-mail|set|save|add|delete|play|ask)(?:s|d|ed|ing)?\\b|" +
            "(?:did|have) i put (?:on\\b|.*\\bcalendar\\b)|" +
            "what (?:did|have) i (?:text|email|message|send|sent|set|play|ask)(?:s|d|ed|ing)?\\b|what (?:did|have) i put on\\b|" +
            "who (?:did|have) i (?:call|ring|phone|text|message|email)(?:s|d|ed|ing)?\\b|" +
            "how many times have i|what music (?:did|have)|(?:was|were) (?:my|the) (?:alarms?|timers?)|which calendar event|whose number|" +
            "where did i ask)\\b")

        private val TOOLS: List<Pair<Regex, Set<String>>> = listOf(
            Regex("\\b(?:call|calls|called|ring|rang|rung|phone|phoned)\\b") to setOf("call"),
            Regex("\\b(?:text|texts|texted|message|messages|messaged|sms)\\b") to setOf("send_message"),
            Regex("\\b(?:email|emails|emailed|e-mail)\\b") to setOf("send_email"),
            Regex("\\b(?:send|sent)\\b") to setOf("send_message", "send_email"),
            Regex("\\balarms?\\b") to setOf("set_alarm"),
            Regex("\\btimers?\\b") to setOf("set_timer"),
            Regex("\\bcalendar\\b") to setOf("create_calendar_event", "move_calendar_event", "delete_calendar_event"),
            Regex("\\bdelet(?:e|ed)\\b") to setOf("delete_calendar_event"),
            Regex("\\b(?:directions?|route)\\b") to setOf("get_directions"),
            Regex("\\b(?:play|played|music|put on)\\b") to setOf("play_music", "control_media"),
            Regex("\\b(?:number|contact)\\b") to setOf("create_contact"),
        )
        // Both stems a word can take ("phone", and "phon" from "phoned"): one missing made "Who did I phone in October?"
        // look for "phone" in the actions and find nothing.
        private val TOOL_WORDS = setOf("call", "ring", "rang", "rung", "phone", "phon", "text", "message", "messag", "sms", "email", "e-mail", "send",
            "sent", "alarm", "timer", "calendar", "delete", "delet", "direction", "route", "rout", "play", "music", "number", "contact", "put", "save",
            "sav", "add", "set")
        private val ABOUT_ME = Regex("\\b(?:ask(?:ed)? you|through you|did you|have you)\\b")
        private val WHEN = Regex("^\\s*when\\b")
        private val LAST = Regex("\\b(?:last|latest|most recent(?:ly)?)\\b")
        private val COUNT = Regex("\\bhow many times\\b|\\bhow often\\b")
        private val NOT_PEOPLE = setOf("me", "you", "my", "the", "a", "an", "about", "to", "for", "in", "on", "it", "them", "him", "her", "anyone",
            "someone", "through", "back", "again", "anything", "everyone", "at", "last", "from", "with", "and", "or", "this", "that", "today")
        private val STOP = setOf("what", "when", "who", "whose", "which", "where", "how", "many", "times", "long", "was", "were", "did", "do", "does",
            "have", "has", "had", "the", "a", "an", "to", "for", "of", "on", "in", "at", "about", "and", "or", "my", "me", "you", "your", "i", "ask",
            "asked", "through", "last", "latest", "it", "is", "are", "be", "that", "this", "with", "from", "by", "up", "any", "anyone", "ever",
            "before", "after", "november", "december", "october", "september", "august", "july", "june", "may", "april", "march", "february",
            "january", "th", "st", "nd", "rd", "today", "yesterday", "week", "month", "put", "get", "do")

        /** A word's stem: "texted" is "text", "alarms" is "alarm". */
        internal fun stems(text: String): Set<String> = Regex("[a-z0-9']+").findAll(text).map { it.value.trim('\'').removeSuffix("'s") }
            .filter { it.length > 1 }.map { w -> if (w.all(Char::isDigit)) w else w.replace(Regex("(?:ing|ed|es|s)$"), "") }.filter { it.length > 1 }.toSet()

        private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")

        /**
         * The days the question names, as a test on an action's day ("on 4 December", "on the 27th", "in November"), and
         * the words that named them (left out of the topic). Every day when it names none.
         */
        internal fun dates(q: String): Pair<(LocalDate) -> Boolean, Set<String>> {
            Regex("\\b(\\d{1,2})(?:st|nd|rd|th)? (?:of )?(${MONTHS.joinToString("|")})\\b").find(q)?.let { m ->
                val d = m.groupValues[1].toInt(); val mo = MONTHS.indexOf(m.groupValues[2]) + 1
                return { day: LocalDate -> day.dayOfMonth == d && day.monthValue == mo } to stems(m.value)
            }
            Regex("\\bthe (\\d{1,2})(?:st|nd|rd|th)\\b").find(q)?.let { m ->
                val d = m.groupValues[1].toInt()
                return { day: LocalDate -> day.dayOfMonth == d } to stems(m.value)
            }
            Regex("\\b(?:in|during) (${MONTHS.joinToString("|")})\\b").find(q)?.let { m ->
                val mo = MONTHS.indexOf(m.groupValues[1]) + 1
                return { day: LocalDate -> day.monthValue == mo } to stems(m.value)
            }
            return { _: LocalDate -> true } to emptySet()
        }

        private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK)

        /**
         * One action as a labelled fact: what Nodel did, with the action's own details first (an alarm's time, an event's
         * day), then when the user asked for it, labelled so: written the other way, LFM3 gave the time she asked as the
         * alarm's time and the day she asked as the event's day. Never more than Nodel did.
         */
        internal fun fact(r: ActionsGraph.Rec, whenFirst: Boolean = false): String {
            val day = "${r.at.toLocalDate().format(DAY)} at %02d:%02d".format(r.at.hour, r.at.minute)
            val asked = " You asked for it on $day."
            val forWhat = r.label?.let { ", for: $it" } ?: ""
            val undone = if (r.state == "undone") "; then you undid it, and it was put back" else ""
            val did = when (r.tool) {
                "call" -> "Call to ${r.person}: I opened the dialler (the call itself was on your phone)."
                "send_message" -> "Text to ${r.person}: \"${r.content}\"; I opened Messages with it for you to send."
                "send_email" -> "Email to ${r.person}, subject \"${r.content}\": I opened your email app with it."
                "set_alarm" -> "Alarm to ring at ${r.content}$forWhat: I set it$undone."
                "set_timer" -> "Timer for ${r.content}$forWhat: I started it$undone."
                "create_calendar_event" -> "Calendar event \"${r.content}\" (${r.summary.substringAfter("· ").substringAfter("· ", "")}): I added it to your calendar$undone."
                "delete_calendar_event" -> "Calendar event \"${r.content}\": I deleted it from your calendar$undone."
                "get_directions" -> "Directions to ${r.content}: I opened Maps."
                "create_contact" -> "${r.person}'s number, ${r.content}: I opened Contacts to save it."
                "play_music" -> "Music, ${r.content}: I opened your music app."
                else -> "${r.summary}: ${if (r.state == "opened") "I opened it for you" else "done"}$undone."
            }
            return if (whenFirst) "On $day you asked me for this. " + did else did + asked
        }
    }
}
