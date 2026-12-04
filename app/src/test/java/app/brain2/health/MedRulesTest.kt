package app.brain2.health

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MedRulesTest {
    private val names = listOf("Levetiracetam", "Colecalciferol")

    @Test fun medicineQuestions() {
        assertTrue(MedRules.asks("What medicines am I on?", names))
        assertTrue(MedRules.asks("When is my repeat due?", names))
        assertTrue(MedRules.asks("How many levetiracetam do I have left?", names))
        assertTrue(MedRules.asks("When do my tablets run out?", names))
    }

    @Test fun notMedicineQuestions() {
        assertFalse(MedRules.asks("Can you repeat that?", names))
        assertFalse(MedRules.asks("Remind me to order my Levetiracetam repeat on 11 December", names))
        assertFalse(MedRules.asks("Who is Priya?", names))
    }
}
