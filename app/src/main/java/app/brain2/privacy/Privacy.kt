package app.brain2.privacy

import app.brain2.extract.EntityResolver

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
 * case-insensitively, on word boundaries; tokens are stable within one request.
 */
object Redactor {
    private fun prefix(type: String) = when (type) {
        "person" -> "PERSON"; "place" -> "PLACE"; "org" -> "ORG"; "project" -> "PROJECT"
        "health" -> "HEALTH"; else -> "THING"
    }

    fun redact(text: String, scope: List<ScopeEntity>, withRelationshipLabels: Boolean = true): Redacted {
        val counters = HashMap<String, Int>()
        val tokenOf = LinkedHashMap<Long, String>()
        val reverse = LinkedHashMap<String, String>()
        scope.forEach { e ->
            val p = prefix(e.type)
            val n = (counters[p] ?: 0) + 1; counters[p] = n
            val t = "[${p}_$n]"
            tokenOf[e.id] = t; reverse[t] = e.canonical
        }
        val replacements = scope.flatMap { e ->
            (e.aliases + e.canonical).map { it.trim() }.filter { it.length >= 2 }.distinct().map { it to e }
        }.sortedByDescending { it.first.length }

        val patterns = replacements.map { (alias, e) ->
            Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(alias) + "(?:[’']s)?(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE) to tokenOf.getValue(e.id)
        }
        fun replaceAliases(input: String): String = patterns.fold(input) { acc, (rx, token) ->
            rx.replace(acc) { m ->
                val possessive = m.value.endsWith("'s") || m.value.endsWith("’s")
                Regex.escapeReplacement(token + if (possessive) "'s" else "")
            }
        }
        var out = replaceAliases(text)
        // Relationship label once, at the entity's first mention in the text (§8.1 step 3).
        if (withRelationshipLabels) scope.filter { it.relationship != null }.forEach { e ->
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

    /** Builds scope entities from the alias table, adding relationship labels from attributes. */
    fun scopeFrom(rows: List<app.brain2.data.AliasRow>): List<ScopeEntity> =
        // The user's own node ("You" / "me") identifies no one and must stay readable as "the user".
        rows.filterNot { it.attributesJson.contains("\"self\":true") }.groupBy { it.entityId }.map { (id, rs) ->
            val r = rs.first()
            val rel = Regex("\"relationship\"\\s*:\\s*\"([^\"]+)\"").find(r.attributesJson)?.groupValues?.get(1)
            ScopeEntity(id, r.type, r.canonicalName,
                rs.map { it.alias } + listOfNotNull(EntityResolver.relationship(r.canonicalName)?.second?.takeIf { r.normalizedAlias.startsWith("rel:") }),
                rel?.takeIf { r.type == "person" && !it.equals(r.canonicalName, true) })
        }
}

object Rehydrator {
    private val TOKEN = Regex("\\[(PERSON|PLACE|ORG|PROJECT|HEALTH|THING|EMAIL|URL|CARD|PHONE|POSTCODE|ADDRESS|NUMBER)_\\d+]")
    fun apply(text: String, map: TokenMap): String = TOKEN.replace(text) { m -> map.tokens[m.value] ?: m.value }
}

/** Result of the leak assertions (design.md §8.2). */
class AssertionReport internal constructor(val failures: List<String>) {
    val passed get() = failures.isEmpty()
    fun toJson() = failures.joinToString(",", "[", "]") { "\"" + it.replace("\"", "'") + "\"" }
}

object LeakAssertions {
    const val DEFAULT_MAX_CHARS = 12_000

    /**
     * A1: no alias (≥ 3 chars) of any known entity; A2 (optional): no evidence quote / 8-word span from scope;
     * A3: no PII match; A4: size cap.
     */
    fun check(payload: String, knownAliases: Collection<String>, quotes: Collection<String> = emptyList(), maxChars: Int = DEFAULT_MAX_CHARS): AssertionReport {
        val f = mutableListOf<String>()
        val lower = payload.lowercase()
        knownAliases.map { it.trim() }.filter { it.length >= 3 }.distinct().forEach { a ->
            if (Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(a.lowercase()) + "(?![\\p{L}\\p{N}])").containsMatchIn(lower)) f += "A1 alias leaked: ${a.take(1)}…"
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
fun leakedChars(payload: String, knownAliases: Collection<String>): Int {
    var n = 0
    knownAliases.map { it.trim() }.filter { it.length >= 3 }.distinct().forEach { a ->
        Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(a) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).findAll(payload).forEach { n += it.value.length }
    }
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
        ): Outcome {
            val r = Redactor.redact(rawPrompt, scope)
            val aliases = scope.flatMap { it.aliases + it.canonical }
            val report = LeakAssertions.check(r.text, aliases, if (consent == ConsentLevel.STRUCTURE) quotes else emptyList(), maxChars)
            return if (report.passed) Outcome.Sealed(CloudPayload(r.text, r.map, consent, report)) else Outcome.Blocked(report, r.text)
        }
    }
}
