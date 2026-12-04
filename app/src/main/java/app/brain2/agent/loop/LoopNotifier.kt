package app.brain2.agent.loop

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.brain2.MainActivity
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Posts the outbox's messages as one notification (R38.4–38.5).
 *
 * Each message's button (e.g. **Add to calendar**) opens Brain2 on that message, which shows the same preview as Ask:
 * nothing happens until the user taps Confirm there. **Not now** and swiping it away are answers too; they come back
 * as one inbox event per notification. The notification carries a message id and that message's random token; what a
 * button does is read from the loop's own database, and only with the right token, so another app can't answer or
 * hide a check-in. A message can name a medicine, so check-ins are hidden on a secure lock screen whatever the phone's
 * lock-screen setting, and they stay on this phone (not mirrored to a watch).
 */
object LoopNotifier {
    const val CHANNEL = "checkins"
    const val EXTRA = "loop_message"
    const val TOKEN = "loop_token"
    /** The tag every check-in is posted with, so its ids never collide with Brain2's reminders. */
    const val TAG = "checkin"
    private const val BASE_ID = 4000
    /** Its own action, so these intents never replace another of Brain2's pending intents with the same request code. */
    private const val OPEN = "app.brain2.loop.open"

    /** Returns true if Brain2 may post notifications now (on every Android version Brain2 supports). */
    fun canNotify(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /**
     * Posts [messages] (one, or a few merged) as one notification.
     *
     * @return The notification's id; null if Brain2 may not post notifications (nothing is posted then).
     */
    fun post(context: Context, messages: List<OutboxMessage>): Int? {
        if (messages.isEmpty() || !canNotify(context)) return null
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Check-ins", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "What's coming up, worked out on this phone: at most a few a day, never 22:00–08:00"
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            })
        val id = BASE_ID + (messages.first().id % 1000).toInt()
        val ids = messages.map { it.id }.toLongArray()
        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(app.brain2.R.drawable.ic_k_spark)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setLocalOnly(true)
            .setAutoCancel(true)
            .setDeleteIntent(answer(context, ids, id, Loop.IGNORED))
        if (messages.size == 1) {
            val m = messages.first()
            b.setContentTitle(m.title).setContentText(m.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText("${m.text}\nWhy: ${m.why}"))
                .setContentIntent(open(context, m))
            if (m.actLabel != null && m.act != null) b.addAction(0, m.actLabel, open(context, m))
        } else {
            val style = NotificationCompat.InboxStyle()
            messages.forEach { style.addLine(it.title) }
            b.setContentTitle("Brain2 has ${messages.size} things for you").setContentText(messages.joinToString(" · ") { it.title })
                .setStyle(style.setSummaryText("Worked out on this phone")).setContentIntent(open(context, messages.first()))
            messages.filter { it.actLabel != null && it.act != null }.forEach { m -> b.addAction(0, m.actLabel, open(context, m)) }
        }
        // Connect the dots asks a yes-or-no question; the answer is kept as a note, so memory learns it.
        if (messages.size == 1 && messages.first().job == Loop.CONNECT) {
            b.addAction(0, "Yes", answer(context, ids, id, Loop.YES))
            b.addAction(0, "No", answer(context, ids, id, Loop.NO))
        }
        b.addAction(0, "Not now", answer(context, ids, id, Loop.LATER))
        NotificationManagerCompat.from(context).notify(TAG, id, b.build())
        return id
    }

    /** Removes a posted check-in. */
    fun cancel(context: Context, notification: Int) = NotificationManagerCompat.from(context).cancel(TAG, notification)

    /** Opens Brain2 on message [m] (MainActivity reads it from the loop's database, checks the token, shows its preview). */
    private fun open(context: Context, m: OutboxMessage): PendingIntent = PendingIntent.getActivity(context, m.id.toInt(),
        Intent(context, MainActivity::class.java).setAction(OPEN).putExtra(EXTRA, m.id).putExtra(TOKEN, m.token)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun answer(context: Context, ids: LongArray, notification: Int, outcome: String): PendingIntent =
        PendingIntent.getBroadcast(context, notification,
            Intent(context, NudgeReceiver::class.java).setAction("app.brain2.loop.$outcome").putExtra("ids", ids).putExtra("notification", notification),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/**
 * **Not now** and swiping a check-in away: writes one answer for the whole notification to the inbox and returns
 * (R38.4). Not exported: only Brain2's own notifications can reach it.
 */
class NudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val outcome = intent.action?.removePrefix("app.brain2.loop.")?.takeIf { it in setOf(Loop.LATER, Loop.IGNORED, Loop.YES, Loop.NO) } ?: return
        val ids = intent.getLongArrayExtra("ids")?.takeIf { it.isNotEmpty() } ?: return
        val notification = intent.getIntExtra("notification", 0)
        if (outcome != Loop.IGNORED) LoopNotifier.cancel(context, notification)
        val pending = goAsync()
        // A failure here (e.g. a full disk) loses this one answer; it must not crash Brain2.
        val onError = CoroutineExceptionHandler { _, t -> Log.w(Loop.TAG, "answer not saved", t) }
        CoroutineScope(SupervisorJob() + Dispatchers.IO + onError).launch {
            try {
                val list = ids.joinToString(",")
                Loop.offer(context, "tap", "$notification:$list:$outcome", Loop.REPLY, "$list|$outcome")
            } finally { pending.finish() }
        }
    }
}
