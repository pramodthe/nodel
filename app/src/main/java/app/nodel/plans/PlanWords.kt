package app.nodel.plans

/**
 * What a plan or a promise is, and who it was promised to, read by rule from the note's own words, so the record's
 * fields hold them and no model rewords who did what. Pure, so it is unit-tested on Maya's sentences.
 */
object PlanWords {
    /** The user, as a promise's maker or receiver. */
    const val ME = "me"

    // Where a clause ends: punctuation, and in a voice note (written without it) the words that start another thought.
    private val CLAUSE = Regex("\\s+[—–]\\s+|;\\s+|:\\s+|,\\s+(?=and |but |so |which )|" +
        "\\s+(?=(?:i need to|you need to|i said|i told|everyone's|and get|and i|so i|she says|he says|she asked|he asked)\\b)", RegexOption.IGNORE_CASE)
    private val LEAD = Regex("^(?:also |and |then |so |proper )?(?:i promised (?:i'd |i would |to )?|promised (?:\\w+ )?(?:i'd |i would |to )|i said i'd |i said i would |" +
        "said yes to |i agreed to |agreed to |i'll |i will |i need to |you need to |need to |he says he'll |she says he'll |she says |he says |he'll |she'll |" +
        "they'll |made me promise to |asked me to |(?:she|he|they) asked me to |(?:she|he|they) asked me (?=not to )|" +
        "(?:i )?told (?:\\w+ )?(?:i'd |i would ))", RegexOption.IGNORE_CASE)
    // A promise in the middle of a clause: "She lent me her copy… and made me promise to finish it" is "finish it".
    private val PROMISE_MID = Regex("\\b(?:made me promise to|promised (?:\\w+ )?(?:i'd|i would|to)|said i'd|said i would|agreed to|i'll|he'll|she'll|they'll|" +
        "told (?:\\w+ )?(?:i'd|i would))\\s+",
        RegexOption.IGNORE_CASE)
    private val FILLER = Regex("^(?:also|and|then|so|but)\\s+", RegexOption.IGNORE_CASE)
    private val TIME_WORDS = Regex("\\s*\\b(?:at \\d{1,2}(?::\\d{2})?(?: ?(?:am|pm))?|\\d{1,2}(?::\\d{2})? ?(?:am|pm)|\\d{1,2}:\\d{2})\\b", RegexOption.IGNORE_CASE)
    private val DANGLING = Regex("(?:\\s+(?:by|on|for|until|before|at|in|is|are|was|the|and|of|from|confirmed))+\\s*$", RegexOption.IGNORE_CASE)
    // "the lunch is sunday the thirteenth…", "the Leeds studio opening is confirmed for the 25th": the thing named before "is".
    private val NAMED_BEFORE = Regex("((?:\\w+'s \\w+ )?(?:the|my|a|an) [\\w' -]{2,40}?) (?:is|are|was) (?:on |for |confirmed for |at )?$", RegexOption.IGNORE_CASE)

    /**
     * Who a promise in [sentence] was made to, when it names them right after the verb: "promised Mum I'd visit" → Mum,
     * "told tom I'd give him an answer" → Tom.
     *
     * @param people The people memory knows in the sentence, e.g. ["Tom", "Mum"].
     * @return The name as [people] has it; null when the sentence doesn't say.
     */
    fun promisedTo(sentence: String, people: List<String>): String? {
        // The first such verb followed by a person: "I could tell she was upset… I told tom I'd…" is Tom.
        return Regex("\\b(?:promised|told|tell|assured)\\s+([\\w'-]+)", RegexOption.IGNORE_CASE).findAll(sentence).firstNotNullOfOrNull { m ->
            people.firstOrNull { it.equals(m.groupValues[1], ignoreCase = true) || it.substringBefore(' ').equals(m.groupValues[1], ignoreCase = true) }
        }
    }

    /**
     * The clause of [item]'s sentence that holds its day: "I promised I'd send it Sunday night" for "sunday night" in
     * "Tom asked for the Leeds deck by Monday — I promised I'd send it Sunday night".
     *
     * @return The whole sentence when the item has no day or no clause holds it.
     */
    fun clause(item: PlanText.Item): String {
        val said = item.said ?: return item.sentence
        return item.sentence.replace('’', '\'').split(CLAUSE).map { it.trim() }.firstOrNull { it.contains(said, ignoreCase = true) } ?: item.sentence
    }

    /**
     * What [item] is, from its clause of the note: the promise or plan without its day, its time and the promise words,
     * said to the user ("I'd send it Sunday night" after "Tom asked for the Leeds deck" → "send the Leeds deck").
     *
     * @param note The whole note, for what "it" refers to.
     * @return At most 14 words; null when nothing is left.
     */
    fun what(item: PlanText.Item, note: String): String? {
        val s = item.sentence.replace('’', '\'')
        val clauses = s.split(CLAUSE).map { it.trim() }.filter { it.isNotEmpty() }
        val said = item.said
        val idx = clauses.indexOfFirst { c -> said != null && c.contains(said, ignoreCase = true) }.takeIf { it >= 0 }
            ?: clauses.indexOfFirst { LEAD.containsMatchIn(it) || Regex("(?i)\\bpromise").containsMatchIn(it) }.takeIf { it >= 0 } ?: 0
        val clause = clauses[idx]
        // "the lunch is sunday the thirteenth…": the thing named before the day.
        val beforeDay = said?.let { d -> clause.indexOf(d, ignoreCase = true).takeIf { it > 0 }?.let { clause.substring(0, it) } }
        NAMED_BEFORE.find(beforeDay.orEmpty())?.let { m -> return tidy(m.groupValues[1]) }
        var w = clause
        if (said != null) w = w.replace(Regex(Regex.escape(said), RegexOption.IGNORE_CASE), " ")
        w = w.replace(TIME_WORDS, " ").replace(Regex("\\s+"), " ").trim()
        w = LEAD.replace(FILLER.replace(w, ""), "").let { LEAD.replace(it, "") }
        // What came before the promise, in this sentence and the clauses before it: where "it" points.
        var earlier = clauses.take(idx).joinToString(" ")
        PROMISE_MID.findAll(w).lastOrNull()?.let { earlier += " " + w.substring(0, it.range.first); w = w.substring(it.range.last + 1) }
        w = FILLER.replace(w, "")
        // "send it": what "it" is ("Tom asked for the Leeds deck by Monday", "her copy of The Overstory and…"); "send them"
        // the same ("Rosa asked for the meter readings before we move in", "Gemma wants the icon source files too").
        if (Regex("\\b(?:it|them)\\b", RegexOption.IGNORE_CASE).containsMatchIn(w)) {
            Regex("\\b[Tt]he ([A-Z][\\w']* )?[\\w'-]+(?: [\\w'-]+){0,2}?(?=\\s+(?:by|for|on|at|to|from|and|before|after|too)\\b|\\s*$)").findAll(earlier.trim().replace(Regex("\\s+(?:and|but|so|then)$"), "")).lastOrNull()?.let { m ->
                w = w.replace(Regex("\\b(?:it|them)\\b"), m.value.trim().replaceFirst("The ", "the "))
            }
        }
        // "Next check-up: Tuesday 19 January 2027 at 10:40": the day was the whole clause; what it is, is the label before
        // it, with what is left ("Next review: 12 March 2027 at 10:30 with Dr A." is "Next review with Dr A").
        val label = clauses.getOrNull(idx - 1)?.takeIf { it.split(' ').size <= 4 }
        val rest = tidy(w)
        return when {
            label != null && (rest == null || Regex("(?i)^(?:with|at|in|on|for)\\b").containsMatchIn(rest)) -> tidy(listOfNotNull(label, rest).joinToString(" "))
            else -> rest
        }
    }

    private fun tidy(text: String): String? = app.nodel.agent.AgentReplyModel.toYou(
        DANGLING.replace(text.trim().trimEnd('.', ',', ';', '—', '–', ' '), "").trim()
    ).split(Regex("\\s+")).filter { it.isNotEmpty() }.take(14).joinToString(" ").ifBlank { null }
}
