package app.brain2.core.privacy


/** An entity in scope for a request, with every alias the user has used for it. */
data class ScopeEntity(val id: Long, val type: String, val canonical: String, val aliases: List<String>, val relationship: String? = null)

/** token → original text, used on-device to restore names in the model's answer. */
class TokenMap internal constructor(val tokens: Map<String, String>) {
    val size get() = tokens.size
}

data class Redacted(val text: String, val map: TokenMap)

/**
 * PII scrubbing (design.md §8.1 step 4). Order matters: emails and URLs before phone/ID digit runs.
 */
object PiiScanner {
    data class Rule(val name: String, val regex: Regex, val token: String)

    val RULES = listOf(
        Rule("email", Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[EMAIL]"),
        Rule("url", Regex("(https?://|www\\.)\\S+", RegexOption.IGNORE_CASE), "[URL]"),
        Rule("card", Regex("\\b(?:\\d[ -]?){13,19}\\b"), "[CARD]"),
        Rule("masked_card", Regex("(?:\\*{2,}|x{2,}|X{2,})\\s?\\d{4}\\b"), "[CARD]"),
        Rule("phone", Regex("(?<![\\w£$€])(?:\\+?\\d{1,3}[ .-]?)?(?:\\(?\\d{2,5}\\)?[ .-]?)\\d{3,4}[ .-]?\\d{3,4}\\b"), "[PHONE]"),
        Rule("postcode", Regex("\\b[A-Z]{1,2}\\d[A-Z\\d]?\\s?\\d[A-Z]{2}\\b"), "[POSTCODE]"),
        Rule("street", Regex("\\b\\d{1,4}\\s+[A-Z][a-z]+(?:\\s[A-Z][a-z]+)*\\s(?:Street|St|Road|Rd|Avenue|Ave|Lane|Ln|Close|Drive|Dr|Way|Place|Crescent|Terrace)\\b"), "[ADDRESS]"),
        Rule("id_number", Regex("\\b\\d{6,}\\b"), "[NUMBER]"),
    )

    fun scrub(text: String): String = RULES.fold(text) { acc, r -> r.regex.replace(acc, r.token) }
    fun findings(text: String): List<String> = RULES.flatMap { r -> r.regex.findAll(text).map { "${r.name}:${it.value}" } }
}

/**
 * Pseudonymises names and scrubs PII (design.md §8.1). Aliases are replaced longest-first,
 * case-insensitively, on word boundaries; tokens are stable within one request. Then each distinctive *part* of a
 * name ("Carol" of "Aunt Carol", "Waitrose" of "WAITROSE & PARTNERS") gets the same token wherever it is written
 * with a capital letter: found on 25 Nov in a real Reflect payload, where "Carol" went out on its own.
 */
object Redactor {
    private fun prefix(type: String) = when (type) {
        "person" -> "PERSON"; "place" -> "PLACE"; "org" -> "ORG"; "project" -> "PROJECT"
        "health" -> "HEALTH"; "name" -> "NAME"; else -> "THING"
    }

    /** Entity types whose names are split into parts. A "thing" ("desk lamp") is not a name. */
    internal val PART_TYPES = setOf("person", "place", "org", "project", "health", "name")

    /** Words in names that identify no one by themselves: titles, relations and generic place or company words. */
    private val GENERIC = setOf(
        "aunt", "auntie", "aunty", "uncle", "cousin", "nan", "nana", "gran", "granny", "grandma", "grandpa", "grandad",
        "mum", "mom", "mother", "dad", "father", "sister", "brother", "son", "daughter", "wife", "husband", "partner",
        "boss", "friend", "doctor", "mrs", "miss", "sir", "prof", "professor", "nurse", "the", "and", "for", "saint",
        "street", "road", "lane", "avenue", "way", "close", "drive", "square", "park", "town", "city", "village", "centre",
        "center", "station", "house", "hall", "home", "store", "stores", "shop", "market", "supermarket", "cafe", "café",
        "coffee", "restaurant", "bar", "pub", "hotel", "clinic", "hospital", "pharmacy", "surgery", "practice", "school",
        "college", "university", "office", "bank", "energy", "group", "company", "services", "service", "partners",
        "limited", "ltd", "plc", "inc", "llc", "trust", "nhs", "north", "south", "east", "west", "new", "old", "great",
        "little", "upper", "lower", "royal", "county", "national", "international", "health", "medical", "gym", "studio",
        "team", "project", "club", "church", "gardens", "garden", "court", "place", "terrace", "crescent", "hill", "green",
        "bridge", "river", "beach", "airport", "flat", "apartment", "apartments", "building", "tower", "mall",
        // People by their role at work or around the user ("my manager asked me…"): a role word names nobody.
        "manager", "colleague", "coworker", "co-worker", "teammate", "supervisor", "director", "ceo", "founder", "owner",
        "client", "customer", "neighbour", "neighbor", "landlord", "landlady", "tenant", "roommate", "flatmate",
        "housemate", "teacher", "tutor", "coach", "mentor", "student", "classmate", "lawyer", "accountant", "dentist",
        "mechanic", "plumber", "babysitter", "nanny", "girlfriend", "boyfriend", "fiance", "fiancé", "fiancee", "fiancée",
        "niece", "nephew", "grandmother", "grandfather", "grandson", "granddaughter", "stepmother", "stepfather",
        // Kinds of places and things to visit ("the museum my sister suggested"): a kind is not a name.
        "museum", "temple", "shrine", "gallery", "library", "theatre", "theater", "cinema", "stadium", "zoo", "aquarium",
        "castle", "palace", "cathedral", "mosque", "synagogue", "monastery", "market", "harbour", "harbor", "port",
        "lake", "mountain", "island", "forest", "campus", "factory", "warehouse", "venue", "bakery", "salon", "spa",
    )

    fun isGeneric(word: String) = word.lowercase() in GENERIC

    /**
     * The distinctive parts of these names: capitalised words of three letters or more that aren't [GENERIC] and
     * aren't already one of the names. "Aunt Carol" → Carol; "WAITROSE & PARTNERS" → WAITROSE; "Kemp Town" → Kemp.
     *
     * @param skipEveryday Leave out everyday words ("Blood" of "Blood Sciences"); false for a person, whose surname is
     *     hidden even when it is one ("Low" of "Sarah Low").
     */
    fun nameParts(names: Collection<String>, skipEveryday: Boolean = true): List<String> {
        val whole = names.map { it.trim().lowercase() }.toSet()
        return names.flatMap { n -> n.split(Regex("[\\s\\-&/,.()]+")) }
            .map { it.trim('\'', '’').removeSuffix("'s").removeSuffix("’s").removeSuffix("'S").removeSuffix("’S") }
            .filter { it.length >= 3 && it.first().isLetter() && it.first().isUpperCase() && it.lowercase() !in GENERIC && it.lowercase() !in whole &&
                !(skipEveryday && NameSpotter.isEveryday(it)) }
            .distinctBy { it.lowercase() }
    }

    /** A part, matched only where it starts with a capital letter, never inside a token like [PERSON_1]. */
    internal fun partRegex(part: String) = compiled("(?<![\\p{L}\\p{N}\\[_])" + Regex.escape(part) + "(?:[’']s)?(?![\\p{L}\\p{N}])", ignoreCase = true)

    /**
     * An alias as a whole word, with or without "'s". Never inside a token Brain2 already put in ("PLACE" of "[PLACE_3]"):
     * a word learned as a name by mistake would break the token, and the leak check would see the name in it.
     */
    internal fun aliasRegex(alias: String) = compiled("(?<![\\p{L}\\p{N}\\[_])" + Regex.escape(alias) + "(?:[’']s)?(?![\\p{L}\\p{N}_])", ignoreCase = true)

    // Sealing one request runs the same few hundred name patterns over every part: each is compiled once.
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    internal fun compiled(pattern: String, ignoreCase: Boolean): Regex {
        if (cache.size > CACHE_MAX) cache.clear()
        return cache.getOrPut((if (ignoreCase) "i:" else "c:") + pattern) {
            if (ignoreCase) Regex(pattern, RegexOption.IGNORE_CASE) else Regex(pattern)
        }
    }
    private const val CACHE_MAX = 20_000

    /**
     * @param readable Words never hidden as a part of a longer name, lower case, e.g. the home town for a weather search
     *     ("brighton" of "Brighton Churchill Square"). A whole alias is still replaced.
     */
    fun redact(text: String, scope: List<ScopeEntity>, withRelationshipLabels: Boolean = true, readable: Set<String> = emptySet()): Redacted {
        // One token per entity, however the caller built the list: the same name in two lists is one entity, and two
        // entities never share a token because each list numbered its own ids from -1 (which made "Hotel Avenida" come
        // back as another name).
        val entities = scope.groupBy { it.canonical.trim().lowercase() }.values
            // The spelling with capitals is the one put back ("Aunt Carol", not "aunt carol" from a voice note).
            .map { same -> same.maxBy { e -> e.canonical.count(Char::isUpperCase) }
                .copy(aliases = same.flatMap { it.aliases }.distinct(), relationship = same.firstNotNullOfOrNull { it.relationship }) }
            .mapIndexed { i, e -> e.copy(id = i.toLong()) }
        val counters = HashMap<String, Int>()
        val tokenOf = LinkedHashMap<Long, String>()
        val reverse = LinkedHashMap<String, String>()
        entities.forEach { e ->
            val p = prefix(e.type)
            val n = (counters[p] ?: 0) + 1; counters[p] = n
            val t = "[${p}_$n]"
            tokenOf[e.id] = t; reverse[t] = e.canonical
        }
        val replacements = entities.flatMap { e ->
            (e.aliases + e.canonical).map { it.trim() }.filter { it.length >= 2 }.distinct().map { it to e }
        }.sortedByDescending { it.first.length }

        val patterns = replacements.map { (alias, e) -> alias to tokenOf.getValue(e.id) }
        // A person's surname is hidden even when it is an everyday word ("Low" of "Sarah Low"); other names skip those.
        val parts = entities.filter { it.type in PART_TYPES }.flatMap { e -> nameParts(e.aliases + e.canonical, skipEveryday = e.type != "person").map { it to e } }
            .filter { (p, _) -> p.lowercase() !in readable }
            .filter { (p, _) -> replacements.none { it.first.equals(p, ignoreCase = true) } }
            .distinctBy { it.first.lowercase() }.sortedByDescending { it.first.length }
            .map { (p, e) -> p to tokenOf.getValue(e.id) }
        fun replaceAliases(input: String): String {
            // A name's pattern can only match where its letters are: names the text doesn't contain are skipped.
            val whole = patterns.filter { (alias, _) -> input.contains(alias, ignoreCase = true) }.fold(input) { acc, (alias, token) ->
                aliasRegex(alias).replace(acc) { m ->
                    val possessive = m.value.endsWith("'s") || m.value.endsWith("’s")
                    Regex.escapeReplacement(token + if (possessive) "'s" else "")
                }
            }
            return parts.filter { (part, _) -> input.contains(part, ignoreCase = true) }.fold(whole) { acc, (part, token) ->
                partRegex(part).replace(acc) { m ->
                    if (!m.value.first().isUpperCase()) m.value
                    else token + if (m.value.endsWith("'s") || m.value.endsWith("’s")) "'s" else ""
                }
            }
        }
        var out = replaceAliases(text)
        // Relationship label once, at the entity's first mention in the text (§8.1 step 3).
        if (withRelationshipLabels) entities.filter { it.relationship != null }.forEach { e ->
            val token = tokenOf.getValue(e.id)
            val i = out.indexOf(token)
            if (i >= 0) {
                val end = i + token.length + (if (out.startsWith("'s", i + token.length)) 2 else 0)
                // Labels can name other people ("Jonah's manager") — they are redacted too (found by B3 q14).
                out = out.substring(0, end) + " (${replaceAliases(e.relationship!!)})" + out.substring(end)
            }
        }
        // PII gets numbered, reversible tokens ([PHONE_1]) so on-device rehydration can restore it in answers;
        // the original value never appears in the payload.
        val piiIds = HashMap<String, String>()
        val piiCount = HashMap<String, Int>()
        for (r in PiiScanner.RULES) {
            val base = r.token.trim('[', ']')
            out = r.regex.replace(out) { m ->
                Regex.escapeReplacement(piiIds.getOrPut(m.value) {
                    val n = (piiCount[base] ?: 0) + 1; piiCount[base] = n
                    "[${base}_$n]".also { reverse[it] = m.value }
                })
            }
        }
        return Redacted(out, TokenMap(reverse))
    }
}

object Rehydrator {
    // A small model sometimes puts the possessive inside the brackets: "[PERSON_1's]".
    private val TOKEN = Regex("\\[((?:PERSON|PLACE|ORG|PROJECT|HEALTH|THING|NAME|EMAIL|URL|CARD|PHONE|POSTCODE|ADDRESS|NUMBER)_\\d+)(['’]s)?]")
    fun apply(text: String, map: TokenMap): String =
        TOKEN.replace(text) { m -> map.tokens["[${m.groupValues[1]}]"]?.let { it + m.groupValues[2] } ?: m.value }
}

/** Result of the leak assertions (design.md §8.2). */
class AssertionReport internal constructor(val failures: List<String>) {
    val passed get() = failures.isEmpty()
    fun toJson() = failures.joinToString(",", "[", "]") { "\"" + it.replace("\"", "'") + "\"" }
}

object LeakAssertions {
    const val DEFAULT_MAX_CHARS = 12_000

    /**
     * A1: no alias (≥ 3 chars) of any known entity, and no capitalised distinctive part of one ([nameParts], e.g. "Carol"
     * of "Aunt Carol"); A2 (optional): no evidence quote / 8-word span from scope; A3: no PII match; A4: size cap.
     */
    fun check(payload: String, knownAliases: Collection<String>, quotes: Collection<String> = emptyList(), maxChars: Int = DEFAULT_MAX_CHARS,
              nameParts: Collection<String> = emptyList()): AssertionReport {
        val f = mutableListOf<String>()
        val lower = payload.lowercase()
        // Each check runs only where the name's letters are (the same result, much faster).
        knownAliases.map { it.trim() }.filter { it.length >= 3 }.distinct().forEach { a ->
            val al = a.lowercase()
            // Not inside Brain2's own tokens: "place" in "[place_3]" is the token, not a name.
            if (al in lower && Redactor.compiled("(?<![\\p{L}\\p{N}\\[_])" + Regex.escape(al) + "(?![\\p{L}\\p{N}_])", ignoreCase = false).containsMatchIn(lower))
                f += "A1 alias leaked: ${a.take(1)}…"
        }
        nameParts.distinct().forEach { p ->
            if (payload.contains(p, ignoreCase = true) && Redactor.partRegex(p).findAll(payload).any { it.value.first().isUpperCase() })
                f += "A1 name leaked: ${p.take(1)}…"
        }
        quotes.filter { it.split(' ').size >= 8 }.forEach { q -> if (lower.contains(q.lowercase())) f += "A2 note text leaked" }
        PiiScanner.findings(payload).forEach { f += "A3 PII: ${it.substringBefore(':')}" }
        if (payload.length > maxChars) f += "A4 payload ${payload.length} > $maxChars chars"
        return AssertionReport(f.distinct())
    }
}

/** Entity types whose names identify someone or something about them: people, places, organisations, health items. */
val IDENTIFYING_TYPES = setOf("person", "place", "org", "health")

/**
 * "Unredacted characters sent" (R10.3): characters in a payload that match a known alias (A1) or PII (A3).
 * Computed over sent ledger payloads with the *current* alias table, so it also catches aliases learned later.
 */
fun leakedChars(payload: String, knownAliases: Collection<String>, nameParts: Collection<String> = Redactor.nameParts(knownAliases)): Int {
    var n = 0
    knownAliases.map { it.trim() }.filter { it.length >= 3 }.distinct().filter { payload.contains(it, ignoreCase = true) }.forEach { a ->
        Redactor.compiled("(?<![\\p{L}\\p{N}])" + Regex.escape(a) + "(?![\\p{L}\\p{N}])", ignoreCase = true).findAll(payload).forEach { n += it.value.length }
    }
    nameParts.filter { payload.contains(it, ignoreCase = true) }
        .forEach { p -> Redactor.partRegex(p).findAll(payload).filter { it.value.first().isUpperCase() }.forEach { n += it.value.length } }
    PiiScanner.RULES.forEach { r -> r.regex.findAll(payload).forEach { n += it.value.length } }
    return n
}

enum class ConsentLevel { ANSWER_FALLBACK, STRUCTURE, ONE_ITEM }

/**
 * The only object a cloud-capable model route accepts (design.md §3.2). Its constructor is private: the sole
 * way to obtain one is [CloudPayload.seal], which redacts, scrubs PII and runs the leak assertions. A payload
 * that fails the assertions cannot be created, so raw text cannot reach a cloud-capable call by mistake.
 */
class CloudPayload private constructor(
    val text: String,
    val map: TokenMap,
    val consent: ConsentLevel,
    val report: AssertionReport,
) {
    sealed interface Outcome {
        data class Sealed(val payload: CloudPayload) : Outcome
        data class Blocked(val report: AssertionReport, val redactedPreview: String) : Outcome
    }

    companion object {
        fun seal(
            rawPrompt: String, scope: List<ScopeEntity>, consent: ConsentLevel,
            quotes: Collection<String> = emptyList(), maxChars: Int = LeakAssertions.DEFAULT_MAX_CHARS,
            readable: Collection<String> = emptyList(),
        ): Outcome {
            val keep = readable.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
            val r = Redactor.redact(rawPrompt, scope, readable = keep)
            val aliases = scope.flatMap { it.aliases + it.canonical }
            val parts = scope.filter { it.type in Redactor.PART_TYPES }
                .flatMap { Redactor.nameParts(it.aliases + it.canonical, skipEveryday = it.type != "person") }.filter { it.lowercase() !in keep }
            val report = LeakAssertions.check(r.text, aliases, if (consent == ConsentLevel.STRUCTURE) quotes else emptyList(), maxChars, parts)
            return if (report.passed) Outcome.Sealed(CloudPayload(r.text, r.map, consent, report)) else Outcome.Blocked(report, r.text)
        }
    }
}
