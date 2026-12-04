package app.brain2.graph

/** How a name reads on a small disc. Pure, so it is unit-tested. */
object PersonText {
    private val TITLES = setOf("dr", "mr", "mrs", "ms", "miss", "mx", "prof", "sir", "dame", "rev", "fr", "auntie", "aunt", "uncle")

    /** The letter on a disc: "Dr. Okafor" → "O", "Priya" → "P"; a title alone keeps its own letter; "?" for a blank name. */
    fun initial(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val w = words.firstOrNull { it.trimEnd('.').lowercase() !in TITLES } ?: words.firstOrNull() ?: return "?"
        return w.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: w.take(1)
    }
}
