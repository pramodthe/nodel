package app.brain2.genui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * The data a generated screen may show (step 1 of the GenUI pipeline, design.md §14.1). Every record is a JSON
 * object with a `kind`; components accept records by kind. The writer only ever sees [shape] — paths, kinds,
 * counts and the record's subject — never note text or values. Components reference records as `d.<path>`.
 */
class Dataset(val root: JsonObject) {

    /** Resolves "d.person.relations" → the JSON element, or null. */
    fun resolve(path: String): JsonElement? {
        val parts = path.removePrefix("d.").split('.').filter { it.isNotEmpty() }
        var cur: JsonElement? = root
        for (p in parts) cur = (cur as? JsonObject)?.get(p) ?: return null
        return cur
    }

    fun kindAt(path: String): String? = ((resolve(path) as? JsonObject)?.get("kind") as? JsonPrimitive)?.content

    /** Every record path with its kind, e.g. "d.person" → "person", "d.person.relations" → "relations". */
    fun records(): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        fun walk(prefix: String, o: JsonObject) {
            (o["kind"] as? JsonPrimitive)?.content?.let { out += prefix to it }
            o.forEach { (k, v) -> if (v is JsonObject) walk("$prefix.$k", v) }
        }
        root.forEach { (k, v) -> if (v is JsonObject) walk("d.$k", v) }
        return out
    }

    /** Shape for the writer: one line per record — path, kind, subject and size; no values. */
    fun shape(): String = records().joinToString("\n") { (path, kind) ->
        val o = resolve(path) as JsonObject
        val n = (o["items"] as? JsonArray)?.size
        val about = (o["about"] as? JsonPrimitive)?.content
        buildString {
            append(path.padEnd(24)).append(kind)
            if (about != null) append(" — about ").append(about)
            if (n != null) append(" — ").append(n).append(if (n == 1) " item" else " items")
        }
    }

    companion object {
        fun str(o: JsonObject?, key: String) = (o?.get(key) as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content
        fun JsonElement.asStringOrNull() = runCatching { jsonPrimitive.content }.getOrNull()
    }
}
