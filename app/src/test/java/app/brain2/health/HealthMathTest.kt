package app.brain2.health

import app.brain2.core.data.ActivityDay
import app.brain2.core.data.HealthProfile
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthMathTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val maya = HealthProfile(heightCm = 165.0, weightKg = 62.0, birthYear = 1995, sex = "female", activity = "light", goal = "maintain")

    @Test fun bmrIsMifflinStJeor() {
        // 10×62 + 6.25×165 − 5×31 − 161 = 1335.25
        assertEquals(1335, HealthMath.bmr(maya, today))
        assertEquals(1335 + 166, HealthMath.bmr(maya.copy(sex = "male"), today))
        assertNull(HealthMath.bmr(maya.copy(heightCm = null), today))
    }

    @Test fun targetFollowsTheGoal() {
        val tdee = HealthMath.tdee(maya, today)!!
        assertEquals((1335 * 1.375).toInt() + 1, tdee)   // 1835.6 → 1836
        assertEquals(tdee, HealthMath.target(maya, today)!!.kcal)
        assertEquals(tdee - 550, HealthMath.target(maya.copy(goal = "lose", weeklyRateKg = 0.5), today)!!.kcal)
        assertEquals(tdee + 275, HealthMath.target(maya.copy(goal = "gain", weeklyRateKg = 0.25), today)!!.kcal)
    }

    @Test fun neverBelowTheSafeFloor() {
        val small = maya.copy(weightKg = 45.0, heightCm = 150.0, activity = "sedentary", goal = "lose", weeklyRateKg = 0.75)
        val t = HealthMath.target(small, today)!!
        assertEquals(1200, t.kcal)
        assertTrue(t.clamped)
        assertTrue(t.why.contains("1,200"))
    }

    @Test fun ownTargetWins() {
        assertEquals(1700, HealthMath.target(maya.copy(calorieTarget = 1700), today)!!.kcal)
    }

    @Test fun movementFromStepsWhenNotMeasured() {
        assertEquals(350, HealthMath.stepsKcal(10_000, 70.0))
        assertEquals(310, HealthMath.activeKcal(ActivityDay("d", steps = 10_000, source = "step_counter", updatedAt = 0), 62.0))
        assertEquals(420, HealthMath.activeKcal(ActivityDay("d", steps = 10_000, activeKcal = 420, source = "health_connect", updatedAt = 0), 62.0))
    }

    @Test fun dayAddsUp() {
        val d = HealthMath.day(today, maya, emptyList(), ActivityDay(today.toString(), steps = 8000, source = "step_counter", updatedAt = 0))
        assertEquals(0, d.eaten)
        assertEquals(1335 + 248, d.burned)
        assertEquals(d.target, d.left)
    }

    @Test fun bmi() {
        assertEquals(22.8, HealthMath.bmi(maya)!!, 0.05)
    }

    @Test fun saysExactlyWhatTheTargetNeeds() {
        assertEquals("Add your age for a daily target", HealthMath.missingHint(maya.copy(birthYear = null)))
        assertEquals("Add your height, weight and age for a daily target", HealthMath.missingHint(HealthProfile()))
        assertNull(HealthMath.missingHint(maya))
        assertNull(HealthMath.target(maya.copy(birthYear = null), today))
    }
}
