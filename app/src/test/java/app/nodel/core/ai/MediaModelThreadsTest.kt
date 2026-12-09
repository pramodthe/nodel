package app.nodel.core.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/** The CPU threads Omni's and VL's engine runs: two cores left free (bench/results/live/live-threads.md). */
class MediaModelThreadsTest {
    @Test fun twoCoresAreLeftFree() {
        assertEquals(6, MediaModel.speechThreads(8))
        assertEquals(2, MediaModel.speechThreads(4))
        assertEquals(2, MediaModel.speechThreads(2))
    }
}
