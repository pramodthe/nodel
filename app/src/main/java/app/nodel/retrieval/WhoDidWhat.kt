package app.nodel.retrieval

/**
 * Says who did what in a note's sentences whose doer is clear only from their form, for LFM3 to read under the source.
 *
 * A diary sentence with no subject is the writer's ("Rang Daniel to say yes after all." → "You rang Daniel to say yes
 * after all."), and one with no subject that did something to the writer ("Told me to take the rest of the week") is
 * the doing of whoever starts the sentence before ("Tom was really kind about Wednesday."). LFM3 had turned such
 * sentences round ("Rang Daniel told you he'd say yes after all"). An experiment, behind a debug switch
 * (`--ez ask_who_lines true`). Limits: "he" and "she" are left as they are (which person they mean needs more than the
 * sentence); a doer is found only when the sentence before starts with a capitalised name.
 */
object WhoDidWhat {
    // Past forms that start Maya's subjectless sentences, and "need" ("Need to stop saying yes").
    private val IRREGULAR = setOf("rang", "sent", "took", "woke", "slept", "lost", "told", "lent", "paid", "gave", "put", "set", "went",
        "bought", "ran", "fell", "felt", "said", "made", "got", "came", "met", "left", "found", "kept", "spent", "had", "need")
    private val START = Regex("^((?:Finally|Also|Then|Just|finally|also|then|just)\\s+)?([A-Za-z]+)\\b(.*)$", RegexOption.DOT_MATCHES_ALL)
    // A capitalised first word that isn't a name.
    private val NOT_DOER = setOf("the", "a", "an", "i", "my", "it", "this", "that", "we", "our", "his", "her", "their", "last", "next",
        "today", "yesterday", "tomorrow", "finally", "also", "then", "just", "page", "dear", "please", "no", "yes", "one", "two", "rough")
    private val YOU = listOf("I'm" to "you're", "I've" to "you've", "I'd" to "you'd", "I'll" to "you'll", "I" to "you", "myself" to "yourself",
        "mine" to "yours", "my" to "your", "me" to "you")

    /**
     * The sentences of [text] whose doer only their form shows, said with the doer named.
     *
     * @param text A note's text, e.g. "Changed my mind about the flat. Rang Daniel to say yes after all."
     * @return Those sentences rewritten, in order, e.g. "You changed your mind about the flat. You rang Daniel to say yes
     *   after all."; null when no sentence needs it.
     */
    fun lines(text: String): String? {
        val sentences = AskEngine.sentences(text)
        val out = sentences.mapIndexedNotNull { i, s -> said(s, sentences.getOrNull(i - 1)) }
        return out.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    // [s] with its doer named; null when its form doesn't leave the doer out.
    private fun said(s: String, before: String?): String? {
        val m = START.find(s.trim()) ?: return null
        val (adverb, word, rest) = m.destructured
        val verb = word.lowercase()
        if (!(verb in IRREGULAR || verb.length >= 5 && verb.endsWith("ed"))) return null
        // "Told me to…": done to the writer, so done by whoever the sentence before starts with.
        if (Regex("^\\s+me\\b").containsMatchIn(rest)) {
            val doer = before?.trim()?.let { Regex("^([A-Z][a-z]+)\\b").find(it)?.groupValues?.get(1) }
                ?.takeIf { it.lowercase() !in NOT_DOER && !(it.lowercase() in IRREGULAR || it.lowercase().endsWith("ed")) } ?: return null
            return "$doer $verb${toYou(rest)}"
        }
        return "${adverb.replaceFirstChar(Char::uppercaseChar)}${if (adverb.isEmpty()) "You" else "you"} $verb${toYou(rest)}"
    }

    // The writer's words as the user's: "I", "my", "me" → "you", "your".
    internal fun toYou(text: String): String = YOU.fold(text) { t, (mine, yours) ->
        Regex("(?<![\\p{L}'’])" + Regex.escape(mine) + "(?![\\p{L}'’])", if (mine.startsWith("I")) emptySet() else setOf(RegexOption.IGNORE_CASE)).replace(t, yours)
    }
}
