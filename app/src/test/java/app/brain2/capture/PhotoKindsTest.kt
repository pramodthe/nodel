package app.brain2.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoKindsTest {
    @Test fun enoughTextMakesADocumentEvenWithFoodInIt() {
        val receipt = "ARGOS  Kettle 1.7L  £24.00  Card ending 1234  Thank you"
        assertEquals("document", PhotoKinds.decide(receipt, listOf("Food" to 0.9f)))
    }

    @Test fun aConfidentFoodLabelMakesAMeal() {
        assertEquals("meal", PhotoKinds.decide("", listOf("Plate" to 0.8f, "Pizza" to 0.82f)))
        assertEquals("meal", PhotoKinds.decide("OK", listOf("food" to 0.7f)))
    }

    @Test fun anUnsureFoodLabelOrNoFoodIsOther() {
        assertEquals("other", PhotoKinds.decide("", listOf("Food" to 0.4f)))
        assertEquals("other", PhotoKinds.decide("", listOf("Dog" to 0.95f, "Grass" to 0.9f)))
        assertEquals("other", PhotoKinds.decide("", emptyList()))
    }

    @Test fun whatPhotoSortReadsMatchesWhatItDecides() {
        listOf("document", "meal", "other").forEach { k ->
            val kind = PhotoSort.of(k)
            assertEquals(k, kind.name.lowercase())
        }
    }
}
