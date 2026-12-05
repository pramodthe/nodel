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

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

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
        return JsonObject(out)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}
