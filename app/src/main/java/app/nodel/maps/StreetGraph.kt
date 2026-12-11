package app.nodel.maps

import io.github.pramodthe.relatememory.graph.Database
import java.io.File
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Builds a region's map as a graph in a Relate file of its own (never in memory's file), from an OpenStreetMap extract:
 *
 * - `(:Junction {id, at})`: where streets meet or end; `at` is a Relate point.
 * - `(:Junction)-[:STREET {name, highway, oneway, length_m, shape, way}]->(:Junction)`: one stretch of a street, path or
 *   road between two junctions; `shape` is its line as an encoded polyline (Google's format, 5 decimals), to draw it.
 * - `(:Address {number, street, postcode, at})`: a house number, from a point or a building's middle.
 * - `(:Poi {name, kind, at})`: a named pharmacy, dentist, GP, shop, station… (`kind` is OpenStreetMap's, e.g. "pharmacy").
 * - `(:MapRegion {name, source, built_at, attribution})`: what it was built from; "© OpenStreetMap contributors".
 *
 * Two passes over the extract: the ways first (which nodes the streets use, and where they meet), then the nodes (only
 * those coordinates). Point indexes on every `at`, an index on junction ids and on address streets.
 *
 * Limits: a stretch cut by the region's edge ends there; a building's address is placed at the average of its corners.
 */
object StreetGraph {
    /** What a build made, and how long it took. */
    data class Counts(val junctions: Int, val streets: Int, val addresses: Int, val places: Int, val seconds: Double, val bytes: Long)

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

    /**
     * Builds [out] from [pbf], replacing it only once the new file is complete.
     *
     * @param region The region's name, e.g. "East Sussex".
     * @param source Where the extract came from, e.g. its download address.
     * @param log Told each step and how long it took.
     * @return What was built.
     */
    fun build(pbf: File, out: File, region: String, source: String, log: (String) -> Unit): Counts {
        val t0 = System.nanoTime()
        fun since() = "%.1f s".format((System.nanoTime() - t0) / 1e9)
        val strings = Strings()

        // ---- Pass 1: the ways ----
        val hwRefs = OsmPbf.Longs(); val hwStart = OsmPbf.Ints(); val hwId = OsmPbf.Longs()
        val hwName = OsmPbf.Ints(); val hwKind = OsmPbf.Ints(); val hwOneway = OsmPbf.Ints()
        val arRefs = OsmPbf.Longs(); val arStart = OsmPbf.Ints(); val arPoi = OsmPbf.Ints(); val arA = OsmPbf.Ints(); val arB = OsmPbf.Ints(); val arC = OsmPbf.Ints()
        OsmPbf.read(pbf, node = null, way = { id, nodes, t ->
            val highway = t["highway"]
            if (highway in ROUTABLE && t["area"] != "yes" && nodes.size >= 2) {
                hwStart.add(hwRefs.size); nodes.forEach(hwRefs::add); hwId.add(id)
                hwName.add(strings.of(t["name"] ?: t["ref"])); hwKind.add(strings.of(highway))
                hwOneway.add(if (t["oneway"] == "yes" || t["oneway"] == "1" || t["junction"] == "roundabout") 1 else 0)
            }
            val number = t["addr:housenumber"]; val street = t["addr:street"]
            if (number != null && street != null) {
                arStart.add(arRefs.size); nodes.forEach(arRefs::add); arPoi.add(0)
                arA.add(strings.of(number)); arB.add(strings.of(street)); arC.add(strings.of(t["addr:postcode"]))
            }
            val name = t["name"]; val k = if (name != null) kind(t) else null
            if (k != null) { arStart.add(arRefs.size); nodes.forEach(arRefs::add); arPoi.add(1); arA.add(strings.of(name)); arB.add(strings.of(k)); arC.add(-1) }
        })
        hwStart.add(hwRefs.size); arStart.add(arRefs.size)
        log("ways read: ${hwId.size} streets, ${arPoi.size} buildings and places (${since()})")

        // Junctions: a node two streets share, or a street's end.
        val sorted = hwRefs.array.copyOf(hwRefs.size).also { it.sort() }
        val junction = OsmPbf.Longs()
        run { var i = 0; while (i < sorted.size) { var j = i; while (j < sorted.size && sorted[j] == sorted[i]) j++; if (j - i >= 2) junction.add(sorted[i]); i = j } }
        for (w in 0 until hwId.size) { junction.add(hwRefs[hwStart[w]]); junction.add(hwRefs[hwStart[w + 1] - 1]) }
        val junctions = unique(junction)
        val need = unique(OsmPbf.Longs().also { l -> for (i in 0 until hwRefs.size) l.add(hwRefs[i]); for (i in 0 until arRefs.size) l.add(arRefs[i]) })
        val lat = IntArray(need.size) { Int.MIN_VALUE }; val lon = IntArray(need.size)

        // ---- Pass 2: the nodes ----
        val addresses = ArrayList<Addr>(); val places = ArrayList<Place>()
        OsmPbf.read(pbf, node = { id, la, lo, t ->
            val i = need.binarySearch(id)
            if (i >= 0) { lat[i] = (la * 1e7).roundToInt(); lon[i] = (lo * 1e7).roundToInt() }
            if (!t.isEmpty) {
                val number = t["addr:housenumber"]; val street = t["addr:street"]
                if (number != null && street != null) addresses += Addr(number, street, t["addr:postcode"], la, lo)
                val name = t["name"]
                if (name != null) kind(t)?.let { places += Place(name, it, la, lo) }
            }
        }, way = null)
        fun at(id: Long): Int = need.binarySearch(id).let { if (it >= 0 && lat[it] != Int.MIN_VALUE) it else -1 }
        // A building's address or place at the average of its corners.
        for (w in 0 until arPoi.size) {
            var n = 0; var sLat = 0.0; var sLon = 0.0
            for (j in arStart[w] until arStart[w + 1]) { val i = at(arRefs[j]); if (i >= 0) { n++; sLat += lat[i] / 1e7; sLon += lon[i] / 1e7 } }
            if (n == 0) continue
            if (arPoi[w] == 0) addresses += Addr(strings[arA[w]]!!, strings[arB[w]]!!, strings[arC[w]], sLat / n, sLon / n)
            else places += Place(strings[arA[w]]!!, strings[arB[w]]!!, sLat / n, sLon / n)
        }
        log("nodes read: ${addresses.size} addresses, ${places.size} places (${since()})")

        // ---- Stretches between junctions ----
        val streets = ArrayList<Stretch>()
        val ends = OsmPbf.Longs()
        val shape = DoubleArray(2 * 4096)
        for (w in 0 until hwId.size) {
            var from = -1L; var prev = -1L; var n = 0; var length = 0.0
            fun emit(to: Long) {
                if (from != -1L && n >= 2 && to != from) {
                    streets += Stretch(from, to, w, (length * 10).roundToInt() / 10.0, polyline(shape, n))
                    ends.add(from); ends.add(to)
                }
            }
            for (j in hwStart[w] until hwStart[w + 1]) {
                val id = hwRefs[j]; val i = at(id)
                if (i < 0) { emit(prev); from = -1L; n = 0; length = 0.0; continue } // cut by the region's edge
                val la = lat[i] / 1e7; val lo = lon[i] / 1e7
                if (from == -1L) { from = id; n = 0; length = 0.0 } else length += metres(shape[2 * n - 2], shape[2 * n - 1], la, lo)
                if (n < shape.size / 2) { shape[2 * n] = la; shape[2 * n + 1] = lo; n++ }
                prev = id
                if (j > hwStart[w] && id != from && (junctions.binarySearch(id) >= 0 || j == hwStart[w + 1] - 1)) {
                    emit(id); from = id; n = 0; length = 0.0
                    shape[0] = la; shape[1] = lo; n = 1
                }
            }
        }
        val written = unique(ends)
        log("streets cut: ${streets.size} stretches between ${written.size} junctions (${since()})")

        // ---- Write the Relate file ----
        val building = File(out.path.removeSuffix(".rl") + ".building.rl")
        building.delete()
        out.parentFile?.mkdirs()
        Database(building.absolutePath).use { db ->
            db.run("CREATE INDEX junction_id FOR (j:Junction) ON (j.id)")
            batches(written.size) { a, b ->
                db.run("UNWIND \$rows AS r CREATE (:Junction {id: r.id, at: point({latitude: r.lat, longitude: r.lon})})",
                    mapOf("rows" to (a until b).map { k -> val i = at(written[k]); mapOf("id" to written[k], "lat" to lat[i] / 1e7, "lon" to lon[i] / 1e7) }))
            }
            log("junctions written (${since()})")
            batches(streets.size) { a, b ->
                db.run("UNWIND \$rows AS r MATCH (a:Junction {id: r.a}) MATCH (b:Junction {id: r.b}) " +
                    "CREATE (a)-[:STREET {name: r.name, highway: r.h, oneway: r.ow, length_m: r.len, shape: r.shape, way: r.way}]->(b)",
                    mapOf("rows" to streets.subList(a, b).map { x -> mapOf("a" to x.a, "b" to x.b, "name" to strings[hwName[x.way]],
                        "h" to strings[hwKind[x.way]], "ow" to (hwOneway[x.way] == 1), "len" to x.length, "shape" to x.shape, "way" to hwId[x.way]) }))
            }
            log("streets written (${since()})")
            batches(addresses.size) { a, b ->
                db.run("UNWIND \$rows AS r CREATE (:Address {number: r.n, street: r.s, postcode: r.pc, at: point({latitude: r.lat, longitude: r.lon})})",
                    mapOf("rows" to addresses.subList(a, b).map { x -> mapOf("n" to x.number, "s" to x.street, "pc" to x.postcode, "lat" to x.lat, "lon" to x.lon) }))
            }
            batches(places.size) { a, b ->
                db.run("UNWIND \$rows AS r CREATE (:Poi {name: r.name, kind: r.kind, at: point({latitude: r.lat, longitude: r.lon})})",
                    mapOf("rows" to places.subList(a, b).map { x -> mapOf("name" to x.name, "kind" to x.kind, "lat" to x.lat, "lon" to x.lon) }))
            }
            db.run("CREATE POINT INDEX junction_at FOR (j:Junction) ON (j.at)")
            db.run("CREATE POINT INDEX address_at FOR (a:Address) ON (a.at)")
            db.run("CREATE INDEX address_street FOR (a:Address) ON (a.street)")
            db.run("CREATE POINT INDEX poi_at FOR (p:Poi) ON (p.at)")
            db.run("CREATE (:MapRegion {name: \$name, source: \$source, built_at: \$at, attribution: '© OpenStreetMap contributors'})",
                mapOf("name" to region, "source" to source, "at" to java.time.OffsetDateTime.now().toString()))
            log("addresses, places and indexes written (${since()})")
        }
        check(!out.exists() || out.delete()) { "couldn't replace ${out.name}" }
        check(building.renameTo(out)) { "couldn't move the map into place" }
        return Counts(written.size, streets.size, addresses.size, places.size, (System.nanoTime() - t0) / 1e9, out.length())
    }

    // Kept small while building: a county has hundreds of thousands of each.
    private class Stretch(val a: Long, val b: Long, val way: Int, val length: Double, val shape: String)
    private class Addr(val number: String, val street: String, val postcode: String?, val lat: Double, val lon: Double)
    private class Place(val name: String, val kind: String, val lat: Double, val lon: Double)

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

    // Street names and kinds, kept once each; -1 is none.
    private class Strings {
        private val index = HashMap<String, Int>(); private val list = ArrayList<String>()
        fun of(s: String?): Int = if (s == null) -1 else index.getOrPut(s) { list += s; list.size - 1 }
        operator fun get(i: Int): String? = if (i < 0) null else list[i]
    }
}
