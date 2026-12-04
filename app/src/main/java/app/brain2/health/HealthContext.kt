package app.brain2.health

import app.brain2.core.data.FoodEntry
import app.brain2.core.data.HealthProfile
import app.brain2.core.data.WeightEntry
import app.brain2.health.HealthAnswers.n
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The user's health log as a compact text packet for the phone's model (Qwen) (task 54): profile, goal and target,
 * today's meals and macros, the last 7 days, movement and the weight trend. Every number is computed here, in code,
 * so the model only has to explain them. Health data never goes to the cloud.
 */
object HealthContext {
    fun render(profile: HealthProfile?, week: List<HealthMath.Day>, meals: List<FoodEntry>, weights: List<WeightEntry>, today: LocalDate): String = buildString {
        val p = profile ?: HealthProfile()
        appendLine("PROFILE")
        if (p.heightCm == null && p.weightKg == null && p.birthYear == null) appendLine("- not filled in (no height, weight or age)")
        else {
            appendLine("- " + listOfNotNull(HealthMath.age(p, today)?.let { "$it years old" }, p.sex?.let { if (it == "other") null else it },
                p.heightCm?.let { "${HealthMath.fmt(it)} cm" }, p.weightKg?.let { "${HealthMath.fmt(it)} kg" },
                HealthMath.bmi(p)?.let { "BMI ${"%.1f".format(it)}" }, HealthMath.ACTIVITY_LABEL[p.activity]?.lowercase()).joinToString(", "))
        }
        appendLine("- goal: " + when (p.goal) { "lose" -> "lose ${HealthMath.fmt(p.weeklyRateKg)} kg a week"; "gain" -> "gain ${HealthMath.fmt(p.weeklyRateKg)} kg a week"; else -> "keep weight steady" } +
            (p.targetWeightKg?.let { ", target weight ${HealthMath.fmt(it)} kg" } ?: "") + ", ${n(p.stepGoal)} steps a day")
        HealthMath.target(p, today)?.let { appendLine("- daily calorie target: ${n(it.kcal)} kcal (${it.why})") }
        HealthMath.bmr(p, today)?.let { appendLine("- resting energy: ${n(it)} kcal a day") }

        val d = week.lastOrNull()
        if (d != null) {
            appendLine()
            appendLine("TODAY (${today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.UK)} ${today})")
            val todays = meals.filter { it.day == today.toString() }
            if (todays.isEmpty()) appendLine("- no meals logged yet")
            todays.forEach { m -> appendLine("- ${m.meal}: ${m.title}, ${n(m.kcal)} kcal (protein ${m.proteinG.roundToInt()} g, carbs ${m.carbsG.roundToInt()} g, fat ${m.fatG.roundToInt()} g)") }
            appendLine("- eaten: ${n(d.eaten)} kcal (estimate range ${n(d.eatenLow)}–${n(d.eatenHigh)}); protein ${d.proteinG.roundToInt()} g, carbs ${d.carbsG.roundToInt()} g, fat ${d.fatG.roundToInt()} g, fibre ${d.fiberG.roundToInt()} g")
            d.left?.let { appendLine(if (it >= 0) "- left of target: ${n(it)} kcal" else "- over target by ${n(-it)} kcal") }
            appendLine("- steps: ${n(d.steps)} of ${n(d.stepGoal)}; movement ${n(d.active)} kcal" + (d.burned?.let { "; total burned so far about ${n(it)} kcal" } ?: ""))
        }

        val earlier = week.dropLast(1)
        if (earlier.any { it.eaten > 0 || it.steps > 0 }) {
            appendLine()
            appendLine("LAST 7 DAYS")
            earlier.forEach { w ->
                val ms = meals.filter { it.day == w.day.toString() }
                appendLine("- ${w.day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.UK)} ${w.day}: " +
                    (if (w.eaten > 0) "${n(w.eaten)} kcal (${ms.joinToString("; ") { it.title }})" else "no meals logged") + ", ${n(w.steps)} steps")
            }
            val logged = week.filter { it.eaten > 0 }
            if (logged.isNotEmpty()) appendLine("- average on logged days: ${n(logged.sumOf { it.eaten } / logged.size)} kcal, protein ${(logged.sumOf { it.proteinG } / logged.size).roundToInt()} g")
            appendLine("- average steps: ${n(week.sumOf { it.steps } / week.size)} a day")
        }

        if (weights.isNotEmpty()) {
            appendLine()
            appendLine("WEIGHT")
            weights.take(6).forEach { appendLine("- ${it.day}: ${HealthMath.fmt(it.kg)} kg") }
        }
    }.trim()
}
