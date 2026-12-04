package app.brain2.chat

/** Wording for a "maybe the same" question: what the pair is, and memory's facts in plain words. */
object SameText {
    /**
     * Return what two entities of [type] are, for "Same person?".
     *
     * @param type The entities' base type, e.g. "PERSON".
     * @return "person", "place", "organisation", "event" or "thing".
     */
    fun what(type: String): String = when (type.uppercase()) {
        "PERSON" -> "person"; "LOCATION" -> "place"; "ORGANIZATION" -> "organisation"; "EVENT" -> "event"; else -> "thing"
    }

    /**
     * Return a fact as memory lists it, in plain words: each relation name becomes words, and "user" becomes "you".
     *
     * @param fact e.g. "Tom Baker WORKS_AT Acme" or "SIBLING_OF user".
     * @param relations The ontology's relation names, so only those are reworded (never a name such as "AI").
     * @return e.g. "Tom Baker works at Acme" or "sibling of you". Unchanged if it has no relation name.
     */
    fun readable(fact: String, relations: Set<String>): String {
        // "user WANTS_TO_BE …" reads "you want to be …": the verb agrees when the user is the subject.
        val you = fact.trimStart().startsWith("user ")
        return Regex("\\b[A-Z][A-Z_]*[A-Z]\\b").replace(fact) { m ->
            if (m.value in relations) app.brain2.memory.MemoryGraph.verb(m.value, you = you && fact.substring(0, m.range.first).trim() == "user") else m.value
        }.replace(Regex("\\buser\\b"), "you")
    }
}
