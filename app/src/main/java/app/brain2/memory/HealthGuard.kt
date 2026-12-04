package app.brain2.memory

import app.brain2.core.privacy.HealthWords
import io.github.pramodthe.relatememory.Memory

/**
 * Keeps what came from health notes out of text that is about to leave the phone.
 *
 * A health note is organised on the phone only, but its words can still come back later: in memory's search results,
 * in the facts about an entity, or in the saved chat. Before such text goes to the cloud model, [strip] drops every
 * line that repeats a line of a health note, every line with a health word, every line naming something that only
 * health notes mention, and every preference filed under a health category ("- [diet_health] takes Keppra in the
 * evening", which a health note taught but which names no health word).
 *
 * @param healthLines The lines of the health notes, e.g. "Rx: Sertraline 50 mg". Compared ignoring case and spacing.
 * @param names Names that only health notes mention, e.g. "Sertraline". Matched as whole words, ignoring case.
 * @param off True to strip nothing: only for [NONE], the one feature the user allowed to send health lines (Think ahead).
 */
class HealthGuard(healthLines: Collection<String>, names: Collection<String>, private val off: Boolean = false) {
    private val lines = healthLines.map(::plain).filter { it.length >= MIN_LINE }.toSet()
    private val name = names.map { it.trim() }.filter { it.length >= 2 }.takeIf { it.isNotEmpty() }
        ?.let { n -> Regex("(?i)(?<![\\p{L}\\p{N}])(?:" + n.joinToString("|") { Regex.escape(it) } + ")(?![\\p{L}\\p{N}])") }

    /**
     * Removes the lines described above.
     *
     * @param text Text bound for the cloud, e.g. a tool result with one message per line.
     * @return The text without those lines; unchanged if it has none of them, or if this guard is [NONE].
     */
    fun strip(text: String): String = if (off) text else text.lines().filterNot(::isHealth).joinToString("\n")

    private fun isHealth(line: String): Boolean {
        if (HealthWords.matches(line) || name?.containsMatchIn(line) == true) return true
        // A preference under a health category stays out, unless it is plainly a diet the user chose: memory files "is
        // vegetarian" under diet_health, next to medicines, and the cloud must know it to suggest a dinner.
        if (HEALTH_CATEGORY.containsMatchIn(line) && !(DIET_CATEGORY.containsMatchIn(line) && DIET.containsMatchIn(line))) return true
        val said = plain(line.replace(SPEAKER, ""))
        return said.length >= MIN_LINE && lines.any { it == said || it in said || (said.length >= MIN_PART && said in it) }
    }

    companion object {
        /**
         * Strips nothing: for Think ahead, which the user turned on knowing that health items go to the cloud with every
         * name hidden (agent-v2.md decision 18). Every other cloud feature keeps its health filter.
         */
        val NONE = HealthGuard(emptyList(), emptyList(), off = true)

        /** Only the health-word check: for when the health notes can't be read. */
        val WORDS_ONLY = HealthGuard(emptyList(), emptyList())

        // Shorter lines ("Thanks", "Yes") are too common to tell apart.
        private const val MIN_LINE = 8
        // A line that is only part of a health note's line still gives it away when it is this long.
        private const val MIN_PART = 20
        // A preference's category, as memory writes it: "- [diet_health] takes ...", "- [medical] ...".
        private val HEALTH_CATEGORY = Regex("(?i)^\\s*(?:- )?\\[[a-z_ ]*(?:health|medic|symptom|treatment|condition|diagnos)[a-z_ ]*]")
        private val DIET_CATEGORY = Regex("(?i)^\\s*(?:- )?\\[diet_health]")
        // Diets people choose; nothing here is a condition (allergies and intolerances have health words and stay out).
        private val DIET = Regex("(?i)\\b(?:vegetarian|vegan|pescatarian|plant-based|halal|kosher|teetotal|" +
            "(?:doesn'?t|does not|don'?t|do not|never) (?:eat|drink)s? (?:meat|pork|beef|fish|seafood|alcohol|eggs|dairy))\\b")
        // What comes before a message's words: "- [2026-11-29 | note-42 #0] user: ".
        private val SPEAKER = Regex("^\\s*(?:- )?(?:\\[[^\\]]*]\\s*)?(?:user|assistant):\\s*")

        private fun plain(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

        /**
         * Reads the health notes' messages, and the names only they mention, from memory.
         *
         * @param sessions The memory conversations of health notes, e.g. listOf("note-12") (see MemoryIndex).
         * @return The guard; [WORDS_ONLY] if there are no health notes.
         */
        fun load(memory: Memory, sessions: List<String>): HealthGuard {
            if (sessions.isEmpty()) return WORDS_ONLY
            val params = arrayOf("user" to Brain2Memory.USER, "sessions" to sessions)
            val texts = memory.client.db.run(HEALTH_MESSAGES, *params).mapNotNull { it["text"]?.toString() }
            val names = memory.client.db.run(HEALTH_ONLY_NAMES, *params).flatMap { r ->
                listOfNotNull(r["name"]?.toString()) + (r["aliases"] as? List<*>).orEmpty().mapNotNull { it?.toString() }
            }
            val others = memory.client.db.run(OTHER_MESSAGES, *params).mapNotNull { it["text"]?.toString() }
            return HealthGuard(texts.flatMap { it.lines() }, healthOnly(names, others))
        }

        /**
         * Returns the [names] that no other text mentions. A name a health note shares with other notes is not health
         * information (the user's own name is on their prescription and in their "about me" note), even when memory
         * learned the other mention as "user" rather than as that name.
         *
         * @param names Names that only health notes' learned entities mention, e.g. "Keppra", "Maya Hart".
         * @param others The texts of every other message and source part.
         * @return The names to keep out of the cloud, e.g. "Keppra". Empty if every name appears elsewhere.
         */
        fun healthOnly(names: List<String>, others: List<String>): List<String> {
            val lower = others.map { it.lowercase() }
            return names.filter { n -> n.isNotBlank() && lower.none { n.lowercase() in it } }
        }

        private const val HEALTH_MESSAGES = """
            MATCH (:User {id: ${'$'}user})-[:HAS_CONVERSATION]->(c:Conversation)-[:HAS_MESSAGE]->(m:Message)
            WHERE c.session_id IN ${'$'}sessions
            RETURN m.content AS text
        """

        // Every message outside the health notes: sources' parts and the chat.
        private const val OTHER_MESSAGES = """
            MATCH (:User {id: ${'$'}user})-[:HAS_CONVERSATION]->(c:Conversation)-[:HAS_MESSAGE]->(m:Message)
            WHERE NOT c.session_id IN ${'$'}sessions
            RETURN m.content AS text
        """

        // Entities that every mention puts in a health note (the user is never one of them).
        private const val HEALTH_ONLY_NAMES = """
            MATCH (:User {id: ${'$'}user})-[:HAS_CONVERSATION]->(c:Conversation)-[:HAS_MESSAGE]->(:Message)-[:MENTIONS]->(e:Entity)
            WITH e, collect(DISTINCT c.session_id) AS sessions
            WHERE e.key <> 'user' AND all(s IN sessions WHERE s IN ${'$'}sessions)
            RETURN e.name AS name, e.aliases AS aliases
        """
    }
}
