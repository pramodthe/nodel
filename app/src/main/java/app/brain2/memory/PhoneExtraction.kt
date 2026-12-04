package app.brain2.memory

/**
 * Reading a message for memory on the phone a sentence at a time: Gemini Nano (the phone's earlier model) found what one statement says, but in a
 * message of two ("My hotel budget is $150 a night. I'm allergic to peanuts.") it kept only the first. Each sentence is
 * part of the message, so every quote it gives is still the message's own words.
 */
object PhoneExtraction {
    /** At most this many calls for one message: a long note is read in this many pieces, a few sentences each. */
    const val MAX_PIECES = 8

    /**
     * Returns the pieces to read: one per sentence, or the sentences grouped into [MAX_PIECES] pieces if there are more.
     *
     * @param text A message, e.g. "My hotel budget is $150 a night. I'm allergic to peanuts.".
     * @return e.g. ["My hotel budget is $150 a night.", "I'm allergic to peanuts."]; the whole text if it is one sentence.
     */
    fun pieces(text: String): List<String> {
        val sentences = text.trim().split(Regex("(?<=[.!?])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (sentences.size < 2) return listOf(text.trim())
        val per = (sentences.size + MAX_PIECES - 1) / MAX_PIECES
        return sentences.chunked(per).map { it.joinToString(" ") }
    }

    /**
     * Returns what the pieces' readings found together: each entity, relation, ended fact and preference once.
     *
     * @param parts One reading per piece, in order.
     * @return Everything found, the first reading of a duplicate kept. Empty if nothing was found.
     */
    fun merge(parts: List<MemExtraction>): MemExtraction = if (parts.size == 1) parts[0] else MemExtraction(
        entities = parts.flatMap { it.entities }.distinctBy { it.name.trim().lowercase() },
        relations = parts.flatMap { it.relations }.distinctBy { listOf(it.source, it.type, it.target).joinToString("|").lowercase() },
        ended = parts.flatMap { it.ended }.distinctBy { listOf(it.source, it.type, it.target).joinToString("|").lowercase() },
        preferences = parts.flatMap { it.preferences }.distinctBy { it.preference.trim().lowercase() },
    )
}
