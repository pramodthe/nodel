package app.brain2.memory

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Removes pronouns that a model put where names belong in an extraction answer, before memory stores it.
 *
 * A small model lists "she" and "her" as other names for Priya, or makes "she" an entity of its own. Stored, a pronoun
 * becomes a name on the person's card ("Priya: your she, her"), and a name to hide before cloud calls, where it would
 * replace every "her" in the user's text. Code drops them, whichever model answered:
 * - a pronoun alias is dropped from its entity's aliases;
 * - an entity whose name is a pronoun is dropped, with the relations and ended facts that use it.
 *
 * Two checks then drop current facts their own quote doesn't support (the model proposes, code verifies; a doubtful
 * fact is dropped, never rewritten):
 * - a negated quote: "I never worked at Microsoft" is not a job ([NEGATIONS]);
 * - someone else's action: a fact about the user whose quote names another entity before the target and has no "I"
 *   or "we" there ("Anna recommended Hotel Granvia" is not the user recommending it).
 *
 * Everything else in the answer is left exactly as it was, including fields Brain2 does not know.
 */
object ExtractionCleanup {
    /** Words that point at someone or something without naming it, compared without case. */
    val PRONOUNS = setOf(
        "i", "me", "my", "mine", "myself", "you", "your", "yours", "yourself", "yourselves",
        "he", "him", "his", "himself", "she", "her", "hers", "herself", "it", "its", "itself",
        "we", "us", "our", "ours", "ourselves", "they", "them", "their", "theirs", "themselves",
        "this", "that", "these", "those", "someone", "somebody", "everyone", "anyone",
    )

    /** Words that turn a statement into its opposite, compared as whole words without case ("n't" as an ending). */
    val NEGATIONS = setOf("not", "never", "no", "neither", "nor", "nobody", "nothing", "cannot", "without")

    /** First-person subjects: before the target, they make a fact the user's own. */
    private val SUBJECTS = setOf("i", "i'm", "i've", "i'd", "i'll", "we", "we're", "we've", "we'd", "we'll")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun words(text: String) = Regex("[\\p{L}\\p{N}'’]+").findAll(text.lowercase()).map { it.value.replace('’', '\'') }.toList()

    /**
     * True if [quote] says the opposite of a plain statement, e.g. "I never worked at Microsoft". Only the clause that
     * names [target] counts, so "Tokyo is not in the USA, it's in Japan" still supports Tokyo being in Japan.
     */
    fun isNegated(quote: String, target: String = ""): Boolean {
        val t = target.trim().lowercase()
        val clause = quote.split(',', ';', '.', ':', '!', '?').firstOrNull { t.isNotEmpty() && t in it.lowercase() } ?: quote
        return words(clause).any { it in NEGATIONS || it.endsWith("n't") } || clause.lowercase().contains("no longer")
    }

    /**
     * True if [quote] shows someone other than the user doing it: another of [names] comes before [target] and no
     * first-person subject does, e.g. "Anna recommended Hotel Granvia" for target "Hotel Granvia".
     */
    fun isSomeoneElses(quote: String, target: String, names: Collection<String>): Boolean {
        val q = quote.lowercase()
        val at = q.indexOf(target.trim().lowercase()).takeIf { it > 0 } ?: return false
        val before = q.substring(0, at)
        if (words(before).any { it in SUBJECTS }) return false
        return names.any { n -> val name = n.trim().lowercase()
            name.isNotEmpty() && name != target.trim().lowercase() && name != USER && Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(name) + "(?![\\p{L}\\p{N}])").containsMatchIn(before) }
    }

    private const val USER = "user"

    /** True if [word] is only a pronoun, e.g. "Her" or " she ". */
    fun isPronoun(word: String): Boolean = word.trim().lowercase() in PRONOUNS

    /**
     * Cleans an extraction answer given as JSON text.
     *
     * @param answer The model's answer, e.g. `{"entities":[{"name":"Priya","type":"PERSON","aliases":["she"]}], …}`.
     * @return The same answer without pronoun aliases and pronoun-named entities (and what used them). Unchanged if it
     *   isn't a JSON object or has nothing to clean.
     */
    fun clean(answer: String): String {
        val start = answer.indexOf('{'); val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return answer
        val root = runCatching { json.parseToJsonElement(answer.substring(start, end + 1)) as? JsonObject }.getOrNull() ?: return answer
        val cleaned = clean(root)
        return if (cleaned == root) answer else cleaned.toString()
    }

    /** Cleans an extraction answer given as a JSON object; see [clean]. */
    fun clean(root: JsonObject): JsonObject {
        val entities = (root["entities"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val dropped = entities.mapNotNull { e -> e.str("name")?.takeIf { isPronoun(it) }?.trim()?.lowercase() }.toSet()
        fun uses(o: JsonObject) = listOf("source", "target").any { k -> o.str(k)?.trim()?.lowercase() in dropped }

        val out = root.toMutableMap()
        if ("entities" in root) out["entities"] = JsonArray(entities.filter { it.str("name")?.let(::isPronoun) != true }.map { e ->
            val aliases = e["aliases"] as? JsonArray ?: return@map e
            val kept = aliases.filter { a -> (a as? JsonPrimitive)?.contentOrNull?.let(::isPronoun) != true }
            if (kept.size == aliases.size) e else JsonObject(e + ("aliases" to JsonArray(kept)))
        })
        for (key in listOf("relations", "ended")) {
            val list = root[key] as? JsonArray ?: continue
            out[key] = JsonArray(list.filter { it !is JsonObject || !uses(it) })
        }
        // The quote checks, on current facts only: an ended fact's quote is meant to say "no longer".
        val names = entities.mapNotNull { it.str("name") }
        (out["relations"] as? JsonArray)?.let { list ->
            out["relations"] = JsonArray(list.filter { f ->
                val o = f as? JsonObject ?: return@filter true
                val quote = o.str("evidence") ?: return@filter true
                val source = o.str("source")?.trim()?.lowercase()
                !isNegated(quote, o.str("target").orEmpty()) && !(source == USER && isSomeoneElses(quote, o.str("target").orEmpty(), names))
            })
        }
        return JsonObject(out)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}
