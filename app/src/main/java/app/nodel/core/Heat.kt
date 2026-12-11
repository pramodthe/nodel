package app.nodel.core

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/**
 * The phone's battery temperature, and whether long model work should wait for it to cool.
 *
 * Sustained model work heats the reference phone to about 44 °C, and ColorOS then slows Nodel or freezes it, so a
 * long job (learning a backlog, a benchmark) waits once the battery reaches [HOT] and goes on when it is back to
 * [COOL]. A short answer to the user never waits.
 */
object Heat {
    /** Long model work waits from this battery temperature (°C)… */
    const val HOT = 42.0
    /** …until it is back to this. */
    const val COOL = 39.5

    @Volatile private var waiting = false

    /** The battery's temperature in °C, read now; null if Android doesn't say. */
    fun celsius(context: Context): Double? =
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.let { it / 10.0 }

    /**
     * Returns true while long model work should wait: from [HOT] until the battery is back to [COOL].
     *
     * @return False when the temperature can't be read.
     */
    fun tooHot(context: Context): Boolean {
        val c = celsius(context) ?: return false
        val now = waits(c, waiting)
        if (now != waiting) android.util.Log.i("NodelHeat", if (now) "long model work waits: battery $c °C" else "long model work goes on: battery $c °C")
        waiting = now
        return waiting
    }

    /** Returns whether long work waits at [celsius], given whether it was [waiting]: from [HOT] on, until back to [COOL]. */
    fun waits(celsius: Double, waiting: Boolean): Boolean = if (waiting) celsius > COOL else celsius >= HOT
}
