package app.nodel.history

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Time questions about people and things, by rule: what a question asks ([parse]) and the reply's own sentences. No
 * model writes a date: asked "When did I first write about Gemma?" and "When did I meet Rosa's husband?", LFM3 answered
 * from note text with dates and people that weren't there (`bench/results/time/`).
 *
 * The answers come from the user's dated notes that name someone or something ([HistoryAsk] finds them through the
 * memory graph: names, other names, merged entities, and the links that say who "Rosa's husband" is).
 */
object HistoryRules {
    /** What a time question asks. [phrase] is how it names someone or something, e.g. "Daniel", "Rosa's husband". */
    sealed interface Ask {
        /** When they first came up: "When did I meet Daniel?" ([met]), "When did I first write about Gemma?". */
        data class First(val phrase: String, val met: Boolean) : Ask
        /** When they last came up: "When did I last see Daniel?" ([saw]), "When did I last mention Sam?". */
        data class Last(val phrase: String, val saw: Boolean) : Ask
        /** Who came up for the first time in a period: "Who did I meet in October?". [label] e.g. "October". */
        data class NewPeople(val from: LocalDate, val to: LocalDate, val label: String) : Ask
        /** Their story: "What happened with Halcyon over time?". */
        data class Story(val phrase: String) : Ask
        /** What the notes said of them before a day: "What did I know about Rosa before November?". */
        data class Before(val phrase: String, val day: LocalDate, val label: String) : Ask
        /**
         * When someone started, left, joined or quit somewhere ("When did Tom leave Northlight?"), or when the user
         * decided, changed their mind, cancelled, signed or agreed about something. [who] is null for "I".
         */
        data class Event(val who: String?, val verb: String, val phrase: String) : Ask
        /** Who someone was to the user at a place, in a period or now: "Who was my contact at Halcyon in June?". */
        data class Staff(val phrase: String, val role: String, val from: LocalDate?, val to: LocalDate?, val label: String?) : Ask
        /** What the user wrote in a period: "What happened in the week of 12 October?", "What did I write in May?". */
        data class Period(val from: LocalDate, val to: LocalDate, val label: String) : Ask
        /**
         * Where the user lives, lived or will live: "Where will I live from January?" ([from]..[to] the period, null for
         * now), or a move: "Where am I moving from in January?" ([move] "from" or "to").
         */
        data class Live(val from: LocalDate?, val to: LocalDate?, val label: String?, val move: String? = null) : Ask
    }

    /**
     * A place the user lives, lived or will live, by memory's dated facts: from [from] (null if unknown) until [until]
     * (null if it hasn't ended), with the words that said it and their day.
     */
    data class Place(val name: String, val from: LocalDate?, val until: LocalDate?, val said: String?, val saidOn: LocalDate?) {
        /** Whether it is an address ("Flat 2, 14 Marlow Terrace, Brighton") rather than a town. */
        val address: Boolean get() = name.any { it.isDigit() }
    }

    /** A note naming someone or something: its day and its words. */
    data class Mention(val day: LocalDate, val text: String)

    /**
     * An answer: [text] to show, [fn] which kind of question it answered (for the log), e.g. "first".
     */
    data class Answer(val text: String, val fn: String)

    /**
     * Returns what [question] asks, or null when it isn't one of the time questions this answers (Ask's other steps
     * then have it, as before).
     *
     * @param today The day "October" or "before November" is read against: the latest such month not after it.
     */
    fun parse(question: String, today: LocalDate): Ask? {
        val q = question.trim().trimEnd('?', '.', '!', ' ').replace('’', '\'').replace(Regex("\\s+"), " ")
        val l = q.lowercase()
        fun subject(m: MatchResult, group: Int) = q.substring(m.groups[group]!!.range).trim().removePrefix("the ").trim()
        Regex("^who (?:did i (?:meet|first (?:write|hear) about)|(?:came|first came) up(?: in my notes)?(?: for the first time)?|" +
            "(?:is|was) new(?: in my notes)?)(?: for the first time)? (?:in|during) (.+)$").find(l)?.let { m ->
            return period(m.groupValues[1], today)?.let { (from, to, label) -> Ask.NewPeople(from, to, label) }
        }
        Regex("^what did i know about (.+?) before (.+)$").find(l)?.let { m ->
            val (from, _, label) = period(m.groupValues[2], today) ?: return null
            return Ask.Before(subject(m, 1), from, label)
        }
        Regex("^when did i (?:first )?(meet|write about|mention|hear about|hear of) (.+)$").find(l)?.let { m ->
            if (m.groupValues[1] != "meet" && !l.startsWith("when did i first")) return null
            return Ask.First(subject(m, 2), met = m.groupValues[1] == "meet")
        }
        Regex("^when did (.+?) first (?:come up|appear)(?: in my notes)?$").find(l)?.let { return Ask.First(subject(it, 1), met = false) }
        Regex("^since when (?:has|have) (.+?) been in my notes$").find(l)?.let { return Ask.First(subject(it, 1), met = false) }
        Regex("^when did i last (see|mention|write about|hear from|talk to|speak to) (.+)$").find(l)?.let { m ->
            return Ask.Last(subject(m, 2), saw = m.groupValues[1] == "see")
        }
        Regex("^when did (.+?) last come up(?: in my notes)?$").find(l)?.let { return Ask.Last(subject(it, 1), saw = false) }
        Regex("^(?:what happened with (.+?) over time|what(?:'s| is) the (?:history|story|timeline) of (.+?)|" +
            "how did (.+?) go,? from start to finish|how has (.+?) changed|(?:give me )?a timeline of (.+?)|tell me the story of (.+?))$").find(l)?.let { m ->
            val g = (1..6).first { m.groups[it] != null }
            return Ask.Story(subject(m, g))
        }
        Regex("^who (?:is|was) my (\\p{L}+) at (.+?)(?: (?:in|during) (.+))?$").find(l)?.let { m ->
            val p = m.groups[3]?.let { g -> period(g.value, today) ?: return null }
            return Ask.Staff(subject(m, 2), m.groupValues[1], p?.first, p?.second, p?.third)
        }
        Regex("^where (?:will|shall) i (?:be )?liv(?:e|ing)(?: (?:from|in|after|by|on) (.+))?$").find(l)?.let { m ->
            val p = m.groups[1]?.let { g -> period(g.value, today, ahead = true) ?: return null }
            return Ask.Live(p?.first ?: today.plusDays(1), p?.second ?: today.plusYears(5), p?.third)
        }
        Regex("^where (?:do|am) i (?:live|living)(?: now)?$").find(l)?.let { return Ask.Live(null, null, null) }
        Regex("^where did i live (?:in|during) (.+)$").find(l)?.let { m ->
            val (from, to, label) = period(m.groupValues[1], today) ?: return null
            return Ask.Live(from, to, label)
        }
        Regex("^where am i moving(?: (to|from))?(?: (?:in|on) (.+))?$").find(l)?.let { m ->
            val p = m.groups[2]?.let { g -> period(g.value, today, ahead = true) ?: return null }
            return Ask.Live(p?.first ?: today, p?.second ?: today.plusYears(5), p?.third, move = m.groups[1]?.value ?: "to")
        }
        Regex("^when am i moving(?: house)?$").find(l)?.let { return Ask.Live(today, today.plusYears(5), null, move = "to") }
        Regex("^what happened (?:in|during) the week of (.+)$").find(l)?.let { m ->
            val monday = (date(m.groupValues[1], today) ?: return null).with(DayOfWeek.MONDAY)
            return Ask.Period(monday, monday.plusDays(6), "the week of ${day(monday, today)}")
        }
        Regex("^what did i (?:write|note)(?: about)? (?:in|during) (.+)$").find(l)?.let { m ->
            val (from, to, label) = period(m.groupValues[1], today) ?: return null
            return Ask.Period(from, to, label)
        }
        Regex("^when did i (decide|change my mind|cancel|sign|agree)(?: about| on| to| with)? (.+)$").find(l)?.let { m ->
            return Ask.Event(null, m.groupValues[1], subject(m, 2))
        }
        Regex("^when did (i|.+?) (start|leave|join|quit)(?: working)?(?: at| for| with)? (.+)$").find(l)?.let { m ->
            val who = m.groupValues[1].takeIf { it != "i" }?.let { subject(m, 1) }
            return Ask.Event(who, m.groupValues[2], subject(m, 3))
        }
        return null
    }

    /**
     * Returns the sentence of [text] that names one of [names] (whole words, any case), with the sentence before when
     * this one starts with a pronoun ("His sister is called Rosa." is said of Daniel); cut at about 200 characters.
     * Null if none names them.
     */
    fun sentence(text: String, names: Collection<String>): String? {
        val sentences = SENTENCES.split(text.trim()).map { it.trim() }.filter { it.isNotEmpty() }
        val i = sentences.indexOfFirst { s -> names.any { n -> mentions(s, n) } }.takeIf { it >= 0 } ?: return null
        val s = if (i > 0 && PRONOUN.containsMatchIn(sentences[i])) sentences[i - 1] + " " + sentences[i] else sentences[i]
        return if (s.length <= 200) s else s.take(197).substringBeforeLast(' ').trimEnd(',', ';', ' ') + "…"
    }

    /**
     * Returns whether [text] names [name]: as whole words in any case, or by every word of it but a title, whatever its
     * dots and initials ("Dr. Okafor" names Dr Okafor: with the dot missed, Dr Okafor was "new in December").
     */
    fun mentions(text: String, name: String): Boolean = named(text, name) || app.nodel.memory.WhoIsModel.names(text, name)

    /** Returns whether [text] has [name] as a whole word or words, in any case (a phrase such as "changed my mind" too). */
    fun named(text: String, name: String): Boolean =
        name.length >= 2 && Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(name) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(text)

    /**
     * Where the user lives, lived or will live, from memory's dated facts about it ([places]): a move that starts in the
     * asked period first ("From Sat 9 Jan 2027 you'll live at …, your note of Fri 20 Nov: “…”"), else what held then; an
     * address before a town when both do. Null when memory has nothing for it (another step may know).
     */
    fun live(ask: Ask.Live, places: List<Place>, today: LocalDate): String? {
        fun holds(p: Place, d: LocalDate) = (p.from == null || !p.from.isAfter(d)) && (p.until == null || p.until.isAfter(d))
        fun best(ps: List<Place>) = ps.filter { it.address }.ifEmpty { ps }
        fun said(p: Place) = p.said?.let { s -> " (" + (p.saidOn?.let { "your note of ${day(it, today)}: " } ?: "") + "“$s”)" }.orEmpty()
        val upcoming = best(places.filter { p -> p.from != null && p.from.isAfter(today) && (ask.from == null || !p.from.isBefore(ask.from)) &&
            (ask.to == null || !p.from.isAfter(ask.to)) }).sortedBy { it.from }
        if (ask.move != null) {
            val next = upcoming.firstOrNull() ?: return null
            val before = best(places.filter { holds(it, next.from!!.minusDays(1)) && it != next })
            return if (ask.move == "from") (if (before.isEmpty()) null else "You're moving from ${before.joinToString(" and ") { it.name }} to ${next.name} on ${day(next.from!!, today)}${said(next)}.")
            else "You're moving to ${next.name} on ${day(next.from!!, today)}${said(next)}."
        }
        if (ask.from != null && upcoming.isNotEmpty()) return "From ${day(upcoming.first().from!!, today)} you'll live at ${upcoming.first().name}${said(upcoming.first())}."
        val at = ask.to?.takeIf { !it.isAfter(today) } ?: ask.from?.takeIf { it.isAfter(today) } ?: today
        val now = best(places.filter { holds(it, at) })
        if (now.isEmpty()) return null
        val verb = if (at.isBefore(today.minusDays(1))) "lived" else "live"
        val then = ask.label?.let { " in $it" } ?: ""
        val next = if (ask.from == null) upcoming.firstOrNull()?.let { " From ${day(it.from!!, today)}: ${it.name}${said(it)}." }.orEmpty() else ""
        return "You $verb at ${now.joinToString(" and ") { it.name }}$then.$next"
    }

    /** "Your notes first mention Daniel on Mon 12 Oct: “…”", or that they don't mention them. */
    fun first(name: String, m: Mention?, names: Collection<String>, today: LocalDate): String =
        if (m == null) "Your notes don't mention $name."
        else "Your notes first mention $name on ${day(m.day, today)}: “${sentence(m.text, names) ?: m.text.take(160)}”"

    /** "Your notes last mention Sam on Sat 24 Oct: “…”", or that they don't mention them. */
    fun last(name: String, m: Mention?, names: Collection<String>, today: LocalDate): String =
        if (m == null) "Your notes don't mention $name."
        else "Your notes last mention $name on ${day(m.day, today)}: “${sentence(m.text, names) ?: m.text.take(160)}”"

    /** "New in your notes in October: Daniel (Mon 12 Oct) and Rosa (Thu 15 Oct).", first come first. */
    fun newPeople(label: String, people: List<Pair<String, LocalDate>>, today: LocalDate): String {
        if (people.isEmpty()) return "No one new came up in your notes in $label."
        val listed = people.sortedBy { it.second }.map { (n, d) -> "$n (${day(d, today)})" }
        return "New in your notes in $label: ${and(listed)}."
    }

    /**
     * A thing's story: each note that names it, oldest first, as "Wed 6 May: “…”", at most [MAX_LINES] (then how many
     * more). [also] names who it was told through, e.g. "Gemma, who works there".
     */
    fun story(name: String, ms: List<Mention>, names: Collection<String>, today: LocalDate, also: String? = null): String {
        if (ms.isEmpty()) return "Your notes don't mention $name."
        val head = "$name in your notes${also?.let { " (with $it)" } ?: ""}, " +
            (if (ms.size == 1) "once, on ${day(ms[0].day, today)}" else "${ms.size} times from ${day(ms.first().day, today)} to ${day(ms.last().day, today)}") + ":"
        val lines = ms.take(MAX_LINES).map { "• ${day(it.day, today)}: “${sentence(it.text, names) ?: it.text.take(160)}”" }
        return (listOf(head) + lines + listOfNotNull((ms.size - MAX_LINES).takeIf { it > 0 }?.let { "and $it more" })).joinToString("\n")
    }

    /** What the notes said of someone before a day: their notes before it, as [story] lists them. */
    fun before(name: String, label: String, ms: List<Mention>, names: Collection<String>, today: LocalDate): String {
        if (ms.isEmpty()) return "Your notes don't mention $name before $label."
        val lines = ms.take(MAX_LINES).map { "• ${day(it.day, today)}: “${sentence(it.text, names) ?: it.text.take(160)}”" }
        return (listOf("Before $label, your notes said of $name:") + lines +
            listOfNotNull((ms.size - MAX_LINES).takeIf { it > 0 }?.let { "and $it more" })).joinToString("\n")
    }

    /**
     * When something happened: the first note with a sentence that names it and a form of the verb ("left",
     * "decided", "changed my mind"). Without one: for starting, leaving, joining or quitting, that the notes don't say,
     * rather than a guess; for the others null, since a note may say it in other words ("told them I can't take it
     * on"), and the notes search looks.
     */
    fun event(who: String?, verb: String, place: String, ms: List<Mention>, names: Collection<String>, today: LocalDate): String? {
        val forms = VERBS[verb] ?: listOf(verb)
        for (m in ms) {
            val s = SENTENCES.split(m.text).firstOrNull { s -> names.any { mentions(s, it) } && forms.any { named(s, it) } &&
                (who == null || mentions(s, who)) } ?: continue
            return "On ${day(m.day, today)} you wrote: “${s.trim()}”"
        }
        val past = mapOf("start" to "started", "leave" to "left", "join" to "joined", "quit" to "quit")[verb] ?: return null
        return "Your notes don't say when ${who ?: "you"} $past $place."
    }

    /**
     * Who someone was to the user at a place: "Your contact at Halcyon in June: Gemma (first in your notes on Wed 6 May:
     * “…”).", or that the notes don't say.
     *
     * @param people Each with the first note that names them, if any.
     */
    fun staff(role: String, place: String, label: String?, people: List<Pair<String, Mention?>>, today: LocalDate): String {
        val at = "your $role at $place" + (label?.let { " in $it" } ?: "")
        if (people.isEmpty()) return "Your notes don't say who $at was."
        val listed = people.map { (n, m) -> if (m == null) n else "$n (first in your notes on ${day(m.day, today)}: “${sentence(m.text, listOf(n)) ?: m.text.take(160)}”)" }
        return at.replaceFirstChar { it.uppercase() } + ": " + and(listed) + "."
    }

    /** What the user wrote in a period: each note's opening, oldest first; or that the notes have nothing from it. */
    fun written(label: String, ms: List<Mention>, today: LocalDate): String {
        if (ms.isEmpty()) return "Your notes don't have anything from $label."
        val lines = ms.take(MAX_LINES).map { "• ${day(it.day, today)}: “${opening(it.text)}”" }
        return (listOf("In $label you wrote ${ms.size} ${if (ms.size == 1) "note" else "notes"}:") + lines +
            listOfNotNull((ms.size - MAX_LINES).takeIf { it > 0 }?.let { "and $it more" })).joinToString("\n")
    }

    /** The start of a note: whole sentences up to about 200 characters (at least the first, cut if longer). */
    fun opening(text: String): String {
        val sentences = SENTENCES.split(text.trim()).map { it.trim() }.filter { it.isNotEmpty() }
        val out = StringBuilder()
        for (x in sentences) { if (out.isNotEmpty() && out.length + x.length > 200) break; if (out.isNotEmpty()) out.append(' '); out.append(x) }
        return if (out.length <= 220) out.toString() else out.take(197).toString().substringBeforeLast(' ') + "…"
    }

    /** Returns the day [text] names ("12 October", "October 12", "12th of October 2026"); the latest not after [today]. */
    fun date(text: String, today: LocalDate): LocalDate? {
        val t = text.lowercase()
        val months = MONTHS.joinToString("|")
        val (d, mon, y) = Regex("\\b(\\d{1,2})(?:st|nd|rd|th)?(?: of)? ($months)(?:,? (\\d{4}))?\\b").find(t)?.let { Triple(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
            ?: Regex("\\b($months) (\\d{1,2})(?:st|nd|rd|th)?(?:,? (\\d{4}))?\\b").find(t)?.let { Triple(it.groupValues[2], it.groupValues[1], it.groupValues[3]) }
            ?: return null
        val month = MONTHS.indexOf(mon) + 1
        val day = d.toInt()
        return runCatching {
            y.toIntOrNull()?.let { LocalDate.of(it, month, day) } ?: LocalDate.of(today.year, month, day).let { if (it.isAfter(today)) it.minusYears(1) else it }
        }.getOrNull()
    }

    /** At most this many notes a story lists. */
    const val MAX_LINES = 10

    private fun and(items: List<String>) = if (items.size <= 1) items.joinToString() else items.dropLast(1).joinToString(", ") + " and " + items.last()

    /** "Mon 12 Oct", with the year when it isn't [today]'s. */
    fun day(d: LocalDate, today: LocalDate): String =
        d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", Locale.UK))

    /**
     * Returns the period [text] names ("October", "in October 2026", "December"): its first and last day and how to
     * say it; the latest such month not after [today] when no year is given. Null if it names no month.
     */
    fun period(text: String, today: LocalDate, ahead: Boolean = false): Triple<LocalDate, LocalDate, String>? {
        val m = Regex("\\b(${MONTHS.joinToString("|")})(?:\\s+(\\d{4}))?\\b").find(text.lowercase()) ?: return null
        val month = MONTHS.indexOf(m.groupValues[1]) + 1
        // Looking back (what happened), the latest such month not after today; looking ahead (where will I live), the
        // first not before today's.
        val year = m.groupValues[2].toIntOrNull() ?: if (ahead) (if (month >= today.monthValue) today.year else today.year + 1)
            else if (month <= today.monthValue) today.year else today.year - 1
        val first = LocalDate.of(year, month, 1)
        val label = m.groupValues[1].replaceFirstChar { it.uppercase() } + if (m.groupValues[2].isNotEmpty() || year != today.year) " $year" else ""
        return Triple(first, first.withDayOfMonth(first.lengthOfMonth()), label)
    }

    private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october",
        "november", "december")
    // Where a sentence ends: after . ! or ?, but not after a title or an initial ("Dr. Okafor", "Dr A. Okafor").
    private val SENTENCES = Regex("(?<![A-Z]\\.)(?<!(?:Dr|Mr|Ms|St)\\.)(?<!Mrs\\.)(?<!Prof\\.)(?<=[.!?])\\s+|\\n+")
    private val PRONOUN = Regex("^(?:he|she|they|his|her|their|it|its)\\b", RegexOption.IGNORE_CASE)
    private val VERBS = mapOf(
        "start" to listOf("start", "started", "starting", "starts", "began", "begin", "joined"),
        "leave" to listOf("leave", "left", "leaving", "leaves", "quit", "quitting"),
        "join" to listOf("join", "joined", "joining", "joins", "started"),
        "quit" to listOf("quit", "quitting", "left", "leaving"),
        "decide" to listOf("decide", "decided", "deciding", "decision"),
        "change my mind" to listOf("changed my mind", "change my mind", "changing my mind", "changed our minds"),
        "cancel" to listOf("cancel", "cancelled", "canceled", "cancelling"),
        "sign" to listOf("sign", "signed", "signing"),
        "agree" to listOf("agree", "agreed", "agreeing"),
    )
}
