package app.brain2.capture

import org.junit.Assert.assertEquals
import org.junit.Test

/** d1's answers about a photo map to the kinds Ask acts on. */
class PhotoKindsTest {
    @Test fun eachAnswerIsAKind() {
        assertEquals(listOf(PhotoSort.Kind.MEAL, PhotoSort.Kind.DOCUMENT, PhotoSort.Kind.OTHER), PhotoKinds.D1_OPTIONS.keys.map(PhotoSort::of))
        assertEquals(PhotoSort.Kind.MEAL, PhotoSort.of("Food"))
    }
}
