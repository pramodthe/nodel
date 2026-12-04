package app.brain2.agent.device

import android.app.NotificationManager
import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Turns Do Not Disturb off at the time the user asked for ("until 9"). */
class DndOffWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        return Result.success()
    }

    companion object {
        private const val NAME = "dnd-off"

        /** Turns Do Not Disturb off at [at]; null cancels a planned turn-off (it stays as the user set it). */
        fun schedule(context: Context, at: LocalDateTime?) {
            val wm = WorkManager.getInstance(context)
            if (at == null) { wm.cancelUniqueWork(NAME); return }
            val delay = Duration.between(LocalDateTime.now(), at).toMillis().coerceAtLeast(0)
            wm.enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<DndOffWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build())
        }
    }
}
