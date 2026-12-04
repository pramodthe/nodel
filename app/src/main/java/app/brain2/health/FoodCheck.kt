package app.brain2.health

import app.brain2.health.FoodAnalysis
import app.brain2.health.FoodItem
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The model estimates; code checks (task 54). Totals are recomputed from the items, the kcal range always brackets
 * the estimate, absurd values are clamped, and an estimate whose protein/carbs/fat don't add up to its kcal is
 * marked low-confidence instead of being trusted.
 */
object FoodCheck {
    data class Checked(val a: FoodAnalysis, val warnings: List<String>)

    fun check(raw: FoodAnalysis): Checked {
        val warnings = mutableListOf<String>()
        val items = raw.items.filter { it.name.isNotBlank() }.map {
            it.copy(name = it.name.trim(), grams = it.grams.coerceIn(0, 3000), kcal = it.kcal.coerceIn(0, 4000))
        }
        val itemSum = items.sumOf { it.kcal }
        var kcal = raw.kcal.coerceIn(0, 6000)
        if (items.isNotEmpty() && itemSum > 0 && (kcal == 0 || abs(kcal - itemSum) > 0.15 * itemSum)) {
            if (kcal != 0) warnings += "total didn't match the items; used the items"
            kcal = itemSum
        }
        val p = raw.proteinG.coerceIn(0.0, 400.0); val c = raw.carbsG.coerceIn(0.0, 800.0); val f = raw.fatG.coerceIn(0.0, 400.0)
        var confidence = raw.confidence.trim().lowercase().takeIf { it in setOf("high", "medium", "low") } ?: "medium"
        val macroKcal = 4 * p + 4 * c + 9 * f
        if (kcal > 0 && macroKcal > 0 && abs(macroKcal - kcal) > 0.35 * kcal) {
            warnings += "protein, carbs and fat don't add up to the calories"
            confidence = "low"
        }
        if (kcal == 0 && macroKcal > 0) kcal = macroKcal.roundToInt()
        val spread = when (confidence) { "high" -> 0.15; "low" -> 0.35; else -> 0.25 }
        var low = raw.kcalLow.takeIf { it in 1..kcal } ?: (kcal * (1 - spread)).roundToInt()
        var high = raw.kcalHigh.takeIf { it >= kcal } ?: (kcal * (1 + spread)).roundToInt()
        if (high > kcal * 2.5) high = (kcal * (1 + spread)).roundToInt()
        if (low < kcal * 0.4) low = (kcal * (1 - spread)).roundToInt()
        val dish = raw.dish.trim().ifBlank { items.joinToString(", ") { it.name }.ifBlank { "Meal" } }
        return Checked(raw.copy(dish = dish.take(80), items = items, kcal = kcal, kcalLow = low, kcalHigh = high,
            proteinG = p, carbsG = c, fatG = f, fiberG = raw.fiberG.coerceIn(0.0, 150.0), sugarG = raw.sugarG.coerceIn(0.0, 500.0),
            sodiumMg = raw.sodiumMg.coerceIn(0, 20_000), confidence = confidence, note = raw.note.trim().take(200)), warnings)
    }

    /** Scales a checked analysis to the share actually eaten (½ a pizza…). */
    fun scale(a: FoodAnalysis, portion: Double): FoodAnalysis = if (portion == 1.0) a else a.copy(
        kcal = (a.kcal * portion).roundToInt(), kcalLow = (a.kcalLow * portion).roundToInt(), kcalHigh = (a.kcalHigh * portion).roundToInt(),
        proteinG = a.proteinG * portion, carbsG = a.carbsG * portion, fatG = a.fatG * portion, fiberG = a.fiberG * portion,
        sugarG = a.sugarG * portion, sodiumMg = (a.sodiumMg * portion).roundToInt(),
        items = a.items.map { it.copy(grams = (it.grams * portion).roundToInt(), kcal = (it.kcal * portion).roundToInt()) })

    fun itemsJson(items: List<FoodItem>): String = kotlinx.serialization.json.Json.encodeToString(items)
    fun items(json: String): List<FoodItem> = runCatching { kotlinx.serialization.json.Json.decodeFromString<List<FoodItem>>(json) }.getOrDefault(emptyList())

    /** The meal by time of day, which the user can change. */
    fun mealAt(hour: Int): String = when (hour) { in 4..10 -> "breakfast"; in 11..15 -> "lunch"; in 17..22 -> "dinner"; else -> "snack" }
}
