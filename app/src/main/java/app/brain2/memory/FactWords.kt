package app.brain2.memory

/**
 * Turns a stored fact into plain words: "Anna RESIDES_AT Lewes" becomes "Anna resides at Lewes", and memory's name for
 * the writer, "user", becomes "you".
 */
internal object FactWords {
    private val TYPE = Regex("\\b[A-Z]+(?:_[A-Z]+)+\\b|\\b[A-Z]{4,}\\b")
    private val WRITER = Regex("\\buser\\b")
    fun plain(fact: String): String = WRITER.replace(TYPE.replace(fact) { it.value.lowercase().replace('_', ' ') }, "you")
        .replaceFirstChar { it.uppercase() }
}
