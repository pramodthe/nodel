package app.nodel.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When long model work waits for the phone to cool ([Heat.waits]): from 42 °C until back to 39.5 °C. */
class HeatTest {
    @Test fun waitsFromHotUntilCool() {
        assertFalse(Heat.waits(41.9, waiting = false))
        assertTrue(Heat.waits(42.0, waiting = false))
        assertTrue(Heat.waits(40.0, waiting = true))    // cooling, not cool yet
        assertFalse(Heat.waits(39.5, waiting = true))
        assertFalse(Heat.waits(41.0, waiting = false))  // warm again, but below hot: goes on
    }
}
