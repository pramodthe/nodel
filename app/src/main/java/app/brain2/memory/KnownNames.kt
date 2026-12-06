package app.brain2.memory

import app.brain2.core.privacy.Countries
import app.brain2.core.privacy.NameSpotter

/**
 * The names memory knows for people, places and organisations, for the router: a question that names one ("What did
 * Anna say?") is about the user's own life, so it goes to memory.
 */
object KnownNames {
    /**
     * Reads the names from memory's graph. Reads the graph each time: call it per message, not in a loop.
     *
     * @return Each entity's name and aliases, as [from] keeps them. Empty if memory knows none.
     * @throws Exception If memory can't be read.
     */
    suspend fun read(memory: Brain2Memory): List<String> = memory.use { m ->
        m.client.db.run("MATCH (e:Entity {user_id: \$user}) WHERE e.type IN ['PERSON', 'LOCATION', 'ORGANIZATION'] " +
            "RETURN e.name AS name, e.type AS type, e.aliases AS aliases", "user" to Brain2Memory.USER)
    }.let { rows ->
        from(rows.map { r -> Triple(r["name"]?.toString().orEmpty(), r["type"]?.toString().orEmpty(), (r["aliases"] as? List<*>).orEmpty().map { it.toString() }) })
    }

    /**
     * Keeps the names that name someone or somewhere.
     *
     * A name is tidied first ("Lent Jonah", which a small model learned from "Lent Jonah £60", is Jonah). A role or
     * relation word learned as a name ("sister", "manager") names nobody, and a country says little about the user
     * ("What's the capital of Japan?" isn't about them), so both are left out; an alias is kept only if it is written
     * like a name (a capital or a digit) and isn't such a word.
     *
     * @param entities Memory's entities as (name, stored type, aliases), e.g. ("Anna", "PERSON", ["sister", "Annie"]).
     * @return The names and aliases kept, each once (ignoring case), e.g. ["Anna", "Annie"]. Empty if none is kept.
     */
    fun from(entities: List<Triple<String, String, List<String>>>): List<String> {
        fun proper(s: String) = s.any { it.isUpperCase() || it.isDigit() }
        val out = LinkedHashMap<String, String>()
        for ((learned, stored, aliases) in entities) {
            val type = when (stored.uppercase()) { "PERSON" -> "person"; "LOCATION" -> "place"; else -> "org" }
            val name = NameSpotter.tidy(learned, type, capped = false) ?: continue
            if ((' ' !in name && NameSpotter.isGeneric(name)) || name.length < 2 || name.equals("user", true)) continue
            if (type == "place" && Countries.isCountry(name)) continue
            val kept = aliases.mapNotNull { NameSpotter.tidy(it.trim(), type, capped = false) }.filter { proper(it) && !NameSpotter.isGeneric(it) }
            for (n in listOf(name) + kept) out.putIfAbsent(n.lowercase(), n)
        }
        return out.values.toList()
    }
}
