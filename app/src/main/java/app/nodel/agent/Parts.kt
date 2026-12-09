package app.nodel.agent

/**
 * A message that asks two things, split into its two questions so each can go to the agent that holds its answer:
 * "What's Rosa's number, and how much did I pay her?" is "What's Rosa's number?" (Personal) and "How much did I pay
 * Rosa?" (Finance). d1 can't tell that a question needs two agents (its choice is one share split across them), so
 * the split is a rule on the words.
 *
 * A message splits at "and" (or ", and") followed by a second question word, when the first part is a question too and
 * each part has at least three words. In the second part, he/him/his/she/her become the one person memory knows (or
 * family word: Mum, Dad) that the first part names ("…and what's his sister's number?" after "Who is Daniel" asks for
 * Daniel's sister's number; "…and when am I visiting her?" after "What's Mum's number" asks when the user visits Mum).
 * A part that leans on the other ("When is it due?", "What's my share of the rent there?") can't be asked alone, so
 * such a message stays whole. Limits: one split, at the first such "and"; English only.
 */
object Parts {
    private const val ASK = "(?:what(?:'s| is| was| were| are| did| do| does| will)?|when(?:'s| is| was| does| did| will| am| do)?|" +
        "where(?:'s| is)?|who(?:'s| is| has| owes)?|whose|which|how(?: much| many| often| long| do| did| does)?|why|is|are|was|were|" +
        "do|does|did|have|has|can|could|will|am)"
    private val SPLIT = Regex("\\s*,?\\s+and\\s+(?=$ASK\\b)", RegexOption.IGNORE_CASE)
    // The first part is a question, after any lead-in ("I'm filling in a form at the surgery: what's my NHS number").
    private val STARTS = Regex("^(?:[^:]*:\\s*)?$ASK\\b", RegexOption.IGNORE_CASE)
    // "it", "there", "that"…: what they point to is in the other part.
    private val REFERS_BACK = Regex("\\b(?:it|its|they|them|their|there|that|this|those|these)\\b", RegexOption.IGNORE_CASE)
    private val PRONOUN = Regex("\\b(he|him|his|she|her)\\b(\\s+[\\w']+)?", RegexOption.IGNORE_CASE)
    // Family words memory doesn't list as people: "What's Mum's number and when am I visiting her?" asks about Mum.
    private val FAMILY = Regex("\\b(mum|mom|dad|mother|father|nan|gran|grandma|grandad|grandpa)(?:'s)?\\b", RegexOption.IGNORE_CASE)
    // "her" before one of these is the person ("pay her back"); before anything else it's whose ("her half").
    private val AFTER_OBJECT = setOf("back", "for", "on", "at", "to", "about", "and", "the", "a", "an", "last", "yesterday", "today",
        "tomorrow", "anything", "again", "now")

    /**
     * The two questions in [message], or null when it asks one thing.
     *
     * @param message What the user asked, e.g. "Who is Daniel, and what's his sister's number?".
     * @param people The people memory knows, e.g. ["Daniel", "Priya"]; used only for he/she/his/her.
     * @return The two questions, each ending in "?" and starting with a capital, e.g. ["Who is Daniel?", "What's
     *   Daniel's sister's number?"]. Null when there is no second question, either part is under three words, or a
     *   part leans on the other ("When is the Leeds deck due and what is it for?").
     */
    fun of(message: String, people: Collection<String> = emptyList()): List<String>? {
        val text = message.trim().trimEnd('?', '.', '!', ' ')
        val m = SPLIT.find(text) ?: return null
        val first = text.substring(0, m.range.first).trim(' ', ',')
        var second = text.substring(m.range.last + 1).trim()
        if (!STARTS.containsMatchIn(first) || words(first) < 3 || words(second) < 3) return null
        if (REFERS_BACK.containsMatchIn(first) || REFERS_BACK.containsMatchIn(second)) return null
        val named = (people.filter { RouterRules.mentions(first, listOf(it)) } +
            FAMILY.findAll(first).map { it.groupValues[1].replaceFirstChar(Char::uppercaseChar) }).distinctBy { it.lowercase() }
        if (named.size == 1) second = resolve(second, named.single())
        return listOf("$first?", second.replaceFirstChar(Char::uppercaseChar) + "?")
    }

    /**
     * True when [message] asks two things, even when one part leans on the other and [of] leaves it whole.
     *
     * @param message What the user asked, e.g. "When is the Leeds deck due and what is it for?" (true).
     */
    fun asksTwo(message: String): Boolean = SPLIT.containsMatchIn(message.trim())

    private fun words(s: String) = s.split(Regex("\\s+")).count { it.isNotBlank() }

    // he/him/she/her → the name; his, and her before a noun → the name's ("his sister's number" → "Daniel's sister's number").
    private fun resolve(part: String, name: String): String = PRONOUN.replace(part) { m ->
        val pronoun = m.groupValues[1].lowercase()
        val next = m.groupValues[2]
        val whose = pronoun == "his" || pronoun == "her" && next.isNotBlank() && next.trim().lowercase() !in AFTER_OBJECT
        (if (whose) "$name's" else name) + next
    }
}
