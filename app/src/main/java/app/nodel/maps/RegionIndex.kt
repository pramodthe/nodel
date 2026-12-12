package app.nodel.maps

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Geofabrik's regions with their boundaries (`index-v1.json`, about 3.5 MB, downloaded once), so the phone works out
 * by itself which region a place is in: no place is sent anywhere to find its region.
 */
class RegionIndex(val regions: List<Region>) {
    /**
     * One region, e.g. West Sussex (which, in Geofabrik's cut, holds Brighton and Hove).
     *
     * @param pbf Its extract's address.
     * @param polygons Each polygon's rings, outer first then holes, as longitude, latitude pairs.
     */
    class Region(val id: String, val name: String, val pbf: String, val polygons: List<List<DoubleArray>>) {
        private val box = polygons.flatMap { it.take(1) }.let { outer ->
            doubleArrayOf(outer.minOf { r -> r.lonMin() }, outer.minOf { r -> r.latMin() }, outer.maxOf { r -> r.lonMax() }, outer.maxOf { r -> r.latMax() })
        }

        /** How big its bounding box is, in square degrees; the smallest region holding a place is the one to download. */
        val area get() = (box[2] - box[0]) * (box[3] - box[1])

        /** Returns whether ([lat], [lon]) is inside it: inside an outer ring and outside that polygon's holes. */
        fun contains(lat: Double, lon: Double): Boolean {
            if (lon < box[0] || lon > box[2] || lat < box[1] || lat > box[3]) return false
            return polygons.any { rings -> rings.isNotEmpty() && inside(rings[0], lat, lon) && rings.drop(1).none { inside(it, lat, lon) } }
        }
    }

    /** Returns the smallest region holding ([lat], [lon]) that has an extract; null if none does. */
    fun containing(lat: Double, lon: Double): Region? = regions.filter { it.contains(lat, lon) }.minByOrNull { it.area }

    companion object {
        /**
         * The country of one of Geofabrik's extracts, from its address, written as a search would name it.
         *
         * @param pbf E.g. "https://download.geofabrik.de/europe/united-kingdom/england/west-sussex-latest.osm.pbf".
         * @return E.g. "UK"; "USA" for "north-america/us/…", "New Zealand" for ".../new-zealand-latest.osm.pbf"; null for
         *     a continent's own extract or an address of another shape.
         */
        fun country(pbf: String): String? {
            val parts = pbf.substringAfter("geofabrik.de/", "").split('/').filter { it.isNotEmpty() }
            if (parts.size < 2) return null
            val slug = parts[1].removeSuffix(".osm.pbf").removeSuffix("-latest")
            return when (slug) {
                "united-kingdom", "great-britain" -> "UK"
                "us" -> "USA"
                "ireland-and-northern-ireland" -> "Ireland"
                else -> slug.split('-').joinToString(" ") { w -> if (w == "and") w else w.replaceFirstChar(Char::uppercase) }
            }
        }

        /** Reads Geofabrik's `index-v1.json`. Regions without an extract or a boundary are left out. */
        fun parse(json: String): RegionIndex = RegionIndex(Json.parseToJsonElement(json).jsonObject["features"]!!.jsonArray.mapNotNull { f ->
            val p = f.jsonObject["properties"]?.jsonObject ?: return@mapNotNull null
            val pbf = p["urls"]?.jsonObject?.get("pbf")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val g = f.jsonObject["geometry"]?.jsonObject ?: return@mapNotNull null
            val coords = g["coordinates"]?.jsonArray ?: return@mapNotNull null
            val polygons = when (g["type"]?.jsonPrimitive?.contentOrNull) {
                "Polygon" -> listOf(rings(coords))
                "MultiPolygon" -> coords.map { rings(it.jsonArray) }
                else -> return@mapNotNull null
            }
            Region(p["id"]!!.jsonPrimitive.content, p["name"]?.jsonPrimitive?.contentOrNull ?: p["id"]!!.jsonPrimitive.content, pbf, polygons)
        })

        private fun rings(polygon: JsonArray): List<DoubleArray> = polygon.map { ring ->
            val pts = ring.jsonArray
            DoubleArray(2 * pts.size).also { a -> pts.forEachIndexed { i, pt -> val xy = pt.jsonArray; a[2 * i] = xy[0].jsonPrimitive.double; a[2 * i + 1] = xy[1].jsonPrimitive.double } }
        }

        // Ray casting over one ring of longitude, latitude pairs.
        internal fun inside(r: DoubleArray, lat: Double, lon: Double): Boolean {
            var c = false; val n = r.size / 2; var j = n - 1
            for (i in 0 until n) {
                val xi = r[2 * i]; val yi = r[2 * i + 1]; val xj = r[2 * j]; val yj = r[2 * j + 1]
                if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) c = !c
                j = i
            }
            return c
        }

        private fun DoubleArray.lonMin() = (indices step 2).minOf { this[it] }
        private fun DoubleArray.lonMax() = (indices step 2).maxOf { this[it] }
        private fun DoubleArray.latMin() = (1 until size step 2).minOf { this[it] }
        private fun DoubleArray.latMax() = (1 until size step 2).maxOf { this[it] }
    }
}
