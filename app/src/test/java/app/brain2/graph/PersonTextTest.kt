package app.brain2.graph

import org.junit.Assert.assertEquals
import org.junit.Test

class PersonTextTest {
    @Test fun theDiscSkipsTitles() {
        assertEquals("O", PersonText.initial("Dr. Okafor"))
        assertEquals("P", PersonText.initial("Priya"))
        assertEquals("R", PersonText.initial("Auntie Rosa"))
        assertEquals("D", PersonText.initial("Dr"))
    }
}
