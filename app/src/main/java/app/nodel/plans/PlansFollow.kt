package app.nodel.plans

/**
 * Short follow-ups to a question Plans just answered, turned into the whole question by rule: "When am I seeing
 * Priya?" then "And Tom?" asks "When am I seeing Tom?"; "What's on Thursday?" then "What about Friday?" asks "What's on
 * Friday?". Ask uses the new question only if Plans answers it.
 */
object PlansFollow {
    /**
     * What Plans answered, kept on the turn for the next message.
     *
     * @param question The question Plans answered (itself a follow-up's whole question, when it was one).
     * @param names The people it named, as Plans' records have them, e.g. ["Priya", "Pri"].
     * @param fn What Plans answered it with.
     * @param at When it was answered, in milliseconds.
     */
    data class Asked(val question: String, val names: List<String>, val fn: PlansAsk.Fn, val at: Long = System.currentTimeMillis())

    /**
     * Returns the whole question [followUp] asks after [last], or null when it isn't a short follow-up to it.
     *
     * @param followUp The new message, e.g. "And Tom?", "What about Friday?".
     * @param isDay Whether words name a day ("Friday", "next week"); the caller's date reader.
     */
    fun rewrite(followUp: String, last: Asked, isDay: (String) -> Boolean): String? {
        val m = LEAD.matchEntire(followUp.trim()) ?: return null
        val rest = m.groupValues[1].trim().trimEnd('?', '.', '!').trim()
        if (rest.isEmpty() || rest.split(Regex("\\s+")).size > 4 || QUESTION_WORD.containsMatchIn(rest.lowercase())) return null
        // A day after "What's on…": that day instead.
        if (last.fn == PlansAsk.Fn.ON_DAY && isDay(rest)) return "What's on ${rest.removePrefix("on ")}?"
        // Someone else after a question about someone: the same question about them.
        if (last.names.isEmpty() || isDay(rest)) return null
        val who = rest.removePrefix("with ").removePrefix("With ")
        val names = last.names.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val named = Regex("(?i)(?<![\\p{L}])(?:$names)(?=(?:'s|’s)?(?![\\p{L}]))")
        if (!named.containsMatchIn(last.question)) return null
        return named.replace(last.question, Regex.escapeReplacement(who))
    }

    private val LEAD = Regex("^(?i:and|what about|how about|and what about|ok(?:ay)?,? (?:and|what about)|and with|what about with)\\s+(.+)$")
    private val QUESTION_WORD = Regex("\\b(?:when|what|who|where|why|how|which|is|are|do|does|did|can|will)\\b")
}
