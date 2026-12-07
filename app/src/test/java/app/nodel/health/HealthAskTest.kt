package app.nodel.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealthAskTest {
    private val tests = listOf("Thyroid Stimulating Hormone (TSH)", "Free T4", "Vitamin D, 25-Hydroxy", "Total Cholesterol", "LDL Cholesterol",
        "HDL Cholesterol", "Ferritin", "Potassium", "HbA1c")
    private val medicines = listOf("Levetiracetam", "Colecalciferol", "Ferrous fumarate")
    private val places = listOf("Boots Pharmacy", "Preston Park Surgery", "Sussex Pathology", "Brighton Health Diagnostics")
    private fun args(q: String) = HealthAsk.args(q.lowercase(), tests, medicines, places)

    @Test fun aQuestionNamesATestAndATimeFromTheGraph() {
        assertEquals(HealthAsk.Args("Ferritin", null, null, 6, null), args("What was my ferritin in June?"))
        assertEquals(HealthAsk.Args("Thyroid Stimulating Hormone (TSH)", null, null, null, 2025), args("What was my TSH in 2025?"))
        assertEquals("Potassium", args("What was my potassium in November?").test)
        assertEquals(11, args("What was my potassium in November?").month)
        // Said alone, "cholesterol" is the total; "LDL cholesterol" is LDL.
        assertEquals("Total Cholesterol", args("Has my cholesterol gone up?").test)
        assertEquals("LDL Cholesterol", args("What's my LDL cholesterol?").test)
        assertEquals("Vitamin D, 25-Hydroxy", args("Is my vitamin D getting better or worse?").test)
    }

    @Test fun aQuestionNamesAMedicineOrAPlace() {
        assertEquals("Levetiracetam", args("Which pharmacy dispensed my levetiracetam?").medicine)
        assertEquals("Colecalciferol", args("Where were my colecalciferol and iron tablets prescribed?").medicine)
        assertEquals("Preston Park Surgery", args("Which of my medicines came from Preston Park Surgery?").place)
        assertEquals("Preston Park Surgery", args("What did I get from Preston Park?").place)
    }

    @Test fun mayIsAMonthOnlyAsOne() {
        assertNull(args("May I ask what my TSH is?").month)
        assertEquals(5, args("What was my TSH in May?").month)
        assertEquals(9, args("What did my September blood test show?").month)
    }

    @Test fun anEverydayWordIsNotATestName() {
        // "Total" is no short name for "Total Cholesterol": "how much have I invoiced in total?" isn't a blood test question.
        assertNull(args("How much have I invoiced Halcyon in total?").test)
        assertEquals("Total Cholesterol", args("What's my total cholesterol?").test)
    }

    @Test fun aTestHasAShortName() {
        assertEquals("TSH", HealthAsk.short("Thyroid Stimulating Hormone (TSH)"))
        assertEquals("Vitamin D", HealthAsk.short("Vitamin D, 25-Hydroxy"))
        assertEquals("Ferritin", HealthAsk.short("Ferritin"))
    }
}
