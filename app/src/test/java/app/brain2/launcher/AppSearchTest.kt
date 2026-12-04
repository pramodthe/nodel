package app.brain2.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class AppSearchTest {
    private val apps = listOf("Calendar", "Camera", "Chrome", "Google Maps", "Maps.me", "Messages", "Photos", "Play Store", "YouTube", "YouTube Music", "Brain2")
    private fun s(q: String) = Apps.search(apps, q) { it }

    @Test fun namesStartingWithTheWordsComeFirst() {
        assertEquals(listOf("Camera", "Calendar").sorted(), s("ca").sorted())
        assertEquals("Maps.me", s("ma").first())
        assertEquals(listOf("Maps.me", "Google Maps"), s("maps"))
        assertEquals(listOf("YouTube", "YouTube Music"), s("you"))
        assertEquals(listOf("YouTube Music"), s("mus"))
    }

    @Test fun nothingTypedNothingShown() {
        assertEquals(emptyList<String>(), s("  "))
        assertEquals(emptyList<String>(), s("zzz"))
    }
}
