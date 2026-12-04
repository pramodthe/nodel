package app.brain2.health

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MedParserTest {
    private val boots = """
        BOOTS PHARMACY
        North Street, Brighton
        PRESCRIPTION – dispensed 20/11/2026
        Patient: Maya Hart
        Levetiracetam 500 mg tablets
        Quantity: 56
        Take one tablet twice daily
        Repeat medication -next due 18/12/2026
    """.trimIndent()

    @Test fun readsTheBootsPrescription() {
        val m = MedParser.parse(boots).single()
        assertEquals("Levetiracetam", m.name); assertEquals("500 mg", m.strength); assertEquals("tablets", m.form)
        assertEquals("Take one tablet twice daily", m.directions); assertEquals(2.0, m.perDay)
        assertEquals(56, m.quantity); assertEquals(LocalDate.of(2026, 11, 20), m.dispensed)
        assertEquals(LocalDate.of(2026, 12, 18), m.repeatDue)
        assertEquals(LocalDate.of(2026, 12, 18), m.runsOut)   // 56 tablets at 2 a day = 28 days
    }

    @Test fun readsARepeatSlipWithSeveralMedicines() {
        val slip = """
            Preston Park Surgery | Repeat prescription
            Issued: 05/09/2026
            Colecalciferol 1,000 unit capsules | 28 | Take ONE capsule daily
            Ferrous fumarate 210 mg tablets | 56 | Take one tablet twice a day with food
            Sertraline 50 mg tablets | 28 | One to be taken each morning
        """.trimIndent()
        val meds = MedParser.parse(slip).associateBy { it.key }
        assertEquals(setOf("colecalciferol", "ferrousfumarate", "sertraline"), meds.keys)
        assertEquals("1,000 unit", meds["colecalciferol"]!!.strength); assertEquals(28, meds["colecalciferol"]!!.quantity); assertEquals(1.0, meds["colecalciferol"]!!.perDay)
        assertEquals(2.0, meds["ferrousfumarate"]!!.perDay); assertEquals(LocalDate.of(2026, 10, 3), meds["ferrousfumarate"]!!.runsOut)
        assertEquals(1.0, meds["sertraline"]!!.perDay)
    }

    @Test fun countsDosesOrSaysItCant() {
        assertEquals(6.0, MedParser.perDay("Take two capsules three times a day"))
        assertEquals(3.0, MedParser.perDay("Take one tablet every 8 hours"))
        assertEquals(1.0, MedParser.perDay("Take one at night"))
        assertNull(MedParser.perDay("Use as directed"))
    }

    @Test fun notMedicines() {
        assertEquals(0, MedParser.parse("Tesco Express\nMilk 2 litres £1.45\nBread 800 g £1.20").count { it.directions != null })
        assertEquals(0, MedParser.parse("Quantity: 56\nTake one daily").size)
    }
}
