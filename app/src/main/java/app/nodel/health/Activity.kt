package app.nodel.health

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import app.nodel.core.data.ActivityDay
import app.nodel.core.data.NodelDatabase
import app.nodel.core.data.WeightEntry
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Movement, read on the phone (task 54): Health Connect first (steps, active calories, workouts, weight, written by
 * whatever health apps the user has), else the phone's own step counter. Results are cached per day in Room.
 * Nothing here is ever sent anywhere.
 */
class ActivitySource(private val context: Context, private val db: NodelDatabase) {
    val permissions = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class),
    )

    fun healthConnectAvailable(): Boolean =
        runCatching { HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE }.getOrDefault(false)

    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    suspend fun granted(): Set<String> = if (!healthConnectAvailable()) emptySet()
        else runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())

    fun stepCounterAvailable(): Boolean =
        (context.getSystemService(Context.SENSOR_SERVICE) as SensorManager).getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    fun stepPermission(): Boolean = context.checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

    private val prefs = context.getSharedPreferences("health_activity", Context.MODE_PRIVATE)

    /**
     * A debug build's made-up movement for the last days ([DEMO]: steps, active kcal and exercise minutes a day, today
     * first, e.g. "6420,255,20;9105,365,35"), or null to read Health Connect and the step counter. While it is set,
     * neither is read, so a demo never shows the phone owner's own steps.
     */
    var debugDays: String?
        get() = prefs.getString("debug_days", null)
        set(v) { prefs.edit().apply { if (v == null) remove("debug_days") else putString("debug_days", v) }.apply() }

    /** Refreshes [day] (and, from Health Connect, the last 7 days' weight). Returns what was stored, or null. */
    suspend fun refresh(day: LocalDate = LocalDate.now()): ActivityDay? {
        debugDays?.let { days ->
            val back = java.time.temporal.ChronoUnit.DAYS.between(day, LocalDate.now()).toInt()
            val f = days.split(';').getOrNull(back)?.split(',')?.mapNotNull { it.trim().toIntOrNull() } ?: return db.health().activity(day.toString())
            val a = ActivityDay(day.toString(), f.getOrElse(0) { 0 }, f.getOrNull(1), f.getOrElse(2) { 0 }, DEMO, System.currentTimeMillis())
            db.health().saveActivity(a); return a
        }
        val zone = ZoneId.systemDefault()
        val start = day.atStartOfDay(zone).toInstant()
        val end = minOf(day.plusDays(1).atStartOfDay(zone).toInstant(), java.time.Instant.now())
        val have = granted()
        if (have.isNotEmpty()) runCatching {
            val metrics = buildSet {
                if (HealthPermission.getReadPermission(StepsRecord::class) in have) add(StepsRecord.COUNT_TOTAL)
                if (HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class) in have) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
                if (HealthPermission.getReadPermission(ExerciseSessionRecord::class) in have) add(ExerciseSessionRecord.EXERCISE_DURATION_TOTAL)
            }
            val r = client.aggregate(AggregateRequest(metrics, TimeRangeFilter.between(start, end)))
            val steps = r[StepsRecord.COUNT_TOTAL]?.toInt()
            val active = r[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories?.toInt()?.takeIf { it > 0 }
            val exercise = r[ExerciseSessionRecord.EXERCISE_DURATION_TOTAL]?.toMinutes()?.toInt() ?: 0
            if (HealthPermission.getReadPermission(WeightRecord::class) in have) importWeights(day)
            val hcSteps = steps ?: 0
            // Health Connect may have nothing for today (no app writes steps): the phone's counter fills the gap.
            val sensor = if (hcSteps == 0 && day == LocalDate.now()) sensorStepsToday() else null
            val a = if (sensor != null && sensor > 0) ActivityDay(day.toString(), sensor, active, exercise, "step_counter", System.currentTimeMillis())
                else ActivityDay(day.toString(), hcSteps, active, exercise, "health_connect", System.currentTimeMillis())
            db.health().saveActivity(a); return a
        }.onFailure { android.util.Log.w("Nodel", "Health Connect read failed", it) }
        if (day == LocalDate.now()) sensorStepsToday()?.let { s ->
            val a = ActivityDay(day.toString(), s, null, 0, "step_counter", System.currentTimeMillis())
            db.health().saveActivity(a); return a
        }
        return db.health().activity(day.toString())
    }

    private suspend fun importWeights(day: LocalDate) {
        val zone = ZoneId.systemDefault()
        val r = client.readRecords(ReadRecordsRequest(WeightRecord::class,
            TimeRangeFilter.between(day.minusDays(7).atStartOfDay(zone).toInstant(), java.time.Instant.now())))
        r.records.forEach { w ->
            val d = w.time.atZone(zone).toLocalDate().toString()
            if (db.health().weightOn("health_connect", d) == null)
                db.health().insertWeight(WeightEntry(day = d, kg = w.weight.inKilograms, source = "health_connect", at = w.time.toEpochMilli()))
        }
    }

    /**
     * Steps today from the hardware counter, which counts since the phone started. The first reading each day is
     * the baseline, so steps before Nodel first looked today aren't counted (the card says so).
     */
    suspend fun sensorStepsToday(): Int? {
        if (!stepCounterAvailable() || !stepPermission()) return null
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return null
        val total: Long = withTimeoutOrNull(3_000) {
            suspendCancellableCoroutine<Long> { cont ->
                val l = object : SensorEventListener {
                    override fun onSensorChanged(e: SensorEvent) { sm.unregisterListener(this); if (cont.isActive) cont.resume(e.values[0].toLong()) }
                    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
                }
                sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_NORMAL)
                cont.invokeOnCancellation { sm.unregisterListener(l) }
            }
        } ?: return null
        val prefs = context.getSharedPreferences("nodel-steps", Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        var base = prefs.getLong("base:$today", -1)
        if (base < 0 || total < base) { base = total; prefs.edit().clear().putLong("base:$today", base).apply() }
        return (total - base).toInt()
    }

    companion object {
        /** The source of made-up rows a debug build adds for a demo (steps, meals, weights); never real data. */
        const val DEMO = "demo"
    }
}
