package app.brain2.health

import app.brain2.health.FoodAnalysis
import app.brain2.health.FoodItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodCheckTest {
    private val pizza = FoodAnalysis(dish = "Pepperoni pizza, 2 slices", items = listOf(FoodItem("pepperoni pizza", "2 slices", 210, 600)),
        kcal = 600, kcalLow = 480, kcalHigh = 750, proteinG = 26.0, carbsG = 64.0, fatG = 26.0, confidence = "medium")

    @Test fun aConsistentEstimatePassesUnchanged() {
        val c = FoodCheck.check(pizza)
        assertEquals(600, c.a.kcal); assertEquals(480, c.a.kcalLow); assertEquals(750, c.a.kcalHigh)
        assertEquals("medium", c.a.confidence); assertTrue(c.warnings.isEmpty())
    }

    @Test fun totalIsRecomputedFromItems() {
        val c = FoodCheck.check(pizza.copy(kcal = 900, items = listOf(FoodItem("pizza", "", 210, 600), FoodItem("cola", "330 ml", 330, 140))))
        assertEquals(740, c.a.kcal)
        assertTrue(c.warnings.any { it.contains("items") })
    }

    @Test fun macrosThatDontAddUpLowerConfidence() {
        val c = FoodCheck.check(pizza.copy(proteinG = 5.0, carbsG = 10.0, fatG = 2.0))
        assertEquals("low", c.a.confidence)
        assertTrue(c.warnings.any { it.contains("don't add up") })
    }

    @Test fun rangeAlwaysBracketsTheEstimate() {
        val c = FoodCheck.check(pizza.copy(kcalLow = 0, kcalHigh = 100))
        assertTrue(c.a.kcalLow < 600 && c.a.kcalHigh > 600)
        val wild = FoodCheck.check(pizza.copy(kcalLow = 10, kcalHigh = 5000))
        assertTrue(wild.a.kcalLow >= 240 && wild.a.kcalHigh <= 1500)
    }

    @Test fun absurdValuesAreClamped() {
        val c = FoodCheck.check(pizza.copy(items = listOf(FoodItem("cake", "", 99_999, 99_999)), kcal = 99_999))
        assertEquals(4000, c.a.kcal)
        assertEquals(3000, c.a.items.single().grams)
    }

    @Test fun scalingToTheShareEaten() {
        val half = FoodCheck.scale(FoodCheck.check(pizza).a, 0.5)
        assertEquals(300, half.kcal); assertEquals(13.0, half.proteinG, 0.01); assertEquals(105, half.items.single().grams)
    }

    @Test fun itemsRoundTripAsJson() {
        assertEquals(pizza.items, FoodCheck.items(FoodCheck.itemsJson(pizza.items)))
    }

    @Test fun mealByTimeOfDay() {
        assertEquals("breakfast", FoodCheck.mealAt(8)); assertEquals("lunch", FoodCheck.mealAt(13))
        assertEquals("dinner", FoodCheck.mealAt(19)); assertEquals("snack", FoodCheck.mealAt(16))
    }
}
