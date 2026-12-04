package app.brain2.genui

import app.brain2.AppGraph
import app.brain2.health.HealthMath
import app.brain2.health.HealthRequest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The screen under a health answer in Ask: one of the health components from Brain2's catalogue (HealthToday, MealList,
 * Macros, HealthWeek, WeightTrend), filled from the log on this phone with the Health tab's own numbers.
 *
 * Laid out on the phone only: the layout is picked from the kind of question, so the cloud model never sees that a health
 * screen exists, let alone its values (health data never leaves the phone).
 */
object HealthSurface {
    private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
    private val WEEKDAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
    private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)

    /** The component for a health request, or null when the answer needs no screen (a free question, a meal being logged). */
    fun componentFor(req: HealthRequest): String? = when (req) {
        is HealthRequest.LogWeight -> "WeightTrend"
        is HealthRequest.Query -> when {
            req.what == HealthRequest.What.WEIGHT -> "WeightTrend"
            req.period == HealthRequest.Period.WEEK -> "HealthWeek"
            req.what == HealthRequest.What.MEALS -> "MealList"
            req.what == HealthRequest.What.PROTEIN || req.what == HealthRequest.What.MACROS -> "Macros"
            else -> "HealthToday"
        }
        else -> null
    }

    /**
     * The A2UI messages for [req], or null when it needs no screen.
     *
     * [today] is the day "today" means; a request about yesterday shows yesterday.
     */
    suspend fun messages(g: AppGraph, req: HealthRequest, today: LocalDate = LocalDate.now()): List<String>? {
        val component = componentFor(req) ?: return null
        val day = if ((req as? HealthRequest.Query)?.period == HealthRequest.Period.YESTERDAY) today.minusDays(1) else today
        return messages(g, component, day, today)
    }

    /** The A2UI messages for one health [component] about [day]. Used by Ask and by the catalogue tour. */
    suspend fun messages(g: AppGraph, component: String, day: LocalDate, today: LocalDate = LocalDate.now()): List<String> {
        val path = when (component) {
            "HealthToday" -> "d.today"; "MealList" -> "d.meals"; "Macros" -> "d.macros"; "HealthWeek" -> "d.week"; else -> "d.weight"
        }
        val d = Dataset(buildJsonObject { put(path.removePrefix("d."), record(g, component, day, today)) })
        return GenUiEngine.compile(listOf(Part("p0", component, path, null)), d)
    }

    /** The most recent day in the last week with a meal logged, or null: the tour shows meals from there. */
    suspend fun lastDayWithMeals(g: AppGraph, today: LocalDate = LocalDate.now()): LocalDate? =
        g.db.health().foodBetween(today.minusDays(6).toString(), today.toString()).maxOfOrNull { LocalDate.parse(it.day) }

    private fun label(day: LocalDate, today: LocalDate) = when (day) {
        today -> "Today"; today.minusDays(1) -> "Yesterday"; else -> day.format(WEEKDAY)
    }

    private fun n(v: Int) = "%,d".format(Locale.UK, v)

    private suspend fun record(g: AppGraph, component: String, day: LocalDate, today: LocalDate): JsonObject = when (component) {
        "HealthToday" -> {
            val d = g.health.day(day)
            buildJsonObject {
                put("kind", "health.day"); put("about", label(day, today))
                put("eaten", d.eaten); put("low", d.eatenLow); put("high", d.eatenHigh)
                d.target?.let { put("target", it) }; d.left?.let { put("left", it) }
                put("steps", d.steps); put("stepGoal", d.stepGoal); put("active", d.active); d.burned?.let { put("burned", it) }
                put("protein", d.proteinG); put("carbs", d.carbsG); put("fat", d.fatG)
            }
        }
        "MealList" -> {
            val food = g.db.health().foodOn(day.toString())
            buildJsonObject {
                put("kind", "meals"); put("about", label(day, today)); put("total", n(food.sumOf { it.kcal }))
                put("items", JsonArray(food.map { f ->
                    buildJsonObject {
                        put("meal", f.meal); put("title", f.title); put("kcal", n(f.kcal))
                        put("time", Instant.ofEpochMilli(f.at).atZone(ZoneId.systemDefault()).format(TIME).lowercase())
                    }
                }))
            }
        }
        "Macros" -> {
            val food = g.db.health().foodOn(day.toString())
            buildJsonObject {
                put("kind", "macros"); put("about", label(day, today))
                put("protein", food.sumOf { it.proteinG }); put("carbs", food.sumOf { it.carbsG }); put("fat", food.sumOf { it.fatG })
                put("fiber", food.sumOf { it.fiberG }); put("sugar", food.sumOf { it.sugarG })
                // Salt from sodium: 2.5 g of salt per gram of sodium.
                put("salt", food.sumOf { it.sodiumMg } * 2.5 / 1000.0)
                put("meals", food.size)
            }
        }
        "HealthWeek" -> {
            val week = g.health.week(day)
            val logged = week.filter { it.eaten > 0 }
            buildJsonObject {
                put("kind", "health.week"); put("about", "${week.first().day.format(DAY)} – ${week.last().day.format(DAY)}")
                week.last().target?.let { put("target", it) }
                put("stepGoal", week.last().stepGoal)
                put("avgEaten", if (logged.isEmpty()) 0 else logged.sumOf { it.eaten } / logged.size)
                put("avgSteps", week.sumOf { it.steps } / week.size)
                put("onTarget", week.count { d -> d.target != null && d.eaten > 0 && d.eaten <= d.target })
                put("daysLogged", logged.size)
                put("items", JsonArray(week.map { d ->
                    buildJsonObject {
                        put("label", d.day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.UK)); put("eaten", d.eaten); put("steps", d.steps)
                        put("over", d.target != null && d.eaten > d.target)
                    }
                }))
            }
        }
        else -> {
            val all = g.db.health().weights().sortedWith(compareBy({ it.day }, { it.at }))
            val latestPerDay = all.groupBy { it.day }.map { it.value.last() }.takeLast(12)
            val p = g.health.profile()
            buildJsonObject {
                put("kind", "weight"); put("about", "you")
                latestPerDay.lastOrNull()?.let { put("latest", it.kg) }
                p.targetWeightKg?.let { put("target", it) }
                latestPerDay.firstOrNull()?.let { first ->
                    put("since", LocalDate.parse(first.day).format(DAY))
                    put("change", ((latestPerDay.last().kg - first.kg) * 10).roundToInt() / 10.0)
                }
                put("items", JsonArray(latestPerDay.map { w -> buildJsonObject { put("label", LocalDate.parse(w.day).format(DAY)); put("kg", w.kg) } }))
            }
        }
    }

    /** "72.4" for a weight, without a trailing ".0". */
    fun kg(v: Double) = HealthMath.fmt(v)
}
