package app.brain2.core.privacy

/**
 * The names to hide before anything goes to the cloud: every person, place and organisation Brain2's memory knows,
 * and every name found in the user's notes.
 *
 * One place for every cloud feature to ask, so none of them keeps its own idea of what a name is. The app sets
 * [source] at start-up (from memory); until then, and in unit tests, there are no names.
 */
object CloudScope {
    /** Where the names come from. Set once by the app. */
    @Volatile var source: suspend () -> List<ScopeEntity> = { emptyList() }

    /**
     * Returns the names to hide right now, longest first.
     *
     * @throws Exception If memory can't be read. Callers must then not send: an empty list would mean sending names
     *     as they are.
     */
    suspend fun current(): List<ScopeEntity> = source()

    /**
     * Builds the list from the names found in notes and the entities in memory.
     *
     * @param spotted Names found in the user's words, e.g. NameSpotter.Name("Hove", "place").
     * @param entities Memory's entities as (name, stored type, aliases), e.g. ("Anna", "PERSON", ["sister"]).
     * @return One entry per name (first spelling wins), longest first. People, places and organisations always; an
     *     event or thing only if it is written with a capital or a digit ("Dyson", not "peanuts"). An alias that is
     *     an ordinary word ("sister") is left out, so the word itself stays readable.
     */
    fun build(spotted: List<NameSpotter.Name>, entities: List<Triple<String, String, List<String>>>): List<ScopeEntity> {
        val byKey = LinkedHashMap<String, ScopeEntity>()
        fun proper(s: String) = s.any { it.isUpperCase() || it.isDigit() }
        // The same name twice is one entity, spelt with capitals if either spelling has them ("Aunt Carol", not
        // "aunt carol" from a voice note): that spelling is the one put back in the answer.
        fun put(e: ScopeEntity) {
            val old = byKey[e.canonical.lowercase()]
            byKey[e.canonical.lowercase()] = if (old == null) e else old.copy(
                canonical = if (e.canonical.count(Char::isUpperCase) > old.canonical.count(Char::isUpperCase)) e.canonical else old.canonical,
                aliases = (old.aliases + e.aliases).distinct())
        }
        for ((learned, stored, aliases) in entities) {
            val type = when (stored.uppercase()) { "PERSON" -> "person"; "LOCATION" -> "place"; "ORGANIZATION" -> "org"; else -> "thing" }
            // Tidied like the name book's ("Lent Jonah", which a small model learned from "Lent Jonah £60", is Jonah).
            val name = NameSpotter.tidy(learned, type, capped = false) ?: continue
            // A relation word learned as an entity ("sister") names nobody, and hiding it would hide the word everywhere.
            if (' ' !in name && Redactor.isGeneric(name)) continue
            if (name.length < 2 || name.equals("user", true) || (type == "thing" && !proper(name))) continue
            // A country isn't hidden: the cloud needs it for "Which country do I live in?", and it says little.
            if (type == "place" && Countries.isCountry(name)) continue
            val kept = aliases.mapNotNull { NameSpotter.tidy(it.trim(), type, capped = false) }.filter { proper(it) && !Redactor.isGeneric(it) }
            put(ScopeEntity(0, type, name, (listOf(name) + kept).distinct()))
        }
        // A word learned as a name by mistake ("in", "Called Daniel") would hide that word everywhere: tidied first.
        for (n in spotted) NameSpotter.tidy(n.text, n.type)?.let {
            // A role or kind the name book took for a name ("manager", "museum"): hiding it would hide that word
            // everywhere, as a separate token, so the cloud could no longer tie "the museum" to the one it knows.
            if (' ' !in it && Redactor.isGeneric(it)) return@let
            if (Countries.isCountry(it)) return@let
            put(ScopeEntity(0, n.type, it, listOf(it)))
        }
        return byKey.values.sortedByDescending { it.canonical.length }.mapIndexed { i, e -> e.copy(id = -1L - i) }
    }
}
