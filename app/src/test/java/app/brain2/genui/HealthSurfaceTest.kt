package app.brain2.genui

import app.brain2.health.HealthRequest
import app.brain2.health.HealthRequest.Period
import app.brain2.health.HealthRequest.What
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Health screens are picked on the phone and never offered to the cloud writer. */
class HealthSurfaceTest {
    @Test fun eachQuestionGetsItsCard() {
        assertEquals("HealthToday", HealthSurface.componentFor(HealthRequest.Query(What.CALORIES, Period.TODAY)))
        assertEquals("MealList", HealthSurface.componentFor(HealthRequest.Query(What.MEALS, Period.YESTERDAY)))
        assertEquals("Macros", HealthSurface.componentFor(HealthRequest.Query(What.PROTEIN, Period.TODAY)))
        assertEquals("HealthWeek", HealthSurface.componentFor(HealthRequest.Query(What.CALORIES, Period.WEEK)))
        assertEquals("WeightTrend", HealthSurface.componentFor(HealthRequest.Query(What.WEIGHT, Period.WEEK)))
        assertEquals("WeightTrend", HealthSurface.componentFor(HealthRequest.LogWeight(72.4)))
        assertNull(HealthSurface.componentFor(HealthRequest.Ask("Is pasta ok before a run?")))
    }
}
