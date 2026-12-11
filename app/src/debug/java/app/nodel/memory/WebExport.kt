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

    /**
     * Writes Maya's map for the web demo: the streets (with their junctions, lengths and lines), the named places and her
     * pins within [radiusM] of her home's street, from the map file (OpenStreetMap's data, © OpenStreetMap contributors).
     * Her home pin goes at the middle of her street, not at the house: Maya is made up, but her address is a real one.
     * A place with opening hours on the map carries them as a fifth item.
     * Written to `<external files>/nodel-map-web.json`.
     *
     * @return The file and how many streets it holds.
     * @throws IllegalStateException If there's no map on the phone.
     */
    suspend fun mapJson(context: Context, graph: app.nodel.AppGraph, radiusM: Double = 2_500.0): Pair<File, Int> = withContext(Dispatchers.IO) {
        val wanted = graph.placeFinder.wanted()
        // Only to place the pins (a tiny radius: no streets needed here).
        val view = graph.maps.view(wanted, radiusM = 50.0) ?: error("there's no map on this phone")
        val street = wanted.firstOrNull { it.label == "Home" }?.query?.split(',')?.map { it.trim() }
            ?.firstNotNullOfOrNull { Regex("^\\d+[A-Za-z]?\\s+(.+)$").matchEntire(it)?.groupValues?.get(1) }
        fun r6(v: Any?) = Math.round((v as Number).toDouble() * 1e6) / 1e6
        graph.maps.use { d ->
            val mid = street?.let { d.runRaw("MATCH (a:Junction)-[s:STREET]->() WHERE s.name = \$s RETURN avg(a.at.latitude) AS lat, avg(a.at.longitude) AS lon",
                mapOf("s" to it)).firstOrNull()?.takeIf { r -> r["lat"] != null } }
            val cLat = (mid?.get("lat") as? Number)?.toDouble() ?: view.lat0
            val cLon = (mid?.get("lon") as? Number)?.toDouble() ?: view.lon0
            fun near(v: String) = "point.distance($v.at, point({latitude: %.7f, longitude: %.7f})) < %.1f".format(java.util.Locale.ROOT, cLat, cLon, radiusM)
            val rows = d.runRaw("MATCH (a:Junction) WHERE ${near("a")} MATCH (a)-[s:STREET]->(b:Junction) RETURN a.id AS a, b.id AS b, " +
                "a.at.latitude AS alat, a.at.longitude AS alon, b.at.latitude AS blat, b.at.longitude AS blon, s.length_m AS len, s.highway AS h, s.name AS name, s.shape AS shape")
            val pois = d.runRaw("MATCH (p:Poi) WHERE ${near("p")} RETURN p.name AS name, p.kind AS kind, p.at.latitude AS lat, p.at.longitude AS lon, p.hours AS hours")
            // Junctions, kinds and names by position, to keep the file small.
            val junction = LinkedHashMap<Long, Int>(); val jl = mutableListOf<JsonArray>()
            fun j(id: Any?, la: Any?, lo: Any?) = junction.getOrPut((id as Number).toLong()) { jl += JsonArray(listOf(JsonPrimitive(r6(la)), JsonPrimitive(r6(lo)))); jl.size - 1 }
            val kinds = LinkedHashMap<String, Int>(); val names = LinkedHashMap<String, Int>()
            val streets = rows.map { r ->
                JsonArray(listOf(JsonPrimitive(j(r["a"], r["alat"], r["alon"])), JsonPrimitive(j(r["b"], r["blat"], r["blon"])), JsonPrimitive((r["len"] as Number).toDouble()),
                    JsonPrimitive(kinds.getOrPut(r["h"].toString()) { kinds.size }),
                    JsonPrimitive(r["name"]?.toString()?.let { n -> names.getOrPut(n) { names.size } } ?: -1), JsonPrimitive(r["shape"].toString())))
            }
            val pins = view.pins.filter { it.kind != "home" || it.label == "Home" }.map { p ->
                val home = p.label == "Home" && mid != null
                buildJsonObject {
                    put("label", if (home) "Home ($street)" else p.label); put("kind", p.kind)
                    put("why", if (home) "Maya's street. She's made up, but her address is a real one, so the pin is on the street, not at a house." else p.why)
                    put("lat", if (home) r6(cLat) else r6(p.lat)); put("lon", if (home) r6(cLon) else r6(p.lon))
                }
            }
            val json = buildJsonObject {
                put("about", "Maya's map from Nodel: OpenStreetMap's streets and places within ${radiusM.toInt()} m of her street, and her pins (synthetic demo).")
                put("attribution", "© OpenStreetMap contributors (ODbL)")
                put("centre", JsonArray(listOf(JsonPrimitive(r6(cLat)), JsonPrimitive(r6(cLon)))))
                put("junctions", JsonArray(jl)); put("streets", JsonArray(streets))
                put("kinds", JsonArray(kinds.keys.map(::JsonPrimitive))); put("names", JsonArray(names.keys.map(::JsonPrimitive)))
                // [name, kind, lat, lon] and, when the map has them, OpenStreetMap's opening hours as written.
                put("pois", JsonArray(pois.map { p -> JsonArray(listOf(JsonPrimitive(p["name"].toString()), JsonPrimitive(p["kind"].toString()), JsonPrimitive(r6(p["lat"])),
                    JsonPrimitive(r6(p["lon"]))) + listOfNotNull((p["hours"] as? String)?.let(::JsonPrimitive))) }))
                put("pins", JsonArray(pins))
            }
            val out = File(context.getExternalFilesDir(null), "nodel-map-web.json")
            out.writeText(json.toString())
            out to streets.size
        }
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
