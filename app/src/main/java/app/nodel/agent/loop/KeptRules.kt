package app.nodel.agent.loop

import app.nodel.retrieval.AskEngine
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * "Did I keep my promises?", answered by rule from the user's follow-up outcomes (what Nodel asked and what they
 * answered, or the note that showed it done), in Nodel's own sentences: no model words the reply, which can't then say
 * "yes" for a promise that was only made.
 *
 * Two kinds of question:
 * - One thing: "Did I send Tom the Leeds deck?", "Have I told the bank about my new address?", "Did the Leeds deck go to
 *   Tom?". Answered only when the question names what an outcome is about (its people or things, two words in common
 *   or one with a matching verb, one of them from the promise itself or two from the note that showed it done) and its
 *   verb fits the outcome's.
 * - A list: "Did I keep my promises?", "What have I still not done that I said I would?", "Which promises did I keep in
 *   November?", "Is there anything I said I'd do and then dropped?", "What did I promise Tom, and did I do it?". What is
 *   still to do or dropped is answered only when the question says it's about the user's promises ("promised", "said
 *   I'd"), so "Does Jonah still owe me anything?" stays Finance's.
 *
 * Left to the other agents: messages, emails and calls (Actions, unless the question says "like I said"), and paying
 * ([money]: Finance first, which answers from its own records; being paid or owed is Finance's alone).
 *
 * Limits: an outcome is only what check-ins follow up (the user's own promises and deadlines in Plans, and promises in
 * their texts), so "Did Jonah pay me back?" is not here; wording outside the verbs below ("Did I make it to Mum's?")
 * isn't matched; and it reads words, not meaning: "Did I send Gemma the icon source files?" would be answered with
 * "Sent Gemma all 24 website icons" (a promise about icons, for Gemma). Reading the rest of the note, through its
 * source in the graph, would tell them apart; not done.
 */
object KeptRules {
    /**
     * One outcome, as Follow-ups' part of the graph keeps it.
     *
     * @property task What was to be done, e.g. "send the Leeds deck to Tom".
     * @property answer "kept", "not_yet", "dropped" or null; [how] "checkin", "note", "message" or "todo".
     */
    data class Kept(val task: String, val sentence: String, val written: LocalDate, val due: LocalDate?, val askOn: LocalDate,
                    val asks: Int, val answer: String?, val answeredOn: LocalDate?, val how: String?, val evidence: String?, val person: String)

    /** A reply, and which kind of question it answered ("one", "list", "outstanding", "dropped", "person"). */
    data class Answer(val text: String, val fn: String)

    /** True when [question] is about paying (Finance answers those first, from its own records). */
    fun money(question: String) = MONEY.containsMatchIn(question.lowercase())

    /**
     * The answer to [question] from [outcomes], or null when it isn't one of these questions or names no outcome.
     *
     * @param today For "in November" (the latest November begun) and what is due.
     */
    fun answer(question: String, outcomes: List<Kept>, today: LocalDate): Answer? {
        val q = question.lowercase().replace('’', '\'').trim()
        if (outcomes.isEmpty() || NOT_MINE.containsMatchIn(q)) return null   // being paid, being owed: Finance's
        val promised = PROMISE_WORDS.containsMatchIn(q)
        if (promised && DROPPED.containsMatchIn(q)) return dropped(outcomes)
        if (promised && OUTSTANDING.containsMatchIn(q)) return outstanding(outcomes)
        if (LIST.containsMatchIn(q)) return list(outcomes, AskEngine.monthRange(question, today))
        PERSON_LIST.find(q)?.let { return person(it.groupValues[1], outcomes) }
        if (!ONE.containsMatchIn(q)) return null
        val verb = questionVerb(q)
        if (verb in CHANNELS && !PROMISED.containsMatchIn(q)) return null   // a text, an email, a call: Actions'
        if (verb in NOT_DOING) return null
        val words = AskEngine.stems(q) - GENERIC - setOfNotNull(verb?.let { AskEngine.stems(it).firstOrNull() })
        // Names the question gives (a capital inside it: "Gemma", "Tom"), which say whom, not what.
        val names = AskEngine.stems(Regex("(?<=\\s)[A-Z][a-z]+").findAll(question).joinToString(" ") { it.value })
        val best = outcomes.map { o -> o to score(words, verb, o, names) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first ?: return null
        return Answer(one(best), "one")
    }

    // How well an outcome fits: words in common (people and things), 2 or more, or 1 with a verb that fits; 0 if none
    // or the verbs don't fit.
    private fun score(words: Set<String>, verb: String?, o: Kept, names: Set<String> = emptySet()): Int {
        // Words of the promise itself count double; words only in what showed it done ("Sent Halcyon invoice…") once.
        val main = words intersect AskEngine.stems(o.task + " " + o.sentence + " " + o.person)
        val done = (words intersect AskEngine.stems(o.evidence ?: "")) - main
        // "Priya" for a person kept as "Pri": the name's first three letters.
        val named = o.person.length >= 3 && words.any { w -> w !in main && w.startsWith(o.person.lowercase().take(3)) }
        val shared = main.size + done.size + (if (named) 1 else 0)
        val task = taskVerb(o)
        val fitting = verb != null && verbsFit(verb, task)
        if (verb != null && verb !in GENERIC_VERBS && !fitting) return 0
        // At least one word of the promise itself, or two of what showed it done that aren't names: a name and one word
        // of a done-note aren't enough, but "Sent Halcyon invoice #014 for the brand guidelines" answers "Did I deliver
        // the brand guidelines on time?".
        if (main.isEmpty() && !named && (done - names).size < 2) return 0
        if (shared < 2 && !(shared == 1 && fitting)) return 0
        return (main.size + (if (named) 1 else 0)) * 2 + done.size + (if (verb != null && verb == task) 2 else 0) + (if (fitting) 1 else 0)
    }

    // The verb of the question: the word after "did I", "have I", "did I ever" ("Did I send…" → send).
    private fun questionVerb(q: String): String? = Regex("^(?:did|have|has) (?:i|you)(?: (?:ever|already|actually|really|finally))? (\\w+)").find(q)?.groupValues?.get(1)
        ?.let { base(it) } ?: if (Regex("^did the .+ (?:go|get) to\\b").containsMatchIn(q)) "go" else null

    // The verb of the task ("send the Leeds deck to Tom" → send). For one a note or text showed done, the verb of those
    // words first ("The money's sent" → send): its sentence may be a long voice note whose first verb is another's.
    private fun taskVerb(o: Kept): String? {
        fun first(text: String?) = Regex("[a-z]+").findAll(text.orEmpty().lowercase()).map { base(it.value) }.firstOrNull { w -> GROUPS.any { w in it } }
        return if (o.how in SHOWN) first(o.evidence) ?: first(o.task) ?: first(o.sentence)
        else first(o.task) ?: first(o.sentence)
    }

    // How an outcome is named in a list: what was to be done, or for one a note or text showed done, those words
    // ("Finally finished The Overstory"), not a long sentence.
    private fun label(o: Kept): String = if (o.how in SHOWN && !o.evidence.isNullOrBlank())
        o.evidence.substringAfter(": ").trim().trimEnd('.').let { if (it.length > 70) it.take(67).trimEnd() + "…" else it } else o.task

    private fun base(word: String): String = IRREGULAR[word] ?: word.removeSuffix("ed").let { if (it != word && it.length >= 3) it else word }

    // An outcome whose verb isn't known fits no verb: then it takes two shared words to match.
    private fun verbsFit(a: String, b: String?): Boolean = b != null && (a == b || GROUPS.any { a in it && b in it })

    // ---- the replies

    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
    private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.UK)

    private fun quote(s: String) = "“${s.trim()}”"

    private fun one(o: Kept): String {
        // A note or text has the day it was done; a Done tapped on a check-in has only the day it was answered.
        // A due date on the 1st with no "1st" in its sentence was only a month ("before her book club in October").
        val month = o.due != null && o.due.dayOfMonth == 1 && !Regex("(?i)\\b(?:1st|first|1)\\b").containsMatchIn(o.sentence)
        val due = o.due?.let { if (month) "in " + it.format(DateTimeFormatter.ofPattern("MMMM", Locale.UK)) else "on " + it.format(SHORT) }
        val onTime = when {
            o.how !in SHOWN || o.due == null || o.answeredOn == null -> ""
            month && o.answeredOn.month == o.due.month && o.answeredOn.year == o.due.year -> ", in the month it was due"
            !month && o.answeredOn == o.due -> ", on the day it was due"
            o.answeredOn.isBefore(o.due) -> ", before it was due $due"
            month && o.answeredOn.isBefore(o.due.plusMonths(1)) -> ", in the month it was due"
            else -> ", after it was due $due"
        }
        val asked = quote("Did you ${o.task}?")
        return when (o.answer) {
            "kept" -> when (o.how) {
                "todo" -> "Yes: you ticked off the to-do ${quote(o.evidence.orEmpty().trimEnd('.'))} on ${o.answeredOn?.format(SHORT)}$onTime."
                "note" -> "Yes: your note of ${o.answeredOn?.format(SHORT)} says ${quote(o.evidence.orEmpty().trimEnd('.'))}$onTime."
                "message" -> "Yes: your text of ${o.answeredOn?.format(SHORT)} to ${o.evidence?.substringBefore(':')} says ${quote(o.evidence.orEmpty().substringAfter(": ").trimEnd('.'))}$onTime."
                else -> "Yes. You said Done on ${o.answeredOn?.format(DAY)} when Nodel asked $asked"
            }
            "not_yet" -> "Not yet: you said Not yet on ${o.answeredOn?.format(DAY)} when Nodel asked $asked"
            "dropped" -> "No: you dropped it on ${o.answeredOn?.format(DAY)} when Nodel asked $asked"
            else -> "Nothing you've written says you did it. You wrote on ${o.written.format(DAY)}: ${quote(o.sentence.take(160))}"
        }
    }

    private fun list(outcomes: List<Kept>, month: Pair<LocalDate, LocalDate>?): Answer {
        val kept = outcomes.filter { it.answer == "kept" && (month == null || it.answeredOn?.let { d -> d in month.first..month.second } == true) }
        if (month != null) return Answer(
            if (kept.isEmpty()) "None that I know of in ${month.first.format(DateTimeFormatter.ofPattern("MMMM", Locale.UK))}."
            else "In ${month.first.format(DateTimeFormatter.ofPattern("MMMM", Locale.UK))} you kept ${kept.size}: " +
                kept.sortedBy { it.answeredOn }.joinToString("; ") { "${label(it)} (${it.answeredOn?.format(SHORT)})" } + ".", "list")
        val notYet = outcomes.filter { it.answer == "not_yet" || (it.answer == null && it.asks > 0) }
        val dropped = outcomes.filter { it.answer == "dropped" }
        return Answer(listOfNotNull(
            "You kept ${kept.size}: " + kept.sortedByDescending { it.answeredOn }.joinToString("; ") { label(it) } + ".",
            notYet.takeIf { it.isNotEmpty() }?.let { n -> "Not yet: " + n.joinToString("; ") { it.task } + "." },
            dropped.takeIf { it.isNotEmpty() }?.let { d -> "Dropped: " + d.joinToString("; ") { it.task } + "." },
        ).joinToString(" "), "list")
    }

    private fun outstanding(outcomes: List<Kept>): Answer {
        val open = outcomes.filter { it.answer == "not_yet" || (it.answer == null && it.asks > 0) }
        return Answer(if (open.isEmpty()) "Nothing that I know of: everything Nodel asked you about is done or dropped."
            else "Still to do: " + open.joinToString("; ") { o ->
                o.task + (if (o.answer == "not_yet") " (you said Not yet on ${o.answeredOn?.format(SHORT)})" else " (asked, not answered)")
            } + ".", "outstanding")
    }

    private fun dropped(outcomes: List<Kept>): Answer {
        val d = outcomes.filter { it.answer == "dropped" }
        return Answer(if (d.isEmpty()) "Nothing: you haven't dropped any of the things you said you'd do."
            else "You dropped " + d.joinToString("; ") { "${it.task} (${it.answeredOn?.format(SHORT)})" } + ".", "dropped")
    }

    private fun person(name: String, outcomes: List<Kept>): Answer? {
        val key = name.trim().lowercase().take(3)
        val theirs = outcomes.filter { it.person.lowercase().startsWith(key) || it.task.lowercase().contains(name.trim().lowercase()) }
        if (theirs.isEmpty()) return null
        return Answer(theirs.joinToString(" ") { o ->
            "${label(o).replaceFirstChar { it.uppercase() }}: " + when (o.answer) {
                "kept" -> "done (${o.answeredOn?.format(SHORT)})."
                "not_yet" -> "not yet."
                "dropped" -> "dropped."
                else -> "nothing says it was done yet."
            }
        }, "person")
    }

    // ---- the questions

    // "Did I…", "Have I…": the user's own doing ("Did you…" asks about Nodel's, which is Actions').
    private val ONE = Regex("^(?:did|have) i\\b|^did the .+ (?:go|get) to\\b")
    private val LIST = Regex("\\b(?:did i keep my promises|have i kept my promises|keep my promises|kept my promises|(?:which|what) promises (?:did|have) i (?:keep|kept)|" +
        "how many (?:of my )?promises)\\b")
    private val OUTSTANDING = Regex("\\b(?:still not done|not done yet|haven't (?:yet )?done|still (?:to do|outstanding)|outstanding|left to do)\\b")
    // A list question must be about what the user said they'd do ("Does Jonah still owe me anything?" isn't).
    private val PROMISE_WORDS = Regex("\\b(?:promise[sd]?|said i'd|said i would|i said|i'd do|i would)\\b")
    private val NOT_MINE = Regex("\\b(?:(?:get|got|been|be|getting) paid|owes? me|paid me|pay me)\\b")
    private val DROPPED = Regex("\\b(?:dropped|gave up on|given up on)\\b")
    private val PERSON_LIST = Regex("\\bwhat did i promise ([a-z][a-z ]{1,20}?),? and did i (?:do|keep) it\\b")
    private val PROMISED = Regex("\\b(?:like i said|as i said|as i promised|like i promised|i promised|i said i'd|i said i would)\\b")
    private val MONEY = Regex("\\b(?:pay|paid|payment|settle|settled|owe|owed|money|£|refund|repaid|transfer|transferred|invoice)\\b")
    // How an outcome was shown done by something the user wrote or ticked, rather than answered in a check-in.
    private val SHOWN = setOf("note", "message", "todo")

    private val CHANNELS = setOf("text", "message", "email", "call", "ring", "rang", "phone", "whatsapp")
    private val NOT_DOING = setOf("promise", "say", "said", "agree", "ask")
    private val GENERIC_VERBS = setOf("do", "did", "sort", "manage", "handle", "deal", "finish", "keep", "go", "get", "make")
    // Words every promise has ("promise", "keep") or that say nothing about which one.
    private val GENERIC = AskEngine.stems("did have has ever yet still already actually really finally like said would about before after time " +
        "day the my your promise promised promises keep kept") + setOf("i")
    // Verbs that fit each other: the user may ask with any of them.
    private val GROUPS = listOf(
        setOf("send", "sent", "give", "deliver", "post", "email", "hand", "go"),
        setOf("visit", "see", "go", "saw"),
        setOf("tell", "talk", "speak", "ring", "call", "rang", "inform", "sort", "let"),
        setOf("return", "give", "bring", "hand"),
        setOf("finish", "read", "complete"),
        setOf("get", "do", "done", "design", "make", "finish"),
        setOf("answer", "give"),
        setOf("book", "reserve"),
        setOf("pay", "settle", "transfer", "send", "repay"),
    )
    private val IRREGULAR = mapOf("sent" to "send", "gave" to "give", "saw" to "see", "went" to "go", "told" to "tell", "rang" to "ring",
        "spoke" to "speak", "brought" to "bring", "did" to "do", "made" to "make", "got" to "get", "read" to "read", "paid" to "pay", "kept" to "keep")
}
