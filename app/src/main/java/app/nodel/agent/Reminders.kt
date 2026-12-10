package app.nodel.agent

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.nodel.AppGraph
import app.nodel.MainActivity
import app.nodel.core.data.ActionItem
import java.time.Duration
import java.time.LocalDateTime
import kotlinx.coroutines.launch

/** Local reminders (R12.8): WorkManager delayed work → notification. Nothing leaves the phone. */
class ReminderScheduler(private val context: Context) {
    fun schedule(a: ActionItem) {
        // Check-ins (agent/loop): a reminder set or moved is something new; Think ahead may look at it.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { app.nodel.agent.loop.Loop.offer(context, "todo", "set:${a.id}:${a.dueAt}", app.nodel.agent.loop.Loop.PLAN) }
        }
        val due = a.dueAt?.let { LocalDateTime.parse(it) } ?: return
        val delay = Duration.between(LocalDateTime.now(), due).coerceAtLeast(Duration.ZERO)
        WorkManager.getInstance(context).enqueueUniqueWork(
            name(a.id), ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(delay).setInputData(workDataOf("actionId" to a.id)).build(),
        )
    }

    fun cancel(actionId: Long) { WorkManager.getInstance(context).cancelUniqueWork(name(actionId)) }

    /**
     * Ticks a to-do off, or opens it again: what Home, the To-dos screen and Ask's "mark it done" all do.
     *
     * Keeps when it was ticked, stops its reminder (or sets it again), and wakes check-ins, since a ticked to-do about one
     * of the user's promises means Nodel won't ask about it.
     *
     * @param done True to tick it off, false to open it again.
     */
    suspend fun tick(db: app.nodel.core.data.NodelDatabase, a: ActionItem, done: Boolean) {
        db.actions().setDone(a.id, done, System.currentTimeMillis())
        if (done) {
            cancel(a.id)
            runCatching { app.nodel.agent.loop.Loop.offer(context, "todo", "done:${a.id}:${System.currentTimeMillis()}", app.nodel.agent.loop.Loop.PLAN) }
        } else schedule(a)
    }

    private fun name(id: Long) = "reminder-$id"
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getLong("actionId", -1)
        val action = AppGraph.get(applicationContext).db.actions().get(id) ?: return Result.success()
        if (action.status != "open") return Result.success()
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        if (applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return Result.success()
        val open = PendingIntent.getActivity(applicationContext, id.toInt(),
            Intent(applicationContext, MainActivity::class.java).putExtra("screen", "actions"), PendingIntent.FLAG_IMMUTABLE)
        NotificationManagerCompat.from(applicationContext).notify(id.toInt(),
            NotificationCompat.Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(action.text).setContentText("Reminder from Nodel")
                .setContentIntent(open).setAutoCancel(true).build())
        return Result.success()
    }

    companion object { const val CHANNEL = "reminders" }
}
