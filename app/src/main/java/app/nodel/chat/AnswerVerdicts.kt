package app.nodel.chat

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The rules for the user's verdict on an answer (thumbs up or down, or "That's wrong" said or typed right after it), and
 * for what Nodel does with an earlier verdict on a question like the one it is answering ([app.nodel.memory.AnswerMemory]).
 * Pure: no Android, no models.
 */
object AnswerVerdicts {
    /**
     * An earlier verdict on a question like the one asked now.
     *
     * @property question The earlier question, as asked.
     * @property answer What Nodel answered then.
     * @property verdict "up" or "down".
     * @property by The step that answered then, e.g. "notes" or "plans" (see [NOT_ANSWERS] for steps that don't answer).
     * @property chunks The note pieces the answer was written from (empty when it came from a graph agent's records).
     * @property on The day of the verdict; null if memory didn't keep it.
     */
    data class Past(val question: String, val answer: String, val verdict: String, val by: String, val chunks: Set<Long>, val on: LocalDate?)

    /** Steps that do something rather than answer: no thumbs under them, and an earlier verdict doesn't apply. */
    val NOT_ANSWERS = setOf("device", "save", "action", "form", "text-task", "health-log", "told", "verdict", "shop")

    /**
     * True when [question] is a greeting, thanks or small talk ("Thank you.", "Hello"): Nodel's reply to it isn't an answer
     * to judge, so it has no thumbs and "That's wrong" after it isn't a verdict on it.
     */
    fun social(question: String): Boolean = SOCIAL.matches(question.trim().lowercase(Locale.ROOT).replace('’', '\'').trimEnd('.', '!', '?', ' '))

    private val SOCIAL = Regex("(?:hi|hello|hey|hiya|thanks?(?: you)?(?: so much| very much| a lot)?|thank u|cheers|ta|bye|goodbye|see you|" +
        "good (?:morning|afternoon|evening|night)|how are you(?: doing)?|ok(?:ay)?|sorry|great|nice|cool|wow)(?:,? nodel)?")

    /** What Nodel says after "That's wrong" about its last answer. */
    const val SORRY = "Sorry about that. I'll remember that answer was wrong, and look again next time."

    /** What Nodel says after "That's right" about its last answer. */
    const val THANKS = "Thanks, I'll remember that was right."

    /**
     * The verdict a message gives on the answer before it: "That's wrong" or "No, that's not right" is "down", "That's
     * right" or "Correct" is "up". Only a whole message of that kind counts, so "Is that right for Tom?" doesn't.
     *
     * @param message What the user said or typed, e.g. "That's wrong."
     * @return "up", "down", or null for any other message.
     */
    fun verdict(message: String): String? {
        val m = message.trim().lowercase(Locale.ROOT).replace('’', '\'').trimEnd('.', '!', '?', ' ')
        return when {
            WRONG.matches(m) -> "down"
            RIGHT.matches(m) -> "up"
            else -> null
        }
    }

    private val WRONG = Regex("(?:no,? )?(?:that's|that is|that was|this is|it's|you're|you are) (?:wrong|not right|incorrect|not correct|not true)" +
        "(?: answer)?(?:,? nodel)?|wrong(?: answer)?|(?:no,? )?that's not it|incorrect")
    private val RIGHT = Regex("(?:yes,? )?(?:that's|that is|that was|this is|it's|you're|you are) (?:right|correct|true)(?: answer)?(?:,? nodel)?|" +
        "correct|exactly|right answer|spot on")

    /**
     * True when [a] and [b] are the same answer: the same words once citations ("[2]"), marks and case are left out.
     *
     * @param a One answer, e.g. "You're seeing Priya on Thursday [3]."
     * @param b The other, e.g. "you're seeing priya on thursday"
     */
    fun same(a: String, b: String): Boolean = plain(a).isNotEmpty() && plain(a) == plain(b)

    private fun plain(s: String) = s.replace(Regex("\\[\\d+(?:,\\s*\\d+)*]"), " ").lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /**
     * The line under an answer to a question the user gave a verdict on before, saying what Nodel did with it.
     *
     * @param past The earlier verdict.
     * @param sameAnswer Whether the answer shown now is the earlier one.
     * @param lookedAgain Whether Nodel looked in the notes again, leaving out what the wrong answer came from.
     * @return The line; null when there is nothing to say.
     */
    fun note(past: Past, sameAnswer: Boolean, lookedAgain: Boolean = false): String? {
        val day = past.on?.let { " on " + it.format(DAY) }.orEmpty()
        return when {
            past.verdict == "up" && sameAnswer -> "You confirmed this answer$day."
            past.verdict == "up" -> "Earlier you confirmed a different answer$day: “${quote(past.answer)}”"
            lookedAgain && !sameAnswer -> "You said my earlier answer was wrong$day, so I looked again and left out where it came from."
            !sameAnswer -> "You said my earlier answer to this was wrong$day; this one is different."
            past.by in RECORDS -> "You said this answer was wrong$day. It's what your records say: if one is wrong, correct the note or document it came from."
            else -> "You said this answer was wrong$day, and I haven't found a better one in your notes."
        }
    }

    // Steps that answer from a graph agent's records, not from note sentences.
    private val RECORDS = setOf("health", "finance", "personal", "plans", "kept", "history", "actions", "walk", "nearby", "near-follow",
        "plans-follow", "medicines", "labs", "two-parts", "doc-fact", "agenda", "who-is")

    private fun quote(s: String) = s.replace(Regex("\\s*\\[\\d+(?:,\\s*\\d+)*]"), "").trim().let { if (it.length <= 120) it else it.take(117).trimEnd() + "…" }

    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
}
