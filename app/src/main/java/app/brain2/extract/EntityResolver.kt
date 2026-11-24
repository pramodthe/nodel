package app.brain2.extract

/**
 * Maps a mention ("Dr. Okafor", "Mum", "priya") to an existing entity or a new one (R14, design.md §3.1).
 * Pure Kotlin over an in-memory alias snapshot so it is unit-testable; persistence is done by the caller.
 *
 * Order: relationship terms → exact normalised alias → fuzzy (typo / title / surname-only) → new.
 * Fuzzy matches are linked but flagged so the fact goes to review, and a remembered "different"
 * decision always wins over fuzzy matching.
 */
class EntityResolver(
    aliases: List<Alias>,
    private val differentPairs: Set<Pair<String, String>> = emptySet(),
) {
    data class Alias(val entityId: Long, val type: String, val normalized: String)

    sealed interface Resolution {
        val normalized: String
        data class Existing(val entityId: Long, override val normalized: String) : Resolution
        data class Fuzzy(val entityId: Long, override val normalized: String, val matchedAlias: String) : Resolution
        data class New(override val normalized: String, val canonical: String, val type: String, val relationship: String?) : Resolution
    }

    private val byAlias = HashMap<String, Alias>()
    private val all = ArrayList<Alias>()

    init { aliases.forEach { add(it) } }

    /** Registers an alias created during this run so later mentions in the same note resolve to it. */
    fun add(a: Alias) { byAlias.putIfAbsent(a.normalized, a); all += a }

    fun resolve(name: String, type: String): Resolution {
        val rel = relationship(name)
        val n = if (rel != null) rel.first else normalize(name)
        byAlias[n]?.let { return Resolution.Existing(it.entityId, n) }
        if (rel != null) return Resolution.New(n, rel.second, "person", rel.second)

        fuzzy(n, type)?.let { return Resolution.Fuzzy(it.entityId, n, it.normalized) }
        return Resolution.New(n, displayName(name), type, null)
    }

    private fun fuzzy(n: String, type: String): Alias? {
        // Short nickname ("Pri" → "Priya"): linked only when exactly one known person name starts with it.
        if (n.length == 3 && ' ' !in n && (type == "person" || type == "thing")) {
            val candidates = all.filter { it.type == "person" && it.normalized.length > 3 && it.normalized.startsWith(n) }
                .filter { (n to it.normalized) !in differentPairs && (it.normalized to n) !in differentPairs }
                .distinctBy { it.entityId }
            return candidates.singleOrNull()
        }
        if (n.length < 4) return null
        val tokens = n.split(' ')
        return all.asSequence()
            .filter { it.type == type || type == "thing" || it.type == "thing" }
            .filter { (n to it.normalized) !in differentPairs && (it.normalized to n) !in differentPairs }
            .firstOrNull { a ->
                val other = a.normalized.split(' ')
                val maxEdits = if (n.length >= 8) 2 else 1
                // typo, e.g. "Okafur" ~ "Okafor"
                levenshtein(n, a.normalized) <= maxEdits ||
                    // surname/first-name only, e.g. "okafor" ⊂ "dr okafor", "priya" ⊂ "priya shah" — people only: for places
                    // and organisations a shared word is not the same thing ("brighton" ⊄ "42 western road brighton",
                    // "leeds" ⊄ "leeds studio").
                    (a.type == "person" && ((tokens.size == 1 && tokens[0].length >= 4 && tokens[0] in other) ||
                        (other.size == 1 && other[0].length >= 4 && other[0] in tokens)))
            }
    }

    companion object {
        /** Family and role words map to one stable entity per relationship. */
        private val RELATIONSHIPS = mapOf(
            "mum" to "Mum", "mom" to "Mum", "mother" to "Mum", "mam" to "Mum", "my mum" to "Mum", "my mom" to "Mum",
            "dad" to "Dad", "father" to "Dad", "my dad" to "Dad",
            "my sister" to "Sister", "my brother" to "Brother", "my partner" to "Partner",
            "my boss" to "Boss", "my manager" to "Boss", "my gp" to "GP", "my doctor" to "Doctor",
        )

        fun relationship(name: String): Pair<String, String>? {
            val n = name.lowercase().replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim()
            return RELATIONSHIPS[n]?.let { "rel:${it.lowercase()}" to it }
        }

        /** "Dr. Okafor's" → "dr okafor"; titles are retained (they disambiguate) but punctuation/possessives are not. */
        fun normalize(name: String): String =
            name.lowercase()
                .replace(Regex("[’']s\\b"), "")
                .replace(Regex("^the "), "")
                .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
                .replace(Regex("\\s+"), " ").trim()

        private fun displayName(name: String) = name.trim().replace(Regex("[’']s$"), "")

        fun levenshtein(a: String, b: String): Int {
            if (a == b) return 0
            if (kotlin.math.abs(a.length - b.length) > 2) return 99
            var prev = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val cur = IntArray(b.length + 1); cur[0] = i
                for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = cur
            }
            return prev[b.length]
        }
    }
}
