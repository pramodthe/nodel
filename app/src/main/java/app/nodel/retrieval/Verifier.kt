package app.nodel.retrieval

/**
 * Answer verifier (R7.3, R9.7, task 25): every number, amount, date or time in a sentence must appear in
 * the evidence that sentence cites; leftover privacy tokens mean rehydration failed. Pure — unit-tested.
 */
object Verifier {
    private val CITE = Regex("\\[(\\d{1,2})]")
    private val TOKEN = Regex("\\[(PERSON|PLACE|ORG|PROJECT|HEALTH|THING|EMAIL|URL|CARD|PHONE|POSTCODE|ADDRESS|NUMBER)_\\d+]")
    private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
    /** £24, £1,800, 9pm, 2:40pm, 28th, 2026-10-30, plain numbers ≥ 2 digits. */
    private val CHECKABLE = Regex("£\\s?\\d[\\d,]*(?:\\.\\d{2})?|\\b\\d{1,2}(?::\\d{2})?\\s?(?:am|pm)\\b|\\b\\d{4}-\\d{2}-\\d{2}\\b|\\b\\d{1,2}(?:st|nd|rd|th)\\b|\\b\\d{2,}\\b", RegexOption.IGNORE_CASE)

    /** Returns the claims that could not be verified (empty = verified). [sources] maps citation number → evidence text. */
    fun check(answer: String, sources: Map<Int, String>): List<String> {
        val problems = mutableListOf<String>()
        TOKEN.findAll(answer).forEach { problems += it.value }
        for (sentence in answer.split(Regex("(?<=[.!?])\\s+"))) {
            val cited = CITE.findAll(sentence).map { it.groupValues[1].toInt() }.toList()
            if (cited.isEmpty()) continue
            val evidence = normalize(cited.mapNotNull { sources[it] }.joinToString(" "))
            CHECKABLE.findAll(CITE.replace(sentence, "")).map { it.value }.forEach { v ->
                if (!supported(v, evidence)) problems += v.trim()
            }
        }
        return problems.distinct()
    }

    private fun supported(value: String, evidence: String): Boolean {
        val v = normalize(value)
        if (evidence.contains(v)) return true
        // Ordinals: "28th" is supported by "28" / "the 28th"; ISO dates by "28 october" / "28/10".
        Regex("^(\\d{1,2})(st|nd|rd|th)$").find(v)?.let { return Regex("\\b${it.groupValues[1]}\\b").containsMatchIn(evidence) }
        Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(v)?.let { m ->
            val day = m.groupValues[3].toInt(); val month = MONTHS[m.groupValues[2].toInt() - 1]
            return evidence.contains(m.value) || (Regex("\\b$day\\b").containsMatchIn(evidence) && (evidence.contains(month) || evidence.contains(month.take(3))))
        }
        // "9pm" vs "9 pm" vs "21:00"
        Regex("^(\\d{1,2})(?::(\\d{2}))?\\s?(am|pm)$").find(v)?.let { m ->
            val h = m.groupValues[1]
            return Regex("\\b$h(?::\\d{2})?\\s?${m.groupValues[3]}\\b").containsMatchIn(evidence)
        }
        return false
    }

    // Capitalised words that aren't names: sentence openers, pronouns, titles, days and months.
    private val NOT_NAMES = setOf("i", "i'm", "i've", "i'd", "i'll", "you", "you're", "you've", "you'd", "you'll", "your", "yours", "the", "a",
        "an", "on", "in", "at", "to", "for", "from", "with", "by", "of", "yes", "no", "it", "it's", "she", "he", "they", "we", "there",
        "this", "that", "these", "those", "then", "and", "but", "so", "also", "after", "before", "when", "while", "because", "since",
        "my", "her", "his", "their", "our", "its", "both", "neither", "not", "none", "nothing", "dr", "mr", "mrs", "ms", "miss", "prof",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "today", "tomorrow", "yesterday", "according",
        "based", "however", "although", "here", "what", "who", "which", "where", "why", "how") + MONTHS
    private val NAME = Regex("\\b[A-Z][\\p{L}'’-]+")
    // A sentence ends at . ! or ?, but not after a title or an initial: "Dr. Okafor", "Dr A. Okafor".
    private val SENTENCE_END = Regex("(?<=[.!?])(?<!\\b(?:Dr|Mr|Mrs|Ms|Prof|St|[A-Z])\\.)\\s+")
    private val WORD = Regex("[\\p{L}'’]+")
    private val ADDRESS = Regex("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+|https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE)

    /**
     * The sentences of [answer] that name someone or something its cited notes don't: "Priya's surname is Maya [8]."
     * cited a note that says nothing about Priya or a surname. A name is supported when the sentence's cited sources,
     * or [allowed] (the question, and what memory or the conversation gave the model), write it.
     *
     * @param sources Citation number → its evidence text.
     * @return Each unsupported sentence with the names that aren't supported. Empty when every name is.
     */
    fun unnamed(answer: String, sources: Map<Int, String>, allowed: String): List<Pair<String, List<String>>> {
        val known = normalize(allowed)
        return sentences(answer).mapNotNull { sentence ->
            val cited = CITE.findAll(sentence).map { it.groupValues[1].toInt() }.toList()
            if (cited.isEmpty()) return@mapNotNull null
            // An email address or a link doesn't name anyone: "maya.example@example.com" isn't a surname for Priya.
            val evidence = normalize(ADDRESS.replace(cited.mapNotNull { sources[it] }.joinToString(" "), " "))
            // A sentence's first word is capitalised by grammar, not because it is a name ("Later you changed your mind").
            val text = CITE.replace(sentence, "").trimStart(' ', '*', '"', '“', '(')
            val missing = NAME.findAll(text).filter { it.range.first > 0 }.map { it.value.removeSuffix("'s").removeSuffix("’s").trimEnd('\'', '’', '-') }
                .filter { it.length > 1 && it.lowercase() !in NOT_NAMES }
                .filter { n -> !writes(evidence, n) && !writes(known, n) }
                .distinct().toList()
            if (missing.isEmpty()) null else sentence to missing
        }
    }

    // [text] writes [name], or a short form of it: its first three or more letters as a word ("Sunday lunch at Pri's"
    // writes Priya; the check had left out "…as you promised Priya [6]").
    private fun writes(text: String, name: String): Boolean {
        val n = name.lowercase()
        return (n.length downTo minOf(3, n.length)).any { len ->
            Regex("(?<![\\p{L}])" + Regex.escape(n.take(len)) + "(?![\\p{L}])").containsMatchIn(text)
        }
    }

    /** Split [text] into its sentences, keeping "Dr. Okafor" and "Dr A. Okafor" whole. */
    fun sentences(text: String): List<String> = text.trim().split(SENTENCE_END).filter { it.isNotBlank() }

    /**
     * The sentences of [answer] that add something on with "also" or "additionally": "You also texted Daniel about it but he said no
     * [1].", "This also made you feel lighter [2]."
     *
     * LFM3 answers first, then adds what another note says, and the link it writes between them is often false: of 26
     * such sentences in its saved notes answers, 18 stated something false and 7 something true that wasn't asked; none
     * held the answer (`bench/results/memory/notes-add-ons`). A sentence is one when "also" or "additionally" is among
     * its first four words. The first sentence never is: there "also" was copied from a note ("Also need to return her copy…"). A
     * piece that is only citations right after one ("…woke up at 1 a.m. [2].") goes with it.
     *
     * @return The add-on sentences, exactly as [sentences] splits them, in order. Empty when there are none.
     */
    fun addOns(answer: String): List<String> {
        val out = mutableListOf<String>()
        var last = false
        for ((i, s) in sentences(answer).withIndex()) {
            last = i > 0 && (WORD.findAll(s).take(4).any { it.value.lowercase() in ADDING } || last && ONLY_CITES.matches(s.trim()))
            if (last) out += s
        }
        return out
    }
    private val ONLY_CITES = Regex("(?:\\[\\d{1,2}]\\s*)+[.!?]?")
    // "Additionally, she needs a £300 holding deposit" (of Priya; Rosa did) is the same kind of sentence as "also".
    private val ADDING = setOf("also", "additionally")

    /** Lowercase, "£1,800" → "£1800", "£ 24" → "£24", "£24.00" ≡ "£24". */
    private fun normalize(s: String) = s.lowercase().replace(Regex("(\\d),(\\d{3})"), "$1$2").replace(Regex("£\\s+"), "£")
        .replace(Regex("(£\\d+)\\.00\\b"), "$1")
}
