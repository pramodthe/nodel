package app.nodel.maps

import org.junit.Assert.assertEquals
import org.junit.Test

/** The small pieces of [StreetGraph] and [OsmPbf] a wrong bit would break silently. */
class StreetGraphTest {
    @Test fun `a line is encoded as Google's polyline format`() {
        // Google's own example from the format's documentation.
        val p = doubleArrayOf(38.5, -120.2, 40.7, -120.95, 43.252, -126.453)
        assertEquals("_p~iF~ps|U_ulLnnqC_mqNvxq`@", StreetGraph.polyline(p, 3))
    }

    @Test fun `an encoded line decodes to its points`() {
        val back = StreetGraph.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        org.junit.Assert.assertArrayEquals(doubleArrayOf(38.5, -120.2, 40.7, -120.95, 43.252, -126.453), back, 1e-9)
    }

    @Test fun `metres between two points`() {
        // Brighton Clock Tower to Brighton station, about 560 m apart.
        val m = StreetGraph.metres(50.82404, -0.14256, 50.82898, -0.14104)
        assertEquals(560.0, m, 20.0)
    }

    @Test fun `zigzag numbers decode to signed ones`() {
        assertEquals(0L, OsmPbf.zig(0)); assertEquals(-1L, OsmPbf.zig(1)); assertEquals(1L, OsmPbf.zig(2)); assertEquals(-2L, OsmPbf.zig(3))
    }
}
