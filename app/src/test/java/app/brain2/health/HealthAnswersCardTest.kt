package app.brain2.health

import app.brain2.core.data.FoodEntry
import app.brain2.health.HealthRequest.Period
import app.brain2.health.HealthRequest.What
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** With a card under it, the answer says it in one line instead of repeating the card's list. */
class HealthAnswersCardTest {
    private val today = LocalDate.of(2026, 11, 27)
    private val yesterday = today.minusDays(1)
    private fun day(d: LocalDate, eaten: Int) = HealthMath.Day(d, eaten, eaten - 100, eaten + 100, 19.0, 72.0, 17.0, 6.0, 2542, null, 0, 0, 8000)
    private val meals = listOf(
        FoodEntry(at = 1, day = yesterday.toString(), meal = "lunch", title = "Mixed salad", kcal = 105, kcalLow = 90, kcalHigh = 120, source = "cloud"),
        FoodEntry(at = 2, day = yesterday.toString(), meal = "snack", title = "Bubble tea", kcal = 440, kcalLow = 350, kcalHigh = 500, source = "cloud"),
    )
    private fun ask(what: What, withCard: Boolean) = HealthAnswers.answer(HealthRequest.Query(what, Period.YESTERDAY), day(today, 0), day(yesterday, 545),
        (6 downTo 0).map { day(today.minusDays(it.toLong()), 0) }, meals, null, emptyList(), today, withCard)

    @Test fun mealsInOneLineWithACard() {
        assertEquals("About 545 kcal across 2 things yesterday.", ask(What.MEALS, withCard = true))
        assertTrue(ask(What.MEALS, withCard = false).contains("Bubble tea"))
    }

    @Test fun macrosInOneLineWithACard() {
        assertEquals("Here's what yesterday's 545 kcal was made of.", ask(What.MACROS, withCard = true))
        assertTrue(ask(What.MACROS, withCard = false).contains("protein 19 g"))
    }
}
