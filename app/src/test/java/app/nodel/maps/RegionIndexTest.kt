package app.nodel.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which region holds a place ([RegionIndex]), worked out on the phone from the regions' boundaries. */
class RegionIndexTest {
    // A big square with a small square cut out of it, and a smaller region inside the big one: GeoJSON's shape.
    private val json = """{"features": [
      {"properties": {"id": "big", "name": "Big", "urls": {"pbf": "https://x/big.osm.pbf"}},
       "geometry": {"type": "Polygon", "coordinates": [[[0,0],[10,0],[10,10],[0,10],[0,0]], [[8,8],[9,8],[9,9],[8,9],[8,8]]]}},
      {"properties": {"id": "small", "name": "Small", "urls": {"pbf": "https://x/small.osm.pbf"}},
       "geometry": {"type": "MultiPolygon", "coordinates": [[[[1,1],[3,1],[3,3],[1,3],[1,1]]]]}},
      {"properties": {"id": "nofile", "name": "No file", "urls": {}},
       "geometry": {"type": "Polygon", "coordinates": [[[0,0],[1,0],[1,1],[0,1],[0,0]]]}}
    ]}"""
    private val index = RegionIndex.parse(json)

    @Test fun `an extract's address names its country`() {
        assertEquals("UK", RegionIndex.country("https://download.geofabrik.de/europe/united-kingdom/england/west-sussex-latest.osm.pbf"))
        assertEquals("USA", RegionIndex.country("https://download.geofabrik.de/north-america/us/california-latest.osm.pbf"))
        assertEquals("New Zealand", RegionIndex.country("https://download.geofabrik.de/australia-oceania/new-zealand-latest.osm.pbf"))
        assertNull(RegionIndex.country("https://download.geofabrik.de/europe-latest.osm.pbf"))
        assertNull(RegionIndex.country("https://example.com/x.osm.pbf"))
    }

    @Test fun `the smallest region holding a place is chosen`() {
        assertEquals("small", index.containing(lat = 2.0, lon = 2.0)?.id)
        assertEquals("big", index.containing(lat = 5.0, lon = 5.0)?.id)
    }

    @Test fun `a hole and the outside hold nothing, and a region without an extract is left out`() {
        assertNull(index.containing(lat = 8.5, lon = 8.5))
        assertNull(index.containing(lat = 20.0, lon = 20.0))
        assertEquals(2, index.regions.size)
    }
}
