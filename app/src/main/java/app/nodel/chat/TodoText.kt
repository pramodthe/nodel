package app.nodel.chat

/** The open to-dos as one thing to say, for voice mode, where the To-dos page isn't opened. */
object TodoText {
    /**
     * Returns the to-dos said in a sentence: "You have no to-dos.", "You have one to-do: call the bank.", or the first
     * three and how many more ("You have 5 to-dos: call the bank, send Tom the deck, book the dentist, and 2 more.").
     *
     * @param open The open to-dos' words, soonest due first.
     */
    fun say(open: List<String>): String {
        val items = open.map { it.trim().trimEnd('.').replaceFirstChar { c -> c.lowercase() } }.filter { it.isNotEmpty() }
        return when (items.size) {
            0 -> "You have no to-dos."
            1 -> "You have one to-do: ${items[0]}."
            2, 3 -> "You have ${items.size} to-dos: ${items.dropLast(1).joinToString(", ")} and ${items.last()}."
            else -> "You have ${items.size} to-dos: ${items.take(3).joinToString(", ")}, and ${items.size - 3} more."
        }
    }
}
