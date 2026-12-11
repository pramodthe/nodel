package app.nodel.memory

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/**
 * Debug builds only: Maya's memory graph as JSON, for the web demo (`web/`), which rebuilds it in the browser with
 * Relate's WebAssembly build and queries it with Cypher. Every live node and relationship with its properties, read as
 * [MemoryExport] reads them (date-times as text, flagged, so the page turns them back into date-times), except: the
 * notes' chunks and every vector, Personal's details (ID numbers, passwords, addresses: left out of exports by default),
 * and the Ask chat with its reasoning traces. The notes keep their words. Written to `<external files>/nodel-memory-web.json`.
 */
object WebExport {
    private val LEFT_OUT = listOf("Chunk", "ReasoningTrace", "ReasoningStep", "ToolCall") + MemoryExport.Part.PERSONAL.labels
    private val NO_PROPS = setOf("embedding", "task_embedding")

    // A node the demo keeps: not left out, not the chat (a conversation that isn't a note) or its messages.
    private fun kept(x: String) = "NOT any(l IN labels($x) WHERE l IN \$out) AND NOT ($x:Conversation AND NOT $x:Source) " +
        "AND NOT ($x:Message AND NOT EXISTS { MATCH (:Source)-[:HAS_MESSAGE]->($x) })"

    // A property list as [key, value, isDateTime] triples, as MemoryExport reads them.
    private fun props(x: String) = "[k IN [k IN keys($x) WHERE NOT k IN \$noProps] | [k, CASE WHEN valueType($x[k]) STARTS WITH 'ZONED DATETIME' " +
        "THEN toString($x[k]) ELSE $x[k] END, valueType($x[k]) STARTS WITH 'ZONED DATETIME']]"

    /** Writes the JSON; returns the file and how many nodes and relationships it holds. */
    suspend fun export(context: Context, memory: NodelMemory): Triple<File, Int, Int> = withContext(Dispatchers.IO) {
        val params = mapOf("out" to LEFT_OUT, "noProps" to NO_PROPS.toList())
        val (nodes, rels) = memory.use { m ->
            val db = m.client.db
            db.runRaw("MATCH (x) WHERE ${kept("x")} RETURN elementId(x) AS id, labels(x) AS labels, ${props("x")} AS props", params) to
                db.runRaw("MATCH (a)-[r]->(b) WHERE ${kept("a")} AND ${kept("b")} " +
                    "RETURN elementId(a) AS a, elementId(b) AS b, type(r) AS type, ${props("r")} AS props", params)
        }
        val json = buildJsonObject {
            put("about", "Maya Hart's memory graph from Nodel (synthetic demo data), for the web demo.")
            put("nodes", JsonArray(nodes.map { n -> buildJsonObject {
                put("id", n["id"].toString())
                put("labels", JsonArray((n["labels"] as List<*>).map { JsonPrimitive(it.toString()) }))
                putProps(n["props"])
            } }))
            put("rels", JsonArray(rels.map { r -> buildJsonObject {
                put("a", r["a"].toString()); put("b", r["b"].toString()); put("type", r["type"].toString())
                putProps(r["props"])
            } }))
        }
        val out = File(context.getExternalFilesDir(null), "nodel-memory-web.json")
        out.writeText(json.toString())
        Triple(out, nodes.size, rels.size)
    }

    /**
     * Writes the Memory screen's graph page with Maya's graph, for the web demo: built as [app.nodel.graph.viewerPage]
     * builds it, with Nodel's look, but without Personal's records (by name only on the phone) and without the Ask chat
     * (its answers, and conversations that aren't notes). Written to `<external files>/nodel-graph-web.html`.
     *
     * @return The file, and how many people, places, things and records it shows.
     */
    suspend fun graphPage(context: Context, graph: app.nodel.AppGraph): Pair<File, Int> = withContext(Dispatchers.IO) {
        val (html, shown) = graph.memory.use { m ->
            val personal = MemoryExport.Part.PERSONAL.labels.toSet()
            val records = app.nodel.graph.AgentLayer.read(m.client.db).filter { it.label !in personal }
            val data = m.graphData(NodelMemory.USER)
            // The chat's conversations have no source; whatever they taught goes with them.
            val chats = data["chats"]?.jsonArray.orEmpty()
            val chat = chats.filter { it.jsonObject["source"] is JsonNull }.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }.toSet()
            fun fromChat(e: JsonElement) = (e.jsonObject["chat"] as? JsonPrimitive)?.contentOrNull in chat
            val clean = JsonObject(data + mapOf(
                "chats" to JsonArray(chats.filterNot { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull in chat }),
                "answers" to JsonArray(emptyList()),
                "facts" to JsonArray(data["facts"]?.jsonArray.orEmpty().filterNot(::fromChat)),
                "preferences" to JsonArray(data["preferences"]?.jsonArray.orEmpty().filterNot(::fromChat)),
            ))
            val withRecords = app.nodel.graph.AgentLayer.add(clean, records)
            app.nodel.graph.AgentLayer.page(io.github.pramodthe.relatememory.memory.graphPage(withRecords, "Maya's memory", "light", true)) to
                (withRecords["entities"]?.jsonArray?.size ?: 0)
        }
        val out = File(context.getExternalFilesDir(null), "nodel-graph-web.html")
        out.writeText(app.nodel.graph.GraphSkin.apply(html))
        out to shown
    }

    // "props": the plain properties; "dates": the names of those that are date-times.
    private fun kotlinx.serialization.json.JsonObjectBuilder.putProps(raw: Any?) {
        val triples = (raw as? List<*>).orEmpty().mapNotNull { it as? List<*> }
        put("props", JsonObject(triples.associate { t -> t[0].toString() to element(t[1]) }))
        put("dates", JsonArray(triples.filter { it[2] == true }.map { JsonPrimitive(it[0].toString()) }))
    }

    private fun element(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is Boolean -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is String -> JsonPrimitive(v)
        is List<*> -> JsonArray(v.map(::element))
        is Map<*, *> -> JsonObject(v.entries.associate { it.key.toString() to element(it.value) })
        else -> JsonPrimitive(v.toString())
    }
}
