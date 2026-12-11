package app.nodel.plans

import android.util.Log
import app.nodel.agent.RouterRules
import app.nodel.core.ai.Decider
import app.nodel.memory.NodelMemory
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Plans' questions answered from Plans' part of the memory graph ([PlansGraph]): when something is, what is on a day,
 * what the user promised and to whom, what someone promised the user, what the user needs to do, and who a plan is with.
 *
 * The question's words allow some functions ("promise" allows the promises; "when" allows when); d1 chooses among them;
 * code picks the records by the names, days and words the question has, and states them as labelled facts, one a line
 * ("You promised Tom: send the Leeds deck, by Sunday 22 November 2026."), so who promised whom is a field, not
 * something a model reads from a diary sentence. Null when the question isn't about plans or nothing fits: the notes
 * answer it. Limits: a record's "what" is the note's own clause, trimmed by rule; English.
 *
 * The phone's calendar is read too, when the user lets Nodel read it ([app.nodel.core.time.PhoneCalendar]): its events in the month before
 * and the four after today join the graph's records, with the calendar's exact day and time ("When am I seeing Priya?":
 * "Dinner with Priya, Thursday 17 December at 19:30"). They are read for the question and not kept.
 *
 * @param calendar The phone's calendar; null leaves it out.
 * @param today For "coming up"; the phone's date.
 */
class PlansAsk(private val memory: NodelMemory, private val decider: Decider, private val graph: PlansGraph,
               private val calendar: app.nodel.core.time.PhoneCalendar? = null, private val today: () -> LocalDate = { LocalDate.now() }) {
    /** Plans' functions, each with what it answers (d1 reads these). */
    enum class Fn(val means: String) {
        WHEN("When something happens or is due: the day and time of a lunch, an appointment, a viewing, an opening, a visit, a promise."),
        ON_DAY("What is happening on a day or in a month, or what is coming up."),
        MY_PROMISES("What the user promised, agreed or said they would do, and to whom."),
        THEIR_PROMISES("What someone else promised or said they would do for the user, and when."),
        TO_DO("What the user needs to do, or do by a day."),
        WHO("Who a plan is with, or who is hosting it."),
    }

    /**
     * An answer.
     *
     * @property text The agent's own reply, the facts as sentences.
     * @property facts The same, one labelled fact a line, for the reply model ([app.nodel.agent.AgentReplyModel]).
     * @property fromCalendar True when an event in the phone's calendar is among them.
     * @property names The people the question named, as the records have them ("Priya", "Pri"), for a follow-up ([PlansFollow]).
     */
    data class Answer(val text: String, val fn: Fn, val facts: String, val fromCalendar: Boolean = false, val names: List<String> = emptyList())

    internal data class Rec(val label: String, val what: String, val on: LocalDate?, val at: String?, val month: Boolean, val by: String?,
                            val to: String?, val people: List<String>, val written: LocalDate, val sentence: String,
                            val context: String? = null, val places: List<String> = emptyList())

    /**
     * The answer to [question] from Plans' graph.
     *
     * @return The answer; null when the question isn't about plans or promises, or no record fits it.
     */
    suspend fun answer(question: String): Answer? {
        if (!RouterRules.isQuestion(question)) return null
        val q = question.lowercase().replace('’', '\'')
        if (!ASKS.containsMatchIn(q)) return null
        // Whether a promise was kept, or a thing done, isn't in the records: the notes say ("I'm keeping my promise to her").
        if (KEPT.containsMatchIn(q)) return null
        val noted = load()
        val events = runCatching { calendar?.events(today().minusDays(31), today().plusDays(123)) }.getOrNull().orEmpty()
        val recs = noted + events.map { event(it, noted) }
        if (recs.isEmpty()) return null
        // The names the question gives, as the records have them: whole, or one the short form of the other ("Pri", "Priya").
        val capitals = Regex("\\b[A-Z][\\p{L}'’]+").findAll(question).map { it.value.lowercase().removeSuffix("'s").removeSuffix("’s") }.toList()
        val names = recs.flatMap { it.people + listOfNotNull(it.by, it.to) }.filter { it != PlanWords.ME }.distinctBy { it.lowercase() }
            .filter { n ->
                val low = n.lowercase()
                Regex("(?<![\\p{L}])" + Regex.escape(low) + "(?:'s)?(?![\\p{L}])").containsMatchIn(q) ||
                    capitals.any { c -> low.length >= 3 && c.length >= 3 && (c.startsWith(low) || low.startsWith(c)) }
            }
        val days = PlanText.dates(q, today())
        // "When am I seeing Priya?" asks about Priya, not about seeing: the verb isn't the topic, or nothing matched it.
        val seeing = names.isNotEmpty() && Regex("\\b(?:see|seeing|meet|meeting|catch(?:ing)? up with|visit|visiting|hang(?:ing)? out with)\\s+(?:" +
            names.joinToString("|") { Regex.escape(it.lowercase()) } + ")\\b").containsMatchIn(q)
        val topic = stems(q) - names.flatMap { stems(it.lowercase()) }.toSet() - days.flatMap { stems(it.second) }.toSet() -
            (if (seeing) SEEING else emptySet())
        val fn = choose(question, q, days.isNotEmpty()) ?: return null
        // A bare "When?" or "Who?" names nothing to look for, and every record isn't an answer (it listed a year of plans):
        // Ask's other steps take it, with the exchange before it.
        if ((fn == Fn.WHEN || fn == Fn.WHO) && names.isEmpty() && days.isEmpty() && topic.isEmpty()) return null
        Log.i(TAG, "\"$question\" → $fn names=$names days=${days.map { it.first }} topic=$topic")
        fun involves(r: Rec) = names.isEmpty() || names.any { n -> (r.people + listOfNotNull(r.by, r.to)).any { it.equals(n, true) } || n.lowercase() in r.what.lowercase() }
        fun score(r: Rec) = (stems(listOfNotNull(r.what, r.sentence, r.context).joinToString(" ").lowercase()) intersect topic).size
        // "my next dentist appointment": from today on. "When am I seeing Priya?": from today on if anything is coming up.
        val next = NEXT.containsMatchIn(q)
        // Seeing someone, unless it's in the past, is about what's coming: speech writes "When am I seeing Priya?" down as
        // "When I'm seeing Priya.", and without "am I" every past plan with her was read out for 28 seconds.
        val ahead = next || FUTURE.containsMatchIn(q) || (seeing && !PAST.containsMatchIn(q))
        fun onDays(r: Rec) = r.on != null && days.any { (d, _, month) -> if (month) r.on.year == d.year && r.on.month == d.month else r.on == d }
        // The records about the question's words: those with the most of them, and at least half. One shared word isn't
        // enough ("When is Priya moving out of her flat?" found the flat viewing), and then the notes answer.
        fun topical(rs: List<Rec>): List<Rec> {
            if (topic.isEmpty()) return rs
            val best = rs.maxOfOrNull(::score) ?: 0
            return if (best == 0 || best * 2 < topic.size) emptyList() else rs.filter { score(it) == best }
        }
        val promises = recs.filter { it.label == "Promise" }
        // "When am I seeing Tom?" with nothing coming up: said so, with the last time, not the past as if it were ahead
        // (the reply model wrote "You need to see Tom on 22 March" from a promise long gone).
        if (fn == Fn.WHEN && ahead && !next && names.isNotEmpty()) {
            val theirs = recs.filter(::involves)
            if (topical(theirs.filter { it.on != null && it.on >= today() }).isEmpty()) {
                val last = topical(theirs).filter { it.on != null && it.on < today() }.maxByOrNull { it.on!! } ?: return null
                val said = listOf("Nothing is coming up with ${names.first()} in your calendar or notes.", "The last: ${fact(last)}")
                return Answer(said.joinToString(" "), fn, said.joinToString("\n") { "- $it" }, last.label == EVENT, names)
            }
        }
        val chosen = when (fn) {
            Fn.WHEN -> {
                val theirs = recs.filter(::involves)
                val coming = topical(theirs.filter { it.on != null && it.on >= today() })
                (if (next || ahead && coming.isNotEmpty()) coming else topical(theirs)).sortedBy { it.on ?: LocalDate.MAX }
            }
            Fn.ON_DAY -> if (days.isNotEmpty()) recs.filter(::onDays) else recs.filter { it.on != null && it.on >= today() && it.on <= today().plusDays(31) }
            Fn.MY_PROMISES -> topical(promises.filter { it.by == PlanWords.ME && (names.isEmpty() || names.any { n -> it.to.equals(n, true) || n.lowercase() in it.what.lowercase() }) })
            Fn.THEIR_PROMISES -> topical(promises.filter { it.by != PlanWords.ME && involves(it) })
            Fn.TO_DO -> (recs.filter { it.label == "Deadline" } + promises.filter { it.by == PlanWords.ME && it.on != null })
                .filter(::involves).filter { days.isEmpty() || (it.on != null && days.any { d -> it.on <= d.first }) }.let { topical(it) }
            Fn.WHO -> topical(recs).filter { r -> r.people.isNotEmpty() || (r.to != null && r.to != PlanWords.ME) || (r.by != null && r.by != PlanWords.ME) }
        }.distinctBy { listOf(it.label, it.what, it.on) }
            // A note's plan the calendar also has, on the same day at the same time, is said once, as the calendar has it.
            .let { rs -> rs.filter { r -> r.label == EVENT || rs.none { e -> e.label == EVENT && e.on == r.on && e.at != null && e.at == r.at?.take(5) } } }
            .take(6)
        if (chosen.isEmpty()) return null
        val facts = chosen.map(::fact)
        val fromCalendar = chosen.any { it.label == EVENT }
        // "What time does the Leeds opening start?" with no time noted: say so, rather than give the day as the answer
        // (said plainly, it stopped the agents' replies claiming what wasn't found).
        if (TIME_ASKED.containsMatchIn(q) && chosen.none { it.at != null })
            return Answer("I don't have the time in your notes. " + facts.joinToString(" "), fn,
                (facts + "No time is noted for it.").joinToString("\n") { "- $it" }, fromCalendar, names)
        return Answer(facts.joinToString(" "), fn, facts.joinToString("\n") { "- $it" }, fromCalendar, names)
    }

    // The question's words allow the functions that can answer it; d1 chooses among them.
    private suspend fun choose(question: String, q: String, hasDays: Boolean): Fn? {
        val options = buildMap {
            if (WHEN_ASKED.containsMatchIn(q)) put(Fn.WHEN, Fn.WHEN.means)
            if (hasDays || COMING.containsMatchIn(q)) put(Fn.ON_DAY, Fn.ON_DAY.means)
            if (PROMISE.containsMatchIn(q) && MINE.containsMatchIn(q)) put(Fn.MY_PROMISES, Fn.MY_PROMISES.means)
            if (PROMISE.containsMatchIn(q) || THEIRS.containsMatchIn(q)) put(Fn.THEIR_PROMISES, Fn.THEIR_PROMISES.means)
            if (TO_DO.containsMatchIn(q)) put(Fn.TO_DO, Fn.TO_DO.means)
            if (q.trimStart().startsWith("who")) put(Fn.WHO, Fn.WHO.means)
        }
        if (options.isEmpty()) return null
        if (options.size == 1) return options.keys.first()
        val p = runCatching { if (decider.isInstalled()) decider.choose("Question: $question", QUESTION, options.mapKeys { it.key.name }) else null }
            .getOrNull() ?: return options.keys.first()
        return p.maxByOrNull { it.value }?.key?.let { Fn.valueOf(it) }
    }

    // One record as a labelled fact: who did what, when, with whom, and the note's date marked as the note's.
    private fun fact(r: Rec): String {
        val day = r.on?.let { if (r.month) " in " + it.format(MONTH) else (if (r.label == "Plan") " on " else ", by ") + it.format(DAY) }.orEmpty()
        val time = r.at?.let { " at ${it.take(5)}" }.orEmpty()
        val others = r.people.filter { it != r.by && it != r.to && it !in r.places }
        val with = others.takeIf { it.isNotEmpty() }?.let { "; with ${it.joinToString(", ")}" }.orEmpty() +
            r.places.takeIf { it.isNotEmpty() }?.let { "; at ${it.joinToString(", ") { p -> p.replaceFirstChar(Char::uppercaseChar) }}" }.orEmpty()
        val noted = "; noted ${r.written.format(DAY)}"
        if (r.label == EVENT) return "In your calendar: ${r.what}, ${r.on!!.format(DAY)}${time.ifEmpty { " (all day)" }}" +
            r.places.firstOrNull()?.let { "; at $it" }.orEmpty() + "."
        return when {
            r.label == "Plan" -> "Plan: ${r.what}$day$time$with$noted."
            r.label == "Deadline" -> "You need to: ${r.what}$day$noted."
            r.by == PlanWords.ME -> "You promised${r.to?.takeIf { it != PlanWords.ME }?.let { " $it" }.orEmpty()}: ${r.what}$day$time$with$noted."
            else -> "${r.by} promised you: ${r.what}$day$time$noted."
        }
    }

    private suspend fun load(): List<Rec> = graph.lock.withLock {
        memory.use { m ->
            m.client.db.runRaw("""
                MATCH (x) WHERE x:Plan OR x:Promise OR x:Deadline
                OPTIONAL MATCH (x)-[:WITH_PERSON|PROMISED_TO|PROMISED_BY|FOR_PERSON]->(e:Entity)
                RETURN labels(x)[0] AS label, x.what AS what, toString(coalesce(x.on, x.due)) AS on, x.at AS at, x.month AS month,
                       x.by AS by, x.to AS to, collect(DISTINCT e.name) AS people, toString(x.written) AS written, x.sentence AS sentence,
                       x.context AS context, [p IN collect(DISTINCT CASE WHEN e.type = 'LOCATION' THEN e.name END) WHERE p IS NOT NULL] AS places
            """.trimIndent(), emptyMap()).mapNotNull { r ->
                Rec(r["label"] as? String ?: return@mapNotNull null, r["what"] as? String ?: return@mapNotNull null,
                    (r["on"] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }, r["at"] as? String, r["month"] == true,
                    r["by"] as? String, r["to"] as? String, (r["people"] as? List<*>).orEmpty().mapNotNull { it as? String },
                    (r["written"] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null,
                    r["sentence"] as? String ?: "", r["context"] as? String, (r["places"] as? List<*>).orEmpty().mapNotNull { it as? String })
            }
        }
    }

    companion object {
        const val TAG = "NodelPlansAsk"
        /** A calendar event's record label; it isn't in the graph. */
        internal const val EVENT = "Event"

        /**
         * Returns [e] as a record: its title is what, its day and time are the calendar's, and the people in it are the
         * names other records have that its title says, or a capitalised name after "with" ("Dinner with Priya").
         */
        internal fun event(e: app.nodel.core.time.CalendarEvent, others: List<Rec>): Rec {
            val known = others.flatMap { it.people + listOfNotNull(it.by, it.to) }.filter { it != PlanWords.ME }.distinct()
            val title = e.title
            val named = known.filter { n -> Regex("(?<![\\p{L}])" + Regex.escape(n) + "(?:'s|’s)?(?![\\p{L}])", RegexOption.IGNORE_CASE).containsMatchIn(title) }
            val withWho = Regex("\\bwith ((?:[A-Z][\\p{L}'’-]+)(?:(?:,| and| &) [A-Z][\\p{L}'’-]+)*)").find(title)?.groupValues?.get(1)
                ?.split(Regex(",| and | & ")).orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
            val people = (named + withWho).distinctBy { it.lowercase() }
            return Rec(EVENT, title, e.start.toLocalDate(), if (e.allDay) null else e.start.toLocalTime().toString().take(5), false, null, null,
                people, e.start.toLocalDate(), title, null, listOfNotNull(e.location))
        }
        private const val QUESTION = "Which of these answers the question?"
        private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK)
        private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK)

        // A question about plans or promises: a "when", a day, a promise, something to do, something coming up.
        private val ASKS = Regex("\\b(?:when|what time|what date|what day|until when|date of|coming up|planned|happening|doing on|promise\\w*|agreed|" +
            "said i'd|did i say|need to do|have to do|to do before|deadline|appointment|check-up|viewing|visit\\w*|lunch|opening|hosting|presenting)\\b")
        private val WHEN_ASKED = Regex("^(?:\\w+ )?(?:when|what time|what date|what day|until when)\\b|\\bwhat's the date\\b|\\bdate of\\b|\\bby when\\b")
        private val COMING = Regex("\\b(?:coming up|planned|happening|doing on|on the \\d|what's on)\\b")
        private val PROMISE = Regex("\\b(?:promise\\w*|agreed|said i'd|say i'd|did i say|owe)\\b")
        private val MINE = Regex("\\b(?:i|i've|i'd|me|my)\\b")
        private val THEIRS = Regex("\\b(?:say|said) (?:\\w+ )?(?:would|'d|will)\\b|\\b(?:paying|pay me|hold)\\b")
        private val KEPT = Regex("\\b(?:did i keep|have i kept|did i do|have i done|did i finish|have i finished|did i send|have i sent)\\b")
        private val TIME_ASKED = Regex("\\bwhat time\\b|\\bat what time\\b|\\bhow late\\b")
        private val NEXT = Regex("\\b(?:next|upcoming|coming)\\b")
        private val FUTURE = Regex("\\b(?:am i|are we|will i|will we|shall we|i'll|we'll|going to|i'm|i am|we're)\\b")
        private val PAST = Regex("\\b(?:did|was|were|had|last|ago|saw|met|visited)\\b")
        private val SEEING = setOf("see", "meet", "catch", "visit", "hang", "out")
        private val TO_DO = Regex("\\b(?:need to|have to|must|to do|deadline|before the|by when)\\b")
        private val STOP = setOf("when", "what", "time", "date", "day", "until", "the", "and", "did", "does", "do", "is", "are", "was", "were", "my", "me", "you",
            "your", "for", "with", "about", "promise", "promised", "agreed", "said", "say", "need", "have", "next", "coming", "up", "planned", "happening",
            "doing", "on", "in", "at", "to", "of", "who", "who's", "whos", "which", "how", "anyone", "anything", "this", "that", "there", "i'd", "i'm",
            "i've", "it", "be", "will", "would", "going", "am", "a", "an", "by", "before", "after", "keep",
            "her", "his", "him", "she", "they", "them", "their", "our", "its", "mine", "yours", "hers")

        // A word's stem, the way Ask's quotes match words ("presenting" is "present"); "60th" and a voice note's
        // "sixtieth" are one.
        internal fun stems(text: String): Set<String> = Regex("[a-z0-9']+").findAll(text).map { it.value.trim('\'').removeSuffix("'s") }
            .map { ORDINAL_WORDS[it] ?: it.replace(Regex("^(\\d+)(?:st|nd|rd|th)$"), "$1") }
            .filter { it.length > 1 && it !in STOP }.map { if (it.all(Char::isDigit)) it else it.replace(Regex("(?:ing|ed|es|s)$"), "") }
            .filter { it.length > 1 }.toSet()

        private val ORDINAL_WORDS = mapOf("twentieth" to "20", "thirtieth" to "30", "fortieth" to "40", "fiftieth" to "50", "sixtieth" to "60",
            "seventieth" to "70", "eightieth" to "80", "ninetieth" to "90", "hundredth" to "100", "eighteenth" to "18", "twenty-first" to "21")
    }
}
