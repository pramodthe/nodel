package app.nodel.maps

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import app.nodel.core.data.LedgerItem
import app.nodel.core.data.NodelDatabase
import io.github.pramodthe.relatememory.graph.Database
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Nodel's own map of the user's places: OpenStreetMap's streets, addresses and places around them, in a Relate file of
 * its own (`files/maps/my-map.rl`, never memory's), that grows as Nodel learns places.
 *
 * With "Download maps for my places" on ([auto]), each time Nodel is opened on Wi-Fi it looks for a place it knows the
 * coordinates of (saved with "I'm here") that the map doesn't cover yet. It works out the place's region on the phone,
 * from Geofabrik's list of region boundaries (downloaded once), downloads that region's extract, adds about
 * [RADIUS_M] around the places to the map ([StreetGraph]) and deletes the download. Each download asks only for a list
 * or a region (a county), never a place, and is written word for word to What left this phone.
 *
 * Limits: it runs only while Nodel is open (Android cuts a locked phone's network, and ColorOS freezes Nodel); a region
 * can be large (West Sussex, which holds Brighton and Hove in Geofabrik's cut, is 50 MB), so it's Wi-Fi only.
 */
class Maps(private val context: Context, private val db: NodelDatabase) {
    private val lock = Mutex()
    private val dir get() = File(context.filesDir, "maps")
    private val prefs get() = context.getSharedPreferences("maps", Context.MODE_PRIVATE)
    @Volatile private var index: RegionIndex? = null

    /** The user's map; it exists once an area is built. */
    val file get() = File(dir, "my-map.rl")

    /** Whether Nodel downloads maps for the user's places by itself (off until the user turns it on). */
    var auto: Boolean
        get() = prefs.getBoolean("auto", false)
        set(v) { prefs.edit().putBoolean("auto", v).apply() }

    /** An area the map covers. */
    data class Area(val lat: Double, val lon: Double, val radiusM: Double, val region: String)

    /** What the map covers now. Empty if there's no map yet. */
    suspend fun areas(): List<Area> = if (!file.exists()) emptyList() else use { d ->
        d.run("MATCH (a:MapArea) RETURN a.lat AS lat, a.lon AS lon, a.radius_m AS r, a.region AS region").map {
            Area((it["lat"] as Number).toDouble(), (it["lon"] as Number).toDouble(), (it["r"] as Number).toDouble(), it["region"].toString())
        }
    }

    /**
     * Grows the map to cover [places] (name and coordinates) when it's on and the phone is on Wi-Fi; does nothing
     * otherwise, or when every place is covered.
     *
     * @param force True runs it whether or not it's on or on Wi-Fi (the debug hook).
     * @return What it did, for the log, e.g. "added West Sussex around 4 places".
     */
    suspend fun grow(places: List<Pair<String, StreetGraph.Centre>>, force: Boolean = false): String = withContext(Dispatchers.IO) {
        if (!force && !auto) return@withContext "off"
        if (!force && !unmetered()) return@withContext "waiting for Wi-Fi"
        if (!lock.tryLock()) return@withContext "already growing"
        try {
            val covered = if (file.exists()) Database(file.absolutePath).use { d -> readAreas(d) } else emptyList()
            // A place counts as covered well inside an area, so streets around it are there too.
            val todo = places.filter { (_, c) -> covered.none { a -> StreetGraph.metres(c.lat, c.lon, a.lat, a.lon) <= a.radiusM - 2_000 } }
            if (todo.isEmpty()) return@withContext "every place is on the map"
            val regions = regions()
            val byRegion = todo.groupBy { (_, c) -> regions.containing(c.lat, c.lon) }
            val done = mutableListOf<String>()
            for ((region, list) in byRegion) {
                if (region == null) { Log.i(TAG, "no region holds ${list.joinToString { it.first }}"); continue }
                val pbf = File(dir, "${region.id}.osm.pbf")
                fetch(region.pbf, pbf, "map_download", maxBytes = MAX_REGION_BYTES)
                try {
                    val counts = Database(file.absolutePath).use { d ->
                        StreetGraph.add(pbf, d, list.map { it.second }, RADIUS_M, region.name) { Log.i(TAG, "${region.id}: $it") }
                    }
                    Log.i(TAG, "added ${region.name} around ${list.joinToString { it.first }}: $counts, map ${file.length()} bytes")
                    done += "${region.name} around ${list.size} ${if (list.size == 1) "place" else "places"}"
                } finally { pbf.delete() }
            }
            if (done.isEmpty()) "no region found" else "added " + done.joinToString("; ")
        } finally { lock.unlock() }
    }

    /** [grow]s the map to the places saved with "I'm here" (Room's `Place`). */
    suspend fun growToPlaces(force: Boolean = false): String =
        grow(db.places().all().map { it.name to StreetGraph.Centre(it.lat, it.lon) }, force)

    /**
     * Runs [block] on the user's map, opened for this call only.
     *
     * @throws IllegalStateException If there's no map yet.
     */
    suspend fun <T> use(block: (Database) -> T): T = withContext(Dispatchers.IO) {
        check(file.exists()) { "there's no map yet" }
        lock.withLock { Database(file.absolutePath).use(block) }
    }

    /**
     * Where [text] is on the user's map, found on the phone: an address ("Flat 3, 41 Ditchling Rise, Brighton" → that
     * house), else its street, else a named place on the map ("Preston Park Surgery").
     *
     * @return The point and what it is ("the address", "the street", "the place"); null when there's no map or the map
     *   doesn't have it, e.g. a street outside the areas it covers.
     */
    suspend fun locate(text: String): Located? = if (!file.exists()) null else use { d -> locateIn(d, text) }

    private fun locateIn(d: Database, text: String): Located? {
        COORDS.matchEntire(text.trim())?.let { m -> return Located(m.groupValues[1].toDouble(), m.groupValues[2].toDouble(), "the spot") }
        fun point(rows: List<Map<String, Any?>>, how: String) = rows.firstOrNull()?.let { r ->
            val la = (r["lat"] as? Number)?.toDouble(); val lo = (r["lon"] as? Number)?.toDouble()
            if (la == null || lo == null) null else Located(la, lo, how)
        }
        val parts = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        for (part in parts) {
            val m = HOUSE.matchEntire(part) ?: continue
            val (number, street) = m.destructured
            point(d.run("MATCH (a:Address) WHERE a.number = \$n AND toLower(a.street) = toLower(\$s) RETURN a.at.latitude AS lat, a.at.longitude AS lon LIMIT 1",
                mapOf("n" to number, "s" to street)), "the address")?.let { return it }
            point(d.run("MATCH (a:Junction)-[s:STREET]->() WHERE toLower(s.name) = toLower(\$s) RETURN avg(a.at.latitude) AS lat, avg(a.at.longitude) AS lon",
                mapOf("s" to street)), "the street")?.let { return it }
        }
        val name = parts.firstOrNull() ?: return null
        val rows = d.run("MATCH (p:Poi) WHERE toLower(p.name) = toLower(\$n) RETURN p.at.latitude AS lat, p.at.longitude AS lon LIMIT 2", mapOf("n" to name))
        return if (rows.size == 1) point(rows, "the place") else null // two of one name: can't tell which
    }

    /**
     * What the map screen draws: the [wanted] places the map has, and the streets within [radiusM] of the user's home
     * (else the first place, else the first area), in metres from that centre (x east, y south).
     *
     * @return Null when there's no map yet.
     */
    suspend fun view(wanted: List<app.nodel.places.PlaceFinderRules.Wanted>, radiusM: Double = 3_000.0): MapView? = if (!file.exists()) null else use { d ->
        val t0 = System.nanoTime()
        fun ms() = (System.nanoTime() - t0) / 1_000_000
        val pins = wanted.mapNotNull { w -> locateIn(d, w.query)?.let { w to it } }
        Log.i(TAG, "view: ${pins.size} of ${wanted.size} places on the map (${ms()} ms): " + pins.joinToString { "${it.first.label} [${it.first.query} → ${it.second.how}]" })
        val centre = pins.firstOrNull { it.first.kind == "home" }?.second ?: pins.firstOrNull()?.second
            ?: readAreas(d).firstOrNull()?.let { Located(it.lat, it.lon, "the area") } ?: return@use null
        val k = Math.cos(Math.toRadians(centre.lat))
        fun x(lon: Double) = ((lon - centre.lon) * k * 111_320).toFloat()
        fun y(lat: Double) = (-(lat - centre.lat) * 110_574).toFloat()
        // The centre and radius are written into the query, not passed as parameters: with parameters the point index
        // wasn't used and this took 51 s on the phone, against 2.6 s (they are Nodel's own numbers, never the user's text).
        val near = "point.distance(a.at, point({latitude: %.7f, longitude: %.7f})) < %.1f".format(Locale.ROOT, centre.lat, centre.lon, radiusM)
        val lines = d.runRaw("MATCH (a:Junction) WHERE $near MATCH (a)-[s:STREET]->() RETURN s.shape AS shape, s.highway AS h").mapNotNull { r ->
            val pts = StreetGraph.decode(r["shape"]?.toString() ?: return@mapNotNull null)
            MapView.Line(MapView.kindOf(r["h"]?.toString()), FloatArray(pts.size) { i -> if (i % 2 == 0) y(pts[i]) else x(pts[i]) })
        }
        Log.i(TAG, "view: ${lines.size} streets within ${radiusM.toInt()} m (${ms()} ms)")
        MapView(centre.lat, centre.lon, lines, pins.map { (w, at) -> MapView.Pin(w.label, w.kind, w.why, at.how, at.lat, at.lon, x(at.lon), y(at.lat)) })
    }

    /** A point on the map and what it is, e.g. "the address". */
    data class Located(val lat: Double, val lon: Double, val how: String)

    /** Deletes the map and Nodel's copy of the region list; the switch stays as it is. */
    suspend fun delete() = withContext(Dispatchers.IO) { lock.withLock { file.delete(); File(dir, "regions.json").delete(); index = null } }

    /** A line for the screen: what the map covers and its size, or that there's none yet. */
    suspend fun status(): String {
        val areas = runCatching { areas() }.getOrDefault(emptyList())
        if (areas.isEmpty()) return "No map yet."
        val regions = areas.map { it.region }.distinct()
        return "Your map: around ${areas.size} ${if (areas.size == 1) "place" else "places"} in ${regions.joinToString()}, " +
            "${file.length() / 1_000_000} MB. © OpenStreetMap contributors."
    }

    private fun readAreas(d: Database) = runCatching {
        d.run("MATCH (a:MapArea) RETURN a.lat AS lat, a.lon AS lon, a.radius_m AS r, a.region AS region").map {
            Area((it["lat"] as Number).toDouble(), (it["lon"] as Number).toDouble(), (it["r"] as Number).toDouble(), it["region"].toString())
        }
    }.getOrDefault(emptyList())

    // Geofabrik's regions with their boundaries, downloaded once and kept.
    private suspend fun regions(): RegionIndex {
        index?.let { return it }
        val f = File(dir, "regions.json")
        if (!f.exists()) fetch(REGION_LIST, f, "map_regions")
        return RegionIndex.parse(f.readText()).also { index = it }
    }

    private fun unmetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    /**
     * Downloads [url] to [target], resuming a partial download, and writes the request to What left this phone.
     *
     * @param feature The ledger's name for it: "map_download" or "map_regions".
     * @throws IllegalStateException If the server answers with an error, the file is bigger than [maxBytes], or the
     *   download is incomplete.
     */
    private suspend fun fetch(url: String, target: File, feature: String, maxBytes: Long = Long.MAX_VALUE) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val part = File(target.path + ".part")
        var have = part.length()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000; readTimeout = 60_000; instanceFollowRedirects = true
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        var total = -1L
        val result = runCatching {
            total = when (val code = conn.responseCode) {
                200 -> { have = 0; conn.contentLengthLong }
                206 -> conn.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1L
                else -> error("HTTP $code")
            }
            check(total <= maxBytes) { "the map of this region is too big to download: $total bytes" }
            RandomAccessFile(part, "rw").use { out ->
                if (have == 0L) out.setLength(0)
                out.seek(have)
                conn.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16); var last = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); have += n
                        if (have - last > 5_000_000) { last = have; Log.i(TAG, "download: $have of $total bytes") }
                    }
                }
            }
            check(total <= 0 || part.length() == total) { "incomplete download: ${part.length()} of $total bytes" }
            target.delete()
            check(part.renameTo(target)) { "couldn't move the download into place" }
        }
        conn.disconnect()
        db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = feature, consentLevel = "you turned on maps for your places",
            model = "OpenStreetMap, from download.geofabrik.de", payloadText = "GET $url", payloadBytes = url.length,
            responseBytes = (if (total > 0) total else have).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), assertionReportJson = "{}",
            status = if (result.isSuccess) "download" else "failed"))
        result.getOrThrow()
    }

    companion object {
        const val TAG = "NodelMaps"
        /** How far around each place the map reaches. */
        const val RADIUS_M = 10_000.0
        // "50.835664,-0.139504": a point, as saved places are given.
        private val COORDS = Regex("^(-?\\d+(?:\\.\\d+)?),\\s*(-?\\d+(?:\\.\\d+)?)$")
        // "41 Ditchling Rise", "38A Ditchling Rise": a house number and a street.
        private val HOUSE = Regex("^(\\d+[A-Za-z]?)\\s+(\\p{L}[\\p{L}'. -]+)$")
        // Geofabrik's regions with their boundaries (about 3.5 MB).
        private const val REGION_LIST = "https://download.geofabrik.de/index-v1.json"
        // A region bigger than this isn't downloaded by itself (most counties are 20 to 100 MB).
        private const val MAX_REGION_BYTES = 250_000_000L
    }
}

/**
 * What the map screen draws, in metres from a centre ([lat0], [lon0]): x east, y south.
 *
 * @param streets The streets, each a line of y, x pairs (as [StreetGraph] keeps latitude first).
 */
class MapView(val lat0: Double, val lon0: Double, val streets: List<Line>, val pins: List<Pin>) {
    /** One stretch of street; [kind] is [MAJOR], [MINOR] or [PATH]. */
    class Line(val kind: Int, val yx: FloatArray)

    /** A place on the map: what it is ([kind] as in PlaceFinderRules.Wanted), why it's there, and how it was placed. */
    class Pin(val label: String, val kind: String, val why: String, val how: String, val lat: Double, val lon: Double, val x: Float, val y: Float)

    companion object {
        const val MAJOR = 0; const val MINOR = 1; const val PATH = 2
        private val MAJORS = setOf("motorway", "trunk", "primary", "secondary", "motorway_link", "trunk_link", "primary_link", "secondary_link")
        private val PATHS = setOf("footway", "path", "cycleway", "steps", "pedestrian", "track", "bridleway")

        /** Which of the three ways a street is drawn, by OpenStreetMap's `highway` kind. */
        fun kindOf(highway: String?) = when (highway) { in MAJORS -> MAJOR; in PATHS -> PATH; else -> MINOR }
    }
}
