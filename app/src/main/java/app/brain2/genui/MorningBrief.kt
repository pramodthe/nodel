package app.brain2.genui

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
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.brain2.AppGraph
import app.brain2.MainActivity
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * Opt-in morning brief: at 8:00, one notification with what Brain2 suggests today (the same deterministic brief as
 * Home: promises due, appointments in documents, people gone quiet). Built on the phone; nothing leaves it.
 * Silent when there's nothing to say.
 */
object MorningBrief {
    private const val PREF = "brain2_settings"
    private const val KEY = "morning_brief"
    private const val WORK = "morning-brief"
    const val CHANNEL = "brief"

    fun enabled(context: Context) = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun set(context: Context, on: Boolean) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        if (on) schedule(context) else WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    /** Next 8:00, then every 24 hours. */
    fun schedule(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        var next = now.toLocalDate().atTime(8, 0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<MorningBriefWorker>(24, TimeUnit.HOURS).setInitialDelay(Duration.between(now, next)).build())
    }

    /** Builds and posts the notification now, from the same suggestions as Home. Returns how many items it had. */
    suspend fun post(context: Context): Int {
        val items = Brief(AppGraph.get(context), context).items()
        if (items.isEmpty()) return 0
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Morning brief", NotificationManager.IMPORTANCE_DEFAULT))
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return 0
        val open = PendingIntent.getActivity(context, 20, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val style = NotificationCompat.InboxStyle()
        items.forEach { style.addLine("${it.title} · ${it.reason}") }
        val title = if (items.size == 1) "Brain2 suggests one thing today" else "Brain2 suggests ${items.size} things today"
        NotificationManagerCompat.from(context).notify(20, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(app.brain2.R.drawable.ic_k_spark)
            .setContentTitle(title).setContentText(items.first().title)
            .setStyle(style.setSummaryText("Made on this phone"))
            .setContentIntent(open).setAutoCancel(true).build())
        return items.size
    }
}

class MorningBriefWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (MorningBrief.enabled(applicationContext)) runCatching { MorningBrief.post(applicationContext) }
        return Result.success()
    }
}
