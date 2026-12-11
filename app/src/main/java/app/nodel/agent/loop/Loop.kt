package app.nodel.agent.loop

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.nodel.AppGraph
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Nodel's always-on loop: Nodel sleeps, wakes for a short run when something happens, saves
 * where it got to, and ends the run by sending one message, nothing, or a question.
 *
 * This object is the loop's store: sources write events with [offer], timers live in [LoopTimer], and [kick] starts
 * the one worker. None of it needs the rest of the app, so a notification button or a timer can use it from a cold
 * start in well under Android's 10 seconds. [LoopRunner] does the work. Opt-in ("Check-ins" on the You page).
 *
 * Limits of this first version: rules only (no model in the background); timers use WorkManager, so a nudge can be
 * a few minutes late while the phone dozes; two jobs (appointments, repeats).
 */
object Loop {
    const val TAG = "NodelLoop"

    // Event kinds.
    /** Look at Nodel's records and set follow-ups. */
    const val PLAN = "plan"
    /** A follow-up is due: say something, or nothing. */
    const val FIRE = "fire"
    /** The user answered a message. */
    const val REPLY = "reply"
    /** Only post what waits in the outbox. */
    const val DISPATCH = "dispatch"

    // What an event needs.
    const val RULES = "rules"
    /** Waits until Nodel is on screen before using the phone's model. */
    const val PHONE_MODEL = "phone_model"

    const val FOLLOW_UP = "follow_up"
    const val SCHEDULE = "schedule"
    const val INFORM = "inform"
    const val ALERT = "alert"
    const val ACTED = "acted"
    const val LATER = "later"
    const val IGNORED = "ignored"
    /** A follow-up question's job, and its three answers (its buttons Done, Not yet, Drop it). */
    const val OUTCOME = "outcome"
    /** The user arrived at a place memory knows (places/PlaceFences): what's due there, if anything. */
    const val PLACE = "place"
    const val KEPT = "kept"
    const val NOT_YET = "not_yet"
    const val DROPPED = "dropped"
    val ANSWERS = setOf(KEPT, NOT_YET, DROPPED)

    /** The repeating check-in: every 3 hours, look for anything new. */
    const val CHECKIN = "checkin"
    const val CHECKIN_EVERY_MS = 3 * 60 * 60_000L
    /** The one-off wake-up that posts what waits in the outbox. */
    const val DISPATCH_KEY = "dispatch"

    private const val WORK = "nodel-loop"
    private const val TIMER_WORK = "nodel-loop-timer"
    private const val PREFS = "loop"

    @Volatile private var database: LoopDatabase? = null

    /** The loop's database, opened once per process. */
    fun db(context: Context): LoopDao = (database ?: synchronized(this) {
        database ?: LoopDatabase.create(context.applicationContext).also { database = it }
    }).loop()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Returns true if the user turned on check-ins. */
    fun enabled(context: Context) = prefs(context).getBoolean("enabled", false)

    /** Returns true if check-ins may ask whether the user did what they said they'd do (on unless turned off). */
    fun outcomesOn(context: Context) = prefs(context).getBoolean("outcomes", true)

    /** Turns follow-up questions on or off; check-ins' other jobs are unchanged. */
    fun setOutcomes(context: Context, on: Boolean) = prefs(context).edit().putBoolean("outcomes", on).apply()

    /** Today's notification budget and the answers that move it (D8). */
    fun budget(context: Context) = prefs(context).let { Budget.State(it.getInt("budget", Budget.START), it.getInt("acted", 0), it.getInt("missed", 0)) }

    /**
     * The user answered a follow-up question on Home (Done, Not yet or Drop it): kept exactly as an answer from its
     * notification is. The answer goes in Nodel's database, the question's notification (if it was sent) is answered and
     * cleared, the daily budget counts it as acted on, and "What check-ins did" lists it. Shown on Home before its
     * notification went, it counts as asked once, so "Not yet" is asked again 3 days later.
     *
     * @param outcomes Nodel's outcomes, where the answer is kept.
     * @param key The outcome's key, e.g. "PROMISE:note-37:1a2b3c4d:2026-11-22".
     * @param answer [KEPT], [NOT_YET] or [DROPPED].
     */
    suspend fun answerOnHome(context: Context, outcomes: app.nodel.core.data.OutcomeDao, key: String, answer: String) {
        if (answer !in ANSWERS) return
        val now = System.currentTimeMillis()
        val dao = db(context)
        val sent = dao.sentQuestion(key)
        if (sent != null) {
            dao.outcome(sent.id, answer, now)
            sent.notification?.let { LoopNotifier.cancel(context, it) }
        } else outcomes.asked(key, now)
        outcomes.answer(key, answer, now, "checkin", null, null)
        answered(context, ACTED)
        val question = outcomes.get(key)?.question.orEmpty()
        dao.log(LoopRun(at = now, woke = "home", job = REPLY, ms = 0, result = "You ${when (answer) { KEPT -> "said done"; NOT_YET -> "said not yet"
            else -> "dropped" }} on Home: $question"))
    }

    /**
     * Records one answer to a nudge and moves the budget. Called by the runner for notification answers, and directly
     * by Home's Done and Later (Home's suggestions are not check-in messages, so they have no inbox event).
     * Synchronized, so the two can't overwrite each other's update.
     */
    @Synchronized
    fun answered(context: Context, outcome: String) {
        val s = Budget.after(budget(context), outcome)
        prefs(context).edit().putInt("budget", s.budget).putInt("acted", s.acted).putInt("missed", s.missed).apply()
    }

    /**
     * Turns check-ins on or off. On: the 3-hourly check-in is set and Nodel looks at its records now. Off: every timer
     * is removed and a run already going stops before posting; notifications already shown stay.
     */
    suspend fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("enabled", on).apply()
        if (on) start(context, "on:${System.currentTimeMillis()}") else {
            // Deleted, not paused: on again, the plan sets them afresh; what was already said can't be queued twice
            // (the outbox's keys are unique).
            db(context).deleteTimers()
            WorkManager.getInstance(context).cancelUniqueWork(TIMER_WORK)
        }
    }

    /**
     * When Nodel's process starts, and after "Delete everything": make sure the check-in is set, look at the records,
     * arm the next wake-up.
     *
     * @param why The plan event's id: by default one per hour, so process starts within the same hour look once;
     *   turning check-ins on passes its own, so it always looks.
     */
    suspend fun start(context: Context, why: String = "start:" + LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)) {
        if (!enabled(context)) return
        val now = System.currentTimeMillis()
        db(context).addTimer(LoopTimer(CHECKIN, SCHEDULE, PLAN, now + CHECKIN_EVERY_MS, everyMs = CHECKIN_EVERY_MS, label = "Check-in, every 3 hours"))
        offer(context, "app", why, PLAN)
        armNext(context)
    }

    /**
     * Writes an event to the inbox and starts the worker. Returns at once.
     *
     * @param source Where it came from, e.g. "note".
     * @param sourceId That source's id for it, e.g. "ready:212"; the same pair twice is kept once.
     * @param kind [PLAN], [FIRE], [REPLY] or [DISPATCH].
     * @param payload The kind's argument, e.g. a follow-up's key.
     * @param needs [RULES], or [PHONE_MODEL] for work that must wait for the foreground.
     * @return True if the event is new.
     */
    suspend fun offer(context: Context, source: String, sourceId: String, kind: String, payload: String = "", needs: String = RULES): Boolean {
        if (!enabled(context)) return false
        val added = db(context).offer(InboxEvent(source = source, sourceId = sourceId, kind = kind, payload = payload, needs = needs,
            createdAt = System.currentTimeMillis())) != -1L
        kick(context)
        return added
    }

    /**
     * Starts the one worker. Each kick appends one more run after any running one, so an event written while a run
     * ends is never left waiting; a run with nothing to do ends at once.
     */
    fun kick(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<LoopWorker>().build())
    }

    /**
     * Schedules one wake-up, for the earliest active timer or the earliest retry waiting for its backoff, replacing the
     * one before.
     */
    suspend fun armNext(context: Context) {
        val now = System.currentTimeMillis()
        val next = listOfNotNull(db(context).nextTimer()?.at, db(context).nextRetryAt(now)).minOrNull()
        val wm = WorkManager.getInstance(context)
        if (next == null || !enabled(context)) { wm.cancelUniqueWork(TIMER_WORK); return }
        val delay = (next - now).coerceAtLeast(0)
        wm.enqueueUniqueWork(TIMER_WORK, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<TimerWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build())
    }

    /**
     * Turns every due timer into an inbox event: a follow-up stops, a schedule moves to its next time. Then the
     * next wake-up is armed and the worker started.
     */
    suspend fun fireTimers(context: Context) {
        if (!enabled(context)) return
        val dao = db(context)
        val now = System.currentTimeMillis()
        // Not cancellable: arming the next wake-up replaces this very worker, and a timer half-handled would be lost.
        withContext(NonCancellable) {
            for (t in dao.dueTimers(now + EARLY_MS)) {
                dao.offer(InboxEvent(source = "timer", sourceId = "${t.key}@${t.at}", kind = t.job, payload = t.key, createdAt = now))
                val every = t.everyMs
                if (every != null) {
                    var next = t.at
                    while (next <= now + EARLY_MS) next += every
                    dao.putTimer(t.copy(at = next, firedAt = now))
                } else dao.putTimer(t.copy(active = false, firedAt = now))
            }
            kick(context)
            armNext(context)
        }
    }

    /** A timer this close to due is fired with the others, rather than with a wake-up of its own seconds later. */
    private const val EARLY_MS = 30_000L

    /** Sets a one-off wake-up to post what waits in the outbox at [at] (after quiet hours, or tomorrow's budget). */
    suspend fun dispatchAt(context: Context, at: LocalDateTime) {
        db(context).putTimer(LoopTimer(DISPATCH_KEY, FOLLOW_UP, DISPATCH, ms(at), label = "Show what waits"))
        armNext(context)
    }

    /**
     * Debug and demo: every follow-up is due in [delayMs] (now by default), so the evening-before and week-before
     * nudges can be seen today, with Nodel closed if the delay leaves time to close it.
     */
    suspend fun followUpsIn(context: Context, delayMs: Long = 0) {
        db(context).followUpsDueAt(System.currentTimeMillis() + delayMs)
        if (delayMs <= 0) fireTimers(context) else armNext(context)
    }

    /**
     * "Delete everything": the loop's events, timers, messages and runs go too, and check-ins still showing are
     * removed. The switch keeps its setting; call [start] afterwards to set the check-in again. Not on the main thread.
     */
    suspend fun clear(context: Context) {
        runCatching { db(context).postedNotifications().forEach { LoopNotifier.cancel(context, it) } }
        (database ?: LoopDatabase.create(context.applicationContext).also { database = it }).clearAllTables()
        prefs(context).edit().remove("budget").remove("acted").remove("missed").apply()
        WorkManager.getInstance(context).cancelUniqueWork(TIMER_WORK)
    }

    fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun startOfToday() = ms(LocalDate.now().atStartOfDay())

    internal fun log(msg: String) = Log.i(TAG, msg)
}

/** The loop's one worker: drains the inbox ([LoopRunner.drain]). WorkManager's unique name keeps it to one at a time. */
class LoopWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!Loop.enabled(applicationContext)) return Result.success()
        runCatching { LoopRunner(AppGraph.get(applicationContext)).drain() }.onFailure { Log.w(Loop.TAG, "run failed", it) }
        return Result.success()
    }
}

/** Wakes when the earliest timer is due and turns due timers into inbox events ([Loop.fireTimers]). */
class TimerWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { Loop.fireTimers(applicationContext) }.onFailure { Log.w(Loop.TAG, "timers failed", it) }
        return Result.success()
    }
}
