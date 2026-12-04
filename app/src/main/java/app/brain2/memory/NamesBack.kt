package app.brain2.memory

/**
 * Puts real names back into a cloud reply. Before a request leaves the phone, every name becomes a token such as
 * `[PERSON_1]`; the request keeps its own table of tokens, and the reply is turned back here, on the phone. Pure, so
 * it is unit-tested.
 */
object NamesBack {
    private val TOKEN = Regex("\\[?\\b([A-Z]+_\\d+)\\b]?")

    /**
     * Puts the real names back into a cloud reply, also where the model dropped a token's brackets.
     *
     * @param reply The cloud model's text, e.g. `{"name": "PERSON_1"}` or "[PLACE_2] is nice".
     * @param tokens The request's own table, token to name, e.g. "[PERSON_1]" to "Anna".
     * @return The reply with every known token replaced by its name; unknown tokens are left as they are.
     */
    fun restore(reply: String, tokens: Map<String, String>): String =
        TOKEN.replace(reply) { m -> tokens["[${m.groupValues[1]}]"] ?: m.value }

    private val SEALED = Regex("\\[[A-Z]+_\\d+]")
    private val JSON_STRING = Regex("\"(?:[^\"\\\\]|\\\\.)*\"")
    // Alignment gives up beyond this many tries (a message with many tokens and almost no words between them).
    private const val MAX_ALIGN_STEPS = 20_000
    private const val MAX_SPELLING = 80

    /**
     * Puts the real names back into a cloud reply about one message, spelt as the message spells them wherever
     * the reply quotes it.
     *
     * A person is one token however they are written ("Tom Reed", later just "Tom"). Restored with the full name,
     * a quote of the second sentence would no longer be in the message, and the fact would be dropped as unquoted.
     *
     * @param reply The cloud model's JSON, e.g. `{"evidence": "[PERSON_1] works at [ORG_1]"}`.
     * @param tokens The request's own table, token to name, e.g. "[PERSON_1]" to "Tom Reed".
     * @param sealedMessage The message as it was sent, e.g. "[PERSON_1] is here. [PERSON_1] works at [ORG_1]."
     * @param message The message as the user wrote it, e.g. "Tom Reed is here. Tom works at Acme."
     * @return The reply with names back: `{"evidence": "Tom works at Acme"}`. A string that is not a quote of the
     *     message, or any reply when the two messages can't be lined up, gets the table's names instead.
     */
    fun restore(reply: String, tokens: Map<String, String>, sealedMessage: String, message: String): String {
        val spelt = spellings(sealedMessage, message) ?: return restore(reply, tokens)
        val starts = SEALED.findAll(sealedMessage).map { it.range.first }.toList()
        val quotesRestored = JSON_STRING.replace(reply) { literal ->
            val raw = literal.value
            if (!SEALED.containsMatchIn(raw)) return@replace raw
            val at = sealedMessage.indexOf(raw.substring(1, raw.length - 1).replace("\\\"", "\"").replace("\\n", "\n").replace("\\\\", "\\"))
            if (at < 0) return@replace raw
            var n = starts.indexOfFirst { it >= at }
            SEALED.replace(raw) { m -> spelt.getOrNull(n++)?.replace("\\", "\\\\")?.replace("\"", "\\\"") ?: m.value }
        }
        return restore(quotesRestored, tokens)
    }

    /**
     * Finds what each token in a sealed message stood for, by lining the sealed message up with the original.
     *
     * @return One spelling per token, in order, e.g. ["Tom Reed", "Tom", "Acme"]; empty if there are no tokens;
     *     null if the two texts can't be lined up.
     */
    fun spellings(sealedMessage: String, message: String): List<String>? {
        val marks = SEALED.findAll(sealedMessage).toList()
        // The words between tokens, which both texts share; the redactor writes a straight apostrophe for "’s".
        val between = (0..marks.size).map { i ->
            sealedMessage.substring(if (i == 0) 0 else marks[i - 1].range.last + 1, if (i == marks.size) sealedMessage.length else marks[i].range.first)
        }
        val plain = message.replace('’', '\'')
        if (!plain.startsWith(between[0])) return null
        val out = ArrayList<String>()
        var steps = 0
        // Token i starts at `from`. Try the shortest spelling first after which the rest still lines up.
        fun place(i: Int, from: Int): Boolean {
            if (i == marks.size) return from == plain.length
            val next = between[i + 1]
            var end = from + 1
            while (end <= plain.length && end - from <= MAX_SPELLING) {
                if (++steps > MAX_ALIGN_STEPS) return false
                if (plain.startsWith(next, end) && (i + 1 < marks.size || end + next.length == plain.length)) {
                    out += message.substring(from, end)
                    if (place(i + 1, end + next.length)) return true
                    out.removeAt(out.size - 1)
                }
                end++
            }
            return false
        }
        return if (place(0, between[0].length)) out else null
    }
}
