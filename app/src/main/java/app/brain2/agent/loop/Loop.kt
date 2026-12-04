package app.brain2.agent.loop

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.brain2.AppGraph
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Brain2's always-on loop (agent-v2.md §3.8, R38): Brain2 sleeps, wakes for a short run when something happens, saves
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
    const val TAG = "Brain2Loop"

    // Event kinds.
    /** Look at Brain2's records and set follow-ups. */
    const val PLAN = "plan"
    /** A follow-up is due: say something, or nothing. */
    const val FIRE = "fire"
    /** The user answered a message. */
    const val REPLY = "reply"
    /** Only post what waits in the outbox. */
    const val DISPATCH = "dispatch"
    /** Think ahead about one new item (agent-v2.md §3.9). */
    const val THINK = "think"
    /** Connect a new note with what memory holds into one gentle question (agent-v2.md §3.10). */
    const val CONNECT = "connect"
    /** Answers to Connect the dots' question; recorded as a note so memory learns them. */
    const val YES = "yes"
    const val NO = "no"
    /** The most notes Connect the dots looks at in a day (each is a few cloud requests). */
    const val CONNECT_PER_DAY = 12
    /** Look ahead at tomorrow's plans with today's information from Google Search (agent-v2.md §3.9). */
    const val LOOK = "look"
    /** The evening look-ahead's schedule: every day at [LOOK_HOUR] on the phone's clock. */
    const val LOOKAHEAD = "lookahead"
    /** An offline evening look-ahead's second try. */
    const val LOOK_AGAIN = "lookahead-again"
    const val LOOK_HOUR = 18

    // What an event needs.
    const val RULES = "rules"
    /**
     * Waits until Brain2 is on screen before using the phone's model (a rule from when it was Gemini Nano, which AICore
     * refused in the background; Qwen has no such limit, but the rule stays until it is tested on the phone).
     */
    const val PHONE_MODEL = "phone_model"
    /** Calls the cloud model (names hidden); runs in the background too, retried while offline. */
    const val CLOUD = "cloud"

    const val FOLLOW_UP = "follow_up"
    const val SCHEDULE = "schedule"
    const val INFORM = "inform"
    const val ALERT = "alert"
    const val ACTED = "acted"
    const val LATER = "later"
    const val IGNORED = "ignored"

    /** The repeating check-in: every 3 hours, look for anything new (R34.7). */
    const val CHECKIN = "checkin"
    const val CHECKIN_EVERY_MS = 3 * 60 * 60_000L
    /** The one-off wake-up that posts what waits in the outbox. */
    const val DISPATCH_KEY = "dispatch"

    private const val WORK = "brain2-loop"
    private const val TIMER_WORK = "brain2-loop-timer"
    private const val PREFS = "loop"

    @Volatile private var database: LoopDatabase? = null

    /** The loop's database, opened once per process. */
    fun db(context: Context): LoopDao = (database ?: synchronized(this) {
        database ?: LoopDatabase.create(context.applicationContext).also { database = it }
    }).loop()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Returns true if the user turned on check-ins. */
    fun enabled(context: Context) = prefs(context).getBoolean("enabled", false)

    /** Returns true if check-ins are on and so is Think ahead (the cloud model looks at each new thing). */
    fun thinkEnabled(context: Context) = enabled(context) && prefs(context).getBoolean("think", false)

    /** Turns Think ahead on or off. On: the items already ahead are looked at now. Needs check-ins on to run. */
    suspend fun setThink(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("think", on).apply()
        if (on) { lookSchedule(context); offer(context, "app", "think-on:${System.currentTimeMillis()}", PLAN) }
        else {
            // Off means off: no evening look, and nothing it thought of is posted any more.
            db(context).deleteTimers(LOOKAHEAD); db(context).deleteTimers(LOOK_AGAIN)
            db(context).deleteQueuedJobs(listOf(THINK, LOOK)); armNext(context)
        }
    }

    /** An offline look-ahead tries again at [at] (Think ahead's LOOK, once). */
    suspend fun lookAgainAt(context: Context, at: LocalDateTime) {
        db(context).putTimer(LoopTimer(LOOK_AGAIN, FOLLOW_UP, LOOK, ms(at), label = "Look ahead again (was offline)"))
        armNext(context)
    }

    /** Returns the next [LOOK_HOUR]:00 on the phone's clock after [now], whatever the clocks did meanwhile. */
    fun nextLookAt(now: LocalDateTime): LocalDateTime =
        now.toLocalDate().atTime(LOOK_HOUR, 0).let { if (it.isAfter(now)) it else it.plusDays(1) }

    /** Sets the evening look-ahead (every day at 18:00 on the phone's clock) if Think ahead is on and it isn't set yet. */
    private suspend fun lookSchedule(context: Context) {
        // It searches the web, and there is no search tool today (see WEB_SEARCH_AVAILABLE).
        if (!thinkEnabled(context) || !app.brain2.agent.general.WEB_SEARCH_AVAILABLE) return
        db(context).addTimer(LoopTimer(LOOKAHEAD, SCHEDULE, LOOK, ms(nextLookAt(LocalDateTime.now())), everyMs = 24 * 60 * 60_000L,
            label = "Look ahead at tomorrow, every evening"))
        armNext(context)
    }

    /** Today's notification budget and the answers that move it (D8). */
    fun budget(context: Context) = prefs(context).let { Budget.State(it.getInt("budget", Budget.START), it.getInt("acted", 0), it.getInt("missed", 0)) }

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
     * Turns check-ins on or off. On: the 3-hourly check-in is set and Brain2 looks at its records now. Off: every timer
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
     * When Brain2's process starts, and after "Delete everything": make sure the check-in is set, look at the records,
     * arm the next wake-up.
     *
     * @param why The plan event's id: by default one per hour, so process starts within the same hour look once;
     *   turning check-ins on passes its own, so it always looks.
     */
    suspend fun start(context: Context, why: String = "start:" + LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)) {
        if (!enabled(context)) return
        val now = System.currentTimeMillis()
        db(context).addTimer(LoopTimer(CHECKIN, SCHEDULE, PLAN, now + CHECKIN_EVERY_MS, everyMs = CHECKIN_EVERY_MS, label = "Check-in, every 3 hours"))
        lookSchedule(context)
        offer(context, "app", why, PLAN)
        armNext(context)
    }

    /**
     * Writes an event to the inbox and starts the worker (R38.1). Returns at once.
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
     * Turns every due timer into an inbox event (R38.3): a follow-up stops, a schedule moves to its next time. Then the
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
                // The evening look is at 18:00 on the phone's clock: worked out again, so a clock change doesn't move it.
                if (t.key == LOOKAHEAD) dao.putTimer(t.copy(at = ms(nextLookAt(LocalDateTime.now().plusMinutes(1))), firedAt = now))
                else if (every != null) {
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
     * nudges can be seen today, with Brain2 closed if the delay leaves time to close it.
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
