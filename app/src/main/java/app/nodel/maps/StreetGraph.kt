package app.nodel.maps

import io.github.pramodthe.relatememory.graph.Database
import java.io.File
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Adds the streets, addresses and places around some points to the user's map, a Relate file of its own (never
 * memory's), from an OpenStreetMap extract:
 *
 * - `(:Junction {id, at})`: where streets meet or end; `at` is a Relate point.
 * - `(:Junction)-[:STREET {name, highway, oneway, length_m, shape, way}]->(:Junction)`: one stretch of a street, path or
 *   road between two junctions; `shape` is its line as an encoded polyline (Google's format, 5 decimals), to draw it.
 * - `(:Address {osm, number, street, postcode, at})`: a house number, from a point or a building's middle.
 * - `(:Poi {osm, name, kind, hours, at})`: a named pharmacy, dentist, GP, shop, station… (`kind` is OpenStreetMap's;
 *   `hours` its `opening_hours` as written, when it has them, read by [OpeningHours]).
 * - `(:MapArea {lat, lon, radius_m, region, built_at})`: an area the map covers.
 *
 * Two passes over the extract: the nodes near the points first (their coordinates and tags), then the ways that reach
 * them. Everything is merged on OpenStreetMap's ids, so areas that overlap, or an area built again, add nothing twice.
 *
 * Limits: a street leaving the area is cut a little past its edge; a building's address is placed at the average of
 * its corners; OpenStreetMap often has a street but not its house numbers.
 */
object StreetGraph {
    /** A point to build the map around, e.g. a saved place. */
    data class Centre(val lat: Double, val lon: Double)

    /** What one build added (or found already there), and how long it took. */
    data class Counts(val junctions: Int, val streets: Int, val addresses: Int, val places: Int, val seconds: Double)

    // What counts as a street, path or road: anything people walk, cycle or drive on.
    private val ROUTABLE = setOf("motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential", "living_street",
        "service", "pedestrian", "track", "footway", "path", "cycleway", "steps", "bridleway", "road", "busway",
        "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link")
    private val AMENITY = setOf("pharmacy", "dentist", "doctors", "hospital", "clinic", "veterinary", "post_office", "library", "bank",
        "cafe", "restaurant", "pub", "school", "college", "university", "townhall", "police", "cinema", "theatre", "community_centre",
        "bus_station", "marketplace")
    private val SHOP = setOf("chemist", "supermarket", "convenience", "optician", "bakery", "books", "hardware", "doityourself",
        "furniture", "department_store", "mall", "hairdresser", "florist", "garden_centre")
    private val HEALTHCARE = setOf("dentist", "doctor", "pharmacy", "hospital", "clinic", "optometrist", "physiotherapist")

    private fun kind(t: OsmPbf.Tags): String? = t["amenity"]?.takeIf { it in AMENITY }
        ?: t["healthcare"]?.takeIf { it in HEALTHCARE } ?: t["shop"]?.takeIf { it in SHOP }
        ?: t["leisure"]?.takeIf { it == "fitness_centre" || it == "sports_centre" || it == "park" }
        ?: t["railway"]?.takeIf { it == "station" } ?: t["tourism"]?.takeIf { it == "attraction" || it == "museum" || it == "hotel" }

    /** Creates the map's indexes, if they aren't there yet. */
    fun prepare(db: Database) {
        db.run("CREATE INDEX junction_id IF NOT EXISTS FOR (j:Junction) ON (j.id)")
        db.run("CREATE INDEX address_osm IF NOT EXISTS FOR (a:Address) ON (a.osm)")
        db.run("CREATE INDEX address_street IF NOT EXISTS FOR (a:Address) ON (a.street)")
        db.run("CREATE INDEX poi_osm IF NOT EXISTS FOR (p:Poi) ON (p.osm)")
        db.run("CREATE POINT INDEX junction_at IF NOT EXISTS FOR (j:Junction) ON (j.at)")
        db.run("CREATE POINT INDEX address_at IF NOT EXISTS FOR (a:Address) ON (a.at)")
        db.run("CREATE POINT INDEX poi_at IF NOT EXISTS FOR (p:Poi) ON (p.at)")
    }

    /**
     * Adds what lies within [radiusM] of [centres] in [pbf] to the map in [db].
     *
     * @param region The extract's region, e.g. "West Sussex".
     * @param log Told each step and how long it took.
     * @return What was written.
     */
    fun add(pbf: File, db: Database, centres: List<Centre>, radiusM: Double, region: String, log: (String) -> Unit): Counts {
        require(centres.isNotEmpty()) { "no place to build the map around" }
        val t0 = System.nanoTime()
        fun since() = "%.1f s".format((System.nanoTime() - t0) / 1e9)
        val outer = radiusM + 1500.0 // a margin, so streets leaving the area keep their first stretch
        fun near(lat: Double, lon: Double, r: Double) = centres.any { c ->
            abs(lat - c.lat) * 111_320 <= r && abs(lon - c.lon) * 111_320 * cos(Math.toRadians(c.lat)) <= r && metres(lat, lon, c.lat, c.lon) <= r
        }
        val strings = Strings()

        // ---- Pass 1: the nodes near the points ----
        val ids = OsmPbf.Longs(); val lat = OsmPbf.Ints(); val lon = OsmPbf.Ints(); val inner = OsmPbf.Ints()
        val addresses = ArrayList<Addr>(); val places = ArrayList<Place>()
        OsmPbf.read(pbf, node = { id, la, lo, t ->
            if (near(la, lo, outer)) {
                ids.add(id); lat.add((la * 1e7).roundToInt()); lon.add((lo * 1e7).roundToInt())
                val within = near(la, lo, radiusM); inner.add(if (within) 1 else 0)
                if (within && !t.isEmpty) {
                    val number = t["addr:housenumber"]; val street = t["addr:street"]
                    if (number != null && street != null) addresses += Addr("n$id", number, street, t["addr:postcode"], la, lo)
                    val name = t["name"]
                    if (name != null) kind(t)?.let { places += Place("n$id", name, it, la, lo, t["opening_hours"]) }
                }
            }
        }, way = null)
        val order = sortedById(ids)
        val sortedIds = LongArray(order.size) { ids[order[it]] }
        fun at(id: Long): Int = sortedIds.binarySearch(id).let { if (it >= 0) order[it] else -1 }
        log("nodes read: ${ids.size} near the places (${since()})")

        // ---- Pass 2: the ways that reach them ----
        val hwRefs = OsmPbf.Longs(); val hwStart = OsmPbf.Ints(); val hwId = OsmPbf.Longs()
        val hwName = OsmPbf.Ints(); val hwKind = OsmPbf.Ints(); val hwOneway = OsmPbf.Ints()
        OsmPbf.read(pbf, node = null, way = { id, refs, t ->
            val highway = t["highway"]
            if (highway in ROUTABLE && t["area"] != "yes" && refs.size >= 2 && refs.any { r -> at(r).let { it >= 0 && inner[it] == 1 } }) {
                hwStart.add(hwRefs.size); refs.forEach(hwRefs::add); hwId.add(id)
                hwName.add(strings.of(t["name"] ?: t["ref"])); hwKind.add(strings.of(highway))
                hwOneway.add(if (t["oneway"] == "yes" || t["oneway"] == "1" || t["junction"] == "roundabout") 1 else 0)
            }
            val number = t["addr:housenumber"]; val street = t["addr:street"]; val name = t["name"]
            val k = if (name != null) kind(t) else null
            if ((number != null && street != null) || k != null) {
                var n = 0; var sLat = 0.0; var sLon = 0.0
                for (r in refs) { val i = at(r); if (i >= 0) { n++; sLat += lat[i] / 1e7; sLon += lon[i] / 1e7 } }
                if (n > 0 && near(sLat / n, sLon / n, radiusM)) {
                    if (number != null && street != null) addresses += Addr("w$id", number, street, t["addr:postcode"], sLat / n, sLon / n)
                    if (k != null) places += Place("w$id", name!!, k, sLat / n, sLon / n, t["opening_hours"])
                }
            }
        })
        hwStart.add(hwRefs.size)
        log("ways read: ${hwId.size} streets, ${addresses.size} addresses, ${places.size} places (${since()})")

        // ---- Stretches between junctions: a node two streets share, or a street's end ----
        val sorted = hwRefs.array.copyOf(hwRefs.size).also { it.sort() }
        val junction = OsmPbf.Longs()
        run { var i = 0; while (i < sorted.size) { var j = i; while (j < sorted.size && sorted[j] == sorted[i]) j++; if (j - i >= 2) junction.add(sorted[i]); i = j } }
        for (w in 0 until hwId.size) { junction.add(hwRefs[hwStart[w]]); junction.add(hwRefs[hwStart[w + 1] - 1]) }
        val junctions = unique(junction)
        val streets = ArrayList<Stretch>()
        val ends = OsmPbf.Longs()
        val shape = DoubleArray(2 * 4096)
        for (w in 0 until hwId.size) {
            var from = -1L; var prev = -1L; var n = 0; var length = 0.0
            fun emit(to: Long) {
                if (from != -1L && n >= 2 && to != from) { streets += Stretch(from, to, w, (length * 10).roundToInt() / 10.0, polyline(shape, n)); ends.add(from); ends.add(to) }
            }
            for (j in hwStart[w] until hwStart[w + 1]) {
                val id = hwRefs[j]; val i = at(id)
                if (i < 0) { emit(prev); from = -1L; n = 0; length = 0.0; continue } // beyond the margin
                val la = lat[i] / 1e7; val lo = lon[i] / 1e7
                if (from == -1L) { from = id; n = 0; length = 0.0 } else length += metres(shape[2 * n - 2], shape[2 * n - 1], la, lo)
                if (n < shape.size / 2) { shape[2 * n] = la; shape[2 * n + 1] = lo; n++ }
                prev = id
                if (j > hwStart[w] && id != from && (junctions.binarySearch(id) >= 0 || j == hwStart[w + 1] - 1)) {
                    emit(id); from = id; shape[0] = la; shape[1] = lo; n = 1; length = 0.0
                }
            }
        }
        val written = unique(ends)
        log("streets cut: ${streets.size} stretches between ${written.size} junctions (${since()})")

        // ---- Write, merged on OpenStreetMap's ids ----
        prepare(db)
        batches(written.size) { a, b ->
            db.run("UNWIND \$rows AS r MERGE (j:Junction {id: r.id}) ON CREATE SET j.at = point({latitude: r.lat, longitude: r.lon})",
                mapOf("rows" to (a until b).map { k -> val i = at(written[k]); mapOf("id" to written[k], "lat" to lat[i] / 1e7, "lon" to lon[i] / 1e7) }))
        }
        batches(streets.size) { a, b ->
            db.run("UNWIND \$rows AS r MATCH (a:Junction {id: r.a}) MATCH (b:Junction {id: r.b}) MERGE (a)-[s:STREET {way: r.way}]->(b) " +
                "ON CREATE SET s.name = r.name, s.highway = r.h, s.oneway = r.ow, s.length_m = r.len, s.shape = r.shape",
                mapOf("rows" to streets.subList(a, b).map { x -> mapOf("a" to x.a, "b" to x.b, "name" to strings[hwName[x.way]],
                    "h" to strings[hwKind[x.way]], "ow" to (hwOneway[x.way] == 1), "len" to x.length, "shape" to x.shape, "way" to hwId[x.way]) }))
        }
        log("junctions and streets written (${since()})")
        batches(addresses.size) { a, b ->
            db.run("UNWIND \$rows AS r MERGE (x:Address {osm: r.osm}) ON CREATE SET x.number = r.n, x.street = r.s, x.postcode = r.pc, " +
                "x.at = point({latitude: r.lat, longitude: r.lon})",
                mapOf("rows" to addresses.subList(a, b).map { x -> mapOf("osm" to x.osm, "n" to x.number, "s" to x.street, "pc" to x.postcode, "lat" to x.lat, "lon" to x.lon) }))
        }
        batches(places.size) { a, b ->
            // Hours are set on a place already there too, so an area built again brings them up to date.
            db.run("UNWIND \$rows AS r MERGE (x:Poi {osm: r.osm}) ON CREATE SET x.name = r.name, x.kind = r.kind, x.at = point({latitude: r.lat, longitude: r.lon}) " +
                "SET x.hours = r.hours",
                mapOf("rows" to places.subList(a, b).map { x -> mapOf("osm" to x.osm, "name" to x.name, "kind" to x.kind, "lat" to x.lat, "lon" to x.lon, "hours" to x.hours) }))
        }
        // Last, so an area cut short is built again next time.
        db.run("UNWIND \$rows AS r CREATE (:MapArea {lat: r.lat, lon: r.lon, radius_m: \$radius, region: \$region, built_at: \$at})",
            mapOf("rows" to centres.map { mapOf("lat" to it.lat, "lon" to it.lon) }, "radius" to radiusM, "region" to region,
                "at" to java.time.OffsetDateTime.now().toString()))
        log("addresses and places written (${since()})")
        return Counts(written.size, streets.size, addresses.size, places.size, (System.nanoTime() - t0) / 1e9)
    }

    // Positions of [ids] in id order (an extract lists nodes by id, but this doesn't count on it): id and position packed in one long.
    private fun sortedById(ids: OsmPbf.Longs): IntArray {
        if ((1 until ids.size).all { ids[it - 1] < ids[it] }) return IntArray(ids.size) { it }
        check(ids.size < (1 shl 22)) { "too many nodes near the places: ${ids.size}" }
        val keys = LongArray(ids.size) { (ids[it] shl 22) or it.toLong() }.also { it.sort() }
        return IntArray(keys.size) { (keys[it] and ((1L shl 22) - 1)).toInt() }
    }

    // Kept small while building: an area has tens of thousands of each.
    private class Stretch(val a: Long, val b: Long, val way: Int, val length: Double, val shape: String)
    private class Addr(val osm: String, val number: String, val street: String, val postcode: String?, val lat: Double, val lon: Double)
    private class Place(val osm: String, val name: String, val kind: String, val lat: Double, val lon: Double, val hours: String?)

    private fun batches(size: Int, write: (Int, Int) -> Unit) { var a = 0; while (a < size) { val b = minOf(size, a + 2000); write(a, b); a = b } }

    private fun unique(l: OsmPbf.Longs): LongArray {
        val s = l.array.copyOf(l.size).also { it.sort() }
        var n = 0
        for (i in s.indices) if (i == 0 || s[i] != s[i - 1]) s[n++] = s[i]
        return s.copyOf(n)
    }

    /** Metres between two points on the earth (haversine). */
    fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = Math.toRadians(1.0)
        val dLat = (lat2 - lat1) * r; val dLon = (lon2 - lon1) * r
        val h = sin(dLat / 2).let { it * it } + cos(lat1 * r) * cos(lat2 * r) * sin(dLon / 2).let { it * it }
        return 2 * 6_371_008.8 * asin(sqrt(h))
    }

    /** The first [n] points of [p] (latitude, longitude pairs) as an encoded polyline, 5 decimals. */
    fun polyline(p: DoubleArray, n: Int): String {
        val sb = StringBuilder()
        var pLat = 0; var pLon = 0
        fun put(v: Int) { var x = if (v < 0) (v shl 1).inv() else v shl 1; while (x >= 0x20) { sb.append(((0x20 or (x and 0x1f)) + 63).toChar()); x = x ushr 5 }; sb.append((x + 63).toChar()) }
        for (i in 0 until n) {
            val la = Math.round(p[2 * i] * 1e5).toInt(); val lo = Math.round(p[2 * i + 1] * 1e5).toInt()
            put(la - pLat); put(lo - pLon); pLat = la; pLon = lo
        }
        return sb.toString()
    }

    /** Decodes an encoded polyline ([polyline]) to latitude, longitude pairs. */
    fun decode(shape: String): DoubleArray {
        val out = ArrayList<Double>()
        var i = 0; var lat = 0; var lon = 0
        fun next(): Int { var r = 0; var s = 0; while (true) { val b = shape[i++].code - 63; r = r or ((b and 0x1f) shl s); s += 5; if (b < 0x20) break }; return if (r and 1 != 0) (r shr 1).inv() else r shr 1 }
        while (i < shape.length) { lat += next(); lon += next(); out += lat / 1e5; out += lon / 1e5 }
        return out.toDoubleArray()
    }

    // Street names and kinds, kept once each; -1 is none.
    private class Strings {
        private val index = HashMap<String, Int>(); private val list = ArrayList<String>()
        fun of(s: String?): Int = if (s == null) -1 else index.getOrPut(s) { list += s; list.size - 1 }
        operator fun get(i: Int): String? = if (i < 0) null else list[i]
    }
}
