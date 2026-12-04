package app.brain2.health

import app.brain2.core.data.FoodEntry
import app.brain2.core.data.HealthProfile
import app.brain2.core.data.WeightEntry
import app.brain2.health.HealthRequest.Period
import app.brain2.health.HealthRequest.What
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Answers to health questions, written from the user's own logs by code (no model, nothing leaves the phone). */
object HealthAnswers {
    fun n(v: Int) = "%,d".format(v)
    private fun g(v: Double) = "${v.roundToInt()} g"
    private fun dayWord(d: LocalDate, today: LocalDate) = when (d) {
        today -> "today"; today.minusDays(1) -> "yesterday"
        else -> "on " + d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.UK)
    }

    fun answer(q: HealthRequest.Query, today: HealthMath.Day, yesterday: HealthMath.Day, week: List<HealthMath.Day>,
               meals: List<FoodEntry>, profile: HealthProfile?, weights: List<WeightEntry>, now: LocalDate = LocalDate.now(),
               withCard: Boolean = false): String {
        val d = if (q.period == Period.YESTERDAY) yesterday else today
        val when_ = dayWord(d.day, now)
        val noProfile = profile?.weightKg == null || profile.heightCm == null || profile.birthYear == null
        return when (q.what) {
            What.CALORIES, What.GOAL -> if (q.period == Period.WEEK) weekCalories(week) else buildString {
                if (d.eaten == 0) append("Nothing logged $when_ yet.")
                else append("You've had about ${n(d.eaten)} kcal $when_ (${n(d.eatenLow)}–${n(d.eatenHigh)}).")
                if (d.target != null) {
                    val left = d.target - d.eaten
                    append(if (left >= 0) " That leaves about ${n(left)} kcal of your ${n(d.target)} target." else " That's about ${n(-left)} kcal over your ${n(d.target)} target.")
                } else if (noProfile) append(" Add your height, weight and age in Health to get a daily target.")
            }
            What.BURNED -> if (q.period == Period.WEEK) "Over the last 7 days you burned about ${n(week.mapNotNull { it.burned }.sum())} kcal in total " +
                "(${n(week.sumOf { it.active })} of it from movement)." else buildString {
                append("You've burned about ${n(d.active)} kcal through movement $when_")
                append(if (d.steps > 0) " (${n(d.steps)} steps)." else ".")
                d.resting?.let { append(" With resting energy (${n(it)} kcal a day), that's about ${n(it + d.active)} kcal.") }
                    ?: append(" Add your height, weight and age in Health to include resting energy.")
            }
            What.STEPS -> if (q.period == Period.WEEK) {
                val hit = week.count { it.steps >= it.stepGoal }
                "${n(week.sumOf { it.steps })} steps in the last 7 days, about ${n(week.sumOf { it.steps } / 7)} a day. You reached your ${n(d.stepGoal)}-step goal on $hit of 7 days."
            } else if (d.steps == 0) "No steps recorded $when_ yet. Connect Health Connect or allow step counting in Health."
            else "${n(d.steps)} steps $when_" + if (d.steps >= d.stepGoal) ", past your ${n(d.stepGoal)} goal." else ", ${n(d.stepGoal - d.steps)} short of your ${n(d.stepGoal)} goal."
            What.PROTEIN -> if (d.eaten == 0) "Nothing logged $when_ yet." else "About ${g(d.proteinG)} of protein $when_" +
                (profile?.weightKg?.let { w -> " (${"%.1f".format(d.proteinG / w)} g per kg of body weight)." } ?: ".")
            // With a card under the answer, the card lists the details: the text says it in one line.
            What.MACROS -> if (d.eaten == 0) "Nothing logged $when_ yet." else if (withCard) "Here's what $when_'s ${n(d.eaten)} kcal was made of." else
                "$when_: protein ${g(d.proteinG)}, carbs ${g(d.carbsG)}, fat ${g(d.fatG)}, fibre ${g(d.fiberG)}, across ${n(d.eaten)} kcal.".replaceFirstChar { it.uppercase() }
            What.MEALS -> {
                val list = meals.filter { it.day == d.day.toString() }
                if (withCard && list.isNotEmpty()) return "About ${n(list.sumOf { it.kcal })} kcal across ${list.size} ${if (list.size == 1) "thing" else "things"} $when_."
                (if (list.isEmpty()) "Nothing logged $when_." else "$when_: " + list.joinToString("; ") { "${it.meal} — ${it.title} (${n(it.kcal)} kcal)" } +
                    ". Total about ${n(list.sumOf { it.kcal })} kcal.").replaceFirstChar { it.uppercase() }
            }
            What.WEIGHT -> {
                val latest = weights.firstOrNull()
                if (latest == null) profile?.weightKg?.let { "Your profile says ${HealthMath.fmt(it)} kg. Log a weight to start tracking it." } ?: "No weight logged yet."
                else buildString {
                    append("${HealthMath.fmt(latest.kg)} kg on ${LocalDate.parse(latest.day).let { dayWord(it, now) }}")
                    val weekAgo = weights.firstOrNull { LocalDate.parse(it.day) <= LocalDate.parse(latest.day).minusDays(6) }
                    if (weekAgo != null) { val diff = latest.kg - weekAgo.kg
                        append(if (abs(diff) < 0.05) ", the same as a week before" else ", ${if (diff < 0) "down" else "up"} ${HealthMath.fmt(Math.round(abs(diff) * 10) / 10.0)} kg on the week before") }
                    profile?.targetWeightKg?.let { t -> append(". Your goal is ${HealthMath.fmt(t)} kg") }
                    append(".")
                }
            }
            What.SUMMARY -> weekCalories(week) + " " + answer(HealthRequest.Query(What.STEPS, Period.WEEK), today, yesterday, week, meals, profile, weights, now)
        }
    }

    private fun weekCalories(week: List<HealthMath.Day>): String {
        val logged = week.filter { it.eaten > 0 }
        if (logged.isEmpty()) return "No meals logged in the last 7 days."
        val avg = logged.sumOf { it.eaten } / logged.size
        val target = logged.firstNotNullOfOrNull { it.target }
        val within = target?.let { t -> logged.count { it.eaten <= t } }
        return "You logged food on ${logged.size} of the last 7 days, about ${n(avg)} kcal a day on those days." +
            (if (target != null) " You stayed within your ${n(target)} target on $within of them." else "")
    }
}
