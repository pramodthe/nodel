package app.brain2.health

import app.brain2.core.data.ActivityDay
import app.brain2.core.data.FoodEntry
import app.brain2.core.data.HealthProfile
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Energy arithmetic, done in code on the phone (never by a model): resting energy (Mifflin-St Jeor), the daily
 * calorie target from the profile and goal, calories burned from steps when there's no measured figure, and BMI.
 */
object HealthMath {
    /** kcal in one kg of body weight change (the common planning figure). */
    const val KCAL_PER_KG = 7700.0
    /** Never suggest eating less than this, whatever the goal. */
    fun floor(sex: String?) = if (sex == "male") 1500 else 1200

    val ACTIVITY_FACTOR = mapOf("sedentary" to 1.2, "light" to 1.375, "moderate" to 1.55, "active" to 1.725, "very_active" to 1.9)
    val ACTIVITY_LABEL = mapOf("sedentary" to "Mostly sitting", "light" to "Lightly active", "moderate" to "Moderately active",
        "active" to "Active", "very_active" to "Very active")

    fun age(p: HealthProfile, today: LocalDate = LocalDate.now()): Int? = p.birthYear?.let { today.year - it }?.takeIf { it in 10..110 }

    /** What the profile still needs before a calorie target can be worked out ("age", "height"…). */
    fun missing(p: HealthProfile?): List<String> = listOfNotNull(
        "height".takeIf { p?.heightCm == null }, "weight".takeIf { p?.weightKg == null }, "age".takeIf { p?.birthYear == null })

    /** "Add your age for a daily target" (or null when nothing is missing). */
    fun missingHint(p: HealthProfile?): String? = missing(p).takeIf { it.isNotEmpty() }?.let { m ->
        "Add your " + (if (m.size == 1) m[0] else m.dropLast(1).joinToString(", ") + " and " + m.last()) + " for a daily target" }

    /** Resting energy per day (Mifflin-St Jeor). Null until height, weight and age are known. */
    fun bmr(p: HealthProfile, today: LocalDate = LocalDate.now()): Int? {
        val w = p.weightKg ?: return null; val h = p.heightCm ?: return null; val a = age(p, today) ?: return null
        val s = when (p.sex) { "male" -> 5.0; "female" -> -161.0; else -> -78.0 }
        return (10 * w + 6.25 * h - 5 * a + s).roundToInt()
    }

    /** Energy used per day at the user's usual activity level. */
    fun tdee(p: HealthProfile, today: LocalDate = LocalDate.now()): Int? =
        bmr(p, today)?.let { (it * (ACTIVITY_FACTOR[p.activity] ?: 1.375)).roundToInt() }

    data class Target(val kcal: Int, val why: String, val clamped: Boolean)

    /** The daily calorie target: the user's own number, or usual use ± the weekly rate, never below a safe floor. */
    fun target(p: HealthProfile, today: LocalDate = LocalDate.now()): Target? {
        p.calorieTarget?.let { return Target(it, "Your own target", false) }
        val t = tdee(p, today) ?: return null
        val daily = (KCAL_PER_KG * p.weeklyRateKg / 7).roundToInt()
        val raw = when (p.goal) { "lose" -> t - daily; "gain" -> t + daily; else -> t }
        val floor = floor(p.sex)
        val kcal = maxOf(raw, floor)
        fun k(v: Int) = "%,d".format(java.util.Locale.UK, v)
        val why = when (p.goal) {
            "lose" -> "About ${k(t)} kcal a day keeps your weight steady; ${k(daily)} less loses about ${fmt(p.weeklyRateKg)} kg a week"
            "gain" -> "About ${k(t)} kcal a day keeps your weight steady; ${k(daily)} more gains about ${fmt(p.weeklyRateKg)} kg a week"
            else -> "That's about what keeps your weight steady"
        }
        return Target(kcal, if (raw < floor) "$why. Brain2 doesn't suggest less than ${k(floor)} kcal a day." else why, raw < floor)
    }

    /** kcal burned by walking, when nothing measured it: about 0.0005 kcal per step per kg (≈ 350 kcal for 10,000 steps at 70 kg). */
    fun stepsKcal(steps: Int, weightKg: Double?): Int = (steps * (weightKg ?: 70.0) * 0.0005).roundToInt()

    /** Calories burned by movement today: measured active calories when Health Connect has them, else from steps. */
    fun activeKcal(a: ActivityDay?, weightKg: Double?): Int = a?.activeKcal ?: stepsKcal(a?.steps ?: 0, weightKg)

    data class Day(
        val day: LocalDate, val eaten: Int, val eatenLow: Int, val eatenHigh: Int,
        val proteinG: Double, val carbsG: Double, val fatG: Double, val fiberG: Double,
        val target: Int?, val resting: Int?, val active: Int, val steps: Int, val stepGoal: Int,
    ) {
        /** Resting energy (whole day) + movement. */
        val burned get() = resting?.let { it + active }
        val left get() = target?.let { it - eaten }
    }

    fun day(day: LocalDate, p: HealthProfile?, food: List<FoodEntry>, activity: ActivityDay?): Day {
        val prof = p ?: HealthProfile()
        return Day(day, food.sumOf { it.kcal }, food.sumOf { it.kcalLow }, food.sumOf { it.kcalHigh },
            food.sumOf { it.proteinG }, food.sumOf { it.carbsG }, food.sumOf { it.fatG }, food.sumOf { it.fiberG },
            target(prof, day)?.kcal, bmr(prof, day), activeKcal(activity, prof.weightKg), activity?.steps ?: 0, prof.stepGoal)
    }

    fun bmi(p: HealthProfile): Double? {
        val w = p.weightKg ?: return null; val h = p.heightCm?.takeIf { it > 50 } ?: return null
        return w / ((h / 100) * (h / 100))
    }

    fun fmt(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else "%.2f".format(d).trimEnd('0').trimEnd('.')
}
