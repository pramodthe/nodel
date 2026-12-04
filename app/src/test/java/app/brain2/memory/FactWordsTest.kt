package app.brain2.memory

import org.junit.Assert.assertEquals
import org.junit.Test

class FactWordsTest {
    @Test fun relationTypesBecomeWords() {
        assertEquals("Anna resides at Lewes", FactWords.plain("Anna RESIDES_AT Lewes"))
        assertEquals("You knows Raj", FactWords.plain("user KNOWS Raj"))
        assertEquals("Anna sibling of you", FactWords.plain("Anna SIBLING_OF user"))
    }

    @Test fun shortCapitalsInNamesAreBrain2() {
        assertEquals("Raj employed by IBM", FactWords.plain("Raj EMPLOYED_BY IBM"))
        assertEquals("You visited USA", FactWords.plain("user VISITED USA"))
    }
}
