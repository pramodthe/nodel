package app.nodel.memory.sources

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.nodel.AppGraph

/**
 * Learns from the sources that wait (see [SourceSync.step]) until none waits, on the phone's model, also with Nodel
 * closed.
 *
 * A run started while Nodel is open becomes foreground work with a quiet notification ("Nodel is learning your
 * notes · 31 left"), so the phone lets it finish the whole backlog in the background; Android allows that only for
 * work started while the app is visible. A run started in the background (or where the phone refuses) is ordinary
 * background work: about eight minutes (WorkManager stops a run at ten), then it schedules the next run itself.
 * Phones with aggressive battery managers (e.g. ColorOS) may still freeze ordinary background work; the foreground
 * run is what makes a long backlog reliable there. No network is required: learning runs on the phone. If the model's
 * engine isn't running, Android won't start it with Nodel in the background: the run then stops without scheduling
 * another, and learning carries on when Nodel is next opened.
 */
class SourceLearnWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sources = AppGraph.get(applicationContext).sources
        val foreground = goForeground(sources.pending())
        val until = System.currentTimeMillis() + if (foreground) FOREGROUND_RUN_MS else RUN_MS
        var next = 0L
        while (System.currentTimeMillis() < until) {
            next = sources.step()
            if (next != 0L) break   // nothing due now, or resting
            if (foreground) runCatching { setForeground(info(sources.pending())) }
        }
        when {
            // Out of time with sources still waiting: carry on in a fresh run.
            next == 0L -> later(applicationContext, CONTINUE_MS)
            // Resting (a busy or rate-limited model) or a part due later: come back then, instead of waiting for the next save.
            next != Long.MAX_VALUE -> later(applicationContext, (next - System.currentTimeMillis()).coerceIn(30_000L, 30 * 60_000L))
        }
        return Result.success()
    }

    // Foreground work is allowed only when the app was visible as the run started; otherwise this run stays background.
    private suspend fun goForeground(left: Int): Boolean {
        if (left == 0) return false
        return try {
            setForeground(info(left)); true
        } catch (e: Exception) {
            Log.i(SourceSync.TAG, "learning in the background without a notification: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun info(left: Int): ForegroundInfo {
        val ctx = applicationContext
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Learning your notes", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Nodel learns from your notes on this phone"
                setShowBadge(false)
            })
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(app.nodel.R.drawable.ic_k_spark)
            .setContentTitle("Nodel is learning your notes")
            .setContentText(if (left == 1) "1 left · on this phone" else "$left left · on this phone")
            .setOngoing(true).setSilent(true).setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        return if (Build.VERSION.SDK_INT >= 34) ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIFICATION_ID, n)
    }

    companion object {
        // A new name: runs queued by earlier builds under "learn-sources" required a network, which a phone can cut for
        // apps in the background (the run is then stopped for "constraints"); they are cancelled in [kick].
        private const val NAME = "learn-on-phone"
        private val OLD_NAMES = listOf("learn-sources", "learn-sources-later")
        private const val RUN_MS = 8 * 60_000L
        /** A foreground run may take the whole backlog, up to this long. */
        private const val FOREGROUND_RUN_MS = 3 * 60 * 60_000L
        /** The pause between two runs of a long backlog. */
        private const val CONTINUE_MS = 15_000L
        private const val CHANNEL = "learning"
        private const val NOTIFICATION_ID = 4_201

        /** Starts learning again after [delayMs], e.g. when the model rests or a run ran out of time. */
        fun later(context: Context, delayMs: Long) = WorkManager.getInstance(context).enqueueUniqueWork("$NAME-later", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SourceLearnWorker>().setInitialDelay(delayMs, java.util.concurrent.TimeUnit.MILLISECONDS).build())

        /** Starts learning, unless a run is already going. Call it while Nodel is open, so the run can go foreground. */
        fun kick(context: Context) {
            val wm = WorkManager.getInstance(context)
            OLD_NAMES.forEach { wm.cancelUniqueWork(it) }
            wm.enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<SourceLearnWorker>().build())
        }
    }
}
