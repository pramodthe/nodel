package app.nodel

import app.nodel.core.data.FoodEntry
import app.nodel.core.data.HealthProfile
import app.nodel.core.data.WeightEntry
import app.nodel.health.ActivitySource
import java.time.LocalDate
import java.time.ZoneId

/**
 * Debug builds only: today's Health for Maya, the demo persona, so the Health page and Home's health card aren't empty
 * in a demo (`--ez health_demo true`; `false` takes it all away again).
 *
 * Adds three of today's meals, five weekly weights and a week of steps, all marked [ActivitySource.DEMO], and her
 * profile when none is set (born 14 March 1974, as her lab reports say). The steps are a stand-in
 * ([ActivitySource.debugDays]): while set, Health Connect and the step counter aren't read, so the phone owner's own
 * steps never show.
 */
object DemoHealth {
    // Steps, active kcal and exercise minutes, today first.
    private const val WEEK = "6420,255,20;9105,365,35;7340,295,25;11280,450,50;5890,235,15;8760,350,30;10120,405,40"
    private val PROFILE = HealthProfile(heightCm = 166.0, weightKg = 67.4, birthYear = 1974, sex = "female", activity = "light",
        goal = "maintain", stepGoal = 8000)
    private val PREFS = "demo_health"

    /** Fills today's Health for Maya; returns what it added, for the log. */
    suspend fun fill(graph: AppGraph): String {
        val db = graph.db.health()
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val added = mutableListOf<String>()
        val p = db.profile()
        if (p == null || p.heightCm == null && p.weightKg == null && p.birthYear == null) {
            db.saveProfile(PROFILE.copy(updatedAt = System.currentTimeMillis()))
            graph.context.getSharedPreferences(PREFS, 0).edit().putBoolean("profile", true).apply()
            added += "profile"
        }
        if (db.foodOn(today.toString()).none { it.source == ActivitySource.DEMO }) {
            fun meal(h: Int, m: Int, meal: String, title: String, kcal: Int, p: Double, c: Double, f: Double, fibre: Double, sugar: Double, salt: Int) =
                FoodEntry(at = today.atTime(h, m).atZone(zone).toInstant().toEpochMilli(), day = today.toString(), meal = meal, title = title,
                    kcal = kcal, kcalLow = (kcal * 0.88).toInt(), kcalHigh = (kcal * 1.12).toInt(), proteinG = p, carbsG = c, fatG = f,
                    fiberG = fibre, sugarG = sugar, sodiumMg = salt, source = ActivitySource.DEMO, model = "Maya's demo", confidence = "high")
            db.insertFood(meal(8, 10, "breakfast", "Porridge with blueberries and honey", 340, 11.0, 58.0, 7.0, 6.0, 18.0, 90))
            db.insertFood(meal(12, 45, "lunch", "Falafel wrap with hummus and salad", 560, 18.0, 68.0, 22.0, 9.0, 7.0, 820))
            db.insertFood(meal(16, 0, "snack", "Flat white and an apple", 190, 8.0, 28.0, 6.0, 4.0, 24.0, 90))
            added += "3 meals"
        }
        if (db.weights().none { it.source == ActivitySource.DEMO }) {
            listOf(28 to 68.4, 21 to 68.1, 14 to 67.9, 7 to 67.6, 0 to 67.4).forEach { (back, kg) ->
                val d = today.minusDays(back.toLong())
                db.insertWeight(WeightEntry(day = d.toString(), kg = kg, source = ActivitySource.DEMO, at = d.atTime(7, 30).atZone(zone).toInstant().toEpochMilli()))
            }
            added += "5 weights"
        }
        val activity = graph.health.activity
        activity.debugDays = WEEK
        (0..6).forEach { activity.refresh(today.minusDays(it.toLong())) }
        added += "a week of steps (stand-in)"
        return added.joinToString(", ")
    }

    /** Takes away everything [fill] added, and the steps stand-in; the profile only if [fill] set it. */
    suspend fun clear(graph: AppGraph): String {
        val db = graph.db.health()
        graph.health.activity.debugDays = null
        val prefs = graph.context.getSharedPreferences(PREFS, 0)
        val profile = prefs.getBoolean("profile", false) && db.profile()?.let { it.copy(updatedAt = 0) == PROFILE } == true
        if (profile) db.saveProfile(HealthProfile())
        prefs.edit().remove("profile").apply()
        return "removed ${db.deleteFoodFrom(ActivitySource.DEMO)} meals, ${db.deleteWeightsFrom(ActivitySource.DEMO)} weights, " +
            "${db.deleteActivityFrom(ActivitySource.DEMO)} days of steps" + if (profile) ", the profile" else ""
    }
}
