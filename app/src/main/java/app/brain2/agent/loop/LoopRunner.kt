package app.brain2.agent.loop

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import app.brain2.AppGraph
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Does the loop's work: takes events from the inbox one at a time, runs the job each one is for, then lets the outbox
 * post what may go now (agent-v2.md §3.8).
 *
 * Every run reads Brain2's records fresh (documents, prescriptions, to-dos) instead of remembering them, and a message
 * is worded again just before it is posted, so it is never stale: dropped if its item was done or is gone, reworded
 * if a day passed while it waited (R38.6). If the records can't be read, the run changes nothing and the next one
 * looks again. Each run is logged for "What check-ins did" (R38.9).
 */
class LoopRunner(private val graph: AppGraph) {
    private val context = graph.context
    private val dao = Loop.db(context)

    /**
     * Drains the inbox, posts what may go, and arms the next wake-up.
     *
     * Events that need the phone's model are left waiting unless Brain2 is on screen. A failing event is tried 3 times in all,
     * 1 and then 2 minutes apart (a wake-up is set for each retry), then marked failed. Not limited in count: it runs
     * until nothing runnable is left.
     */
    suspend fun drain() {
        val foreground = withContext(Dispatchers.Main) {
            ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        while (Loop.enabled(context)) {
            val now = System.currentTimeMillis()
            val e = dao.runnable(now).firstOrNull { it.needs != Loop.PHONE_MODEL || foreground } ?: break
            if (dao.claim(e.id, now, now + LEASE_MS) == 0) continue
            val started = System.nanoTime()
            val result = runCatching { handle(e) }
            val ms = (System.nanoTime() - started) / 1_000_000
            result.onSuccess { said ->
                dao.finish(e.id, "done", System.currentTimeMillis())
                // A wake-up only to post what waits says nothing itself; the outbox logs what it posts or why it waits.
                if (e.kind != Loop.DISPATCH) dao.log(LoopRun(at = now, woke = e.source, job = e.kind, result = said, ms = ms))
            }.onFailure { t ->
                if (e.attempts + 1 >= 3) dao.finish(e.id, "failed", System.currentTimeMillis(), t.javaClass.simpleName)
                else dao.retry(e.id, System.currentTimeMillis() + 60_000L * (e.attempts + 1), t.javaClass.simpleName)
                dao.log(LoopRun(at = now, woke = e.source, job = e.kind, result = "Failed: ${t.javaClass.simpleName}", ms = ms))
            }
            Loop.log("${e.source} ${e.kind}: ${if (result.isSuccess) "done" else "failed"} in $ms ms")
        }
        if (Loop.enabled(context)) dispatch()
        Loop.armNext(context)
        // Finished events are kept a week (enough to de-duplicate a late delivery); the run log 30 days.
        val day = 24 * 60 * 60_000L
        dao.pruneEvents(System.currentTimeMillis() - 7 * day); dao.pruneRuns(System.currentTimeMillis() - 30 * day)
    }

    /** Runs one event's job. Returns what it did, in words, for the log; throws to be retried. */
    private suspend fun handle(e: InboxEvent): String = when (e.kind) {
        Loop.PLAN -> plan()
        Loop.FIRE -> fire(e.payload)
        Loop.REPLY -> reply(e.payload)
        Loop.DISPATCH -> "Looked at what waits to be shown"
        else -> "Unknown kind ${e.kind}: skipped"
    }

    /** Sets a follow-up for everything ahead, and removes follow-ups whose item is gone (if they never fired). */
    private suspend fun plan(): String {
        val items = items() ?: return "Couldn't read your records; nothing changed, the next check-in looks again"
        val now = LocalDateTime.now()
        val wanted = LoopRules.followUps(items, now)
        var added = 0
        for (f in wanted) if (dao.addTimer(LoopTimer(f.key, Loop.FOLLOW_UP, Loop.FIRE, Loop.ms(f.at), label = f.label)) != -1L) added++
        val keys = wanted.map { it.key }.toSet()
        val gone = dao.timers().filter { it.kind == Loop.FOLLOW_UP && it.job == Loop.FIRE && it.key !in keys }.map { it.key }
        if (gone.isNotEmpty()) dao.deleteUnfired(gone)
        return "Looked at your documents and prescriptions: ${wanted.size} coming up" +
            (if (added > 0) ", $added new" else "") + (if (gone.isNotEmpty()) ", ${gone.size} no longer needed" else "")
    }

    /** A follow-up is due: queue its message, or nothing if its item was done or is gone. Throws (to retry) if unreadable. */
    private suspend fun fire(key: String): String {
        val items = items() ?: throw IllegalStateException("records unreadable")
        val m = LoopRules.message(key, items, LocalDateTime.now()) ?: return "Nothing to say: done or gone since it was set"
        val id = dao.queue(OutboxMessage(key = m.key, job = m.job, title = m.title, text = m.text, actLabel = m.actLabel, act = m.act,
            actTitle = m.actTitle, why = m.why, createdAt = System.currentTimeMillis()))
        return if (id == -1L) "Already said: ${m.title}" else "Queued: ${m.title}"
    }

    /**
     * The user answered a notification ("4,5|later"): the answer is recorded for each of its messages once, and moves
     * the budget once (decision 16 counts notifications, not the messages merged into them).
     */
    private suspend fun reply(payload: String): String {
        val ids = payload.substringBefore('|').split(',').mapNotNull { it.trim().toLongOrNull() }
        val outcome = payload.substringAfter('|', "")
        if (ids.isEmpty() || outcome.isBlank()) return "Bad reply"
        val at = System.currentTimeMillis()
        val recorded = ids.filter { dao.outcome(it, outcome, at) > 0 }
        if (recorded.isEmpty()) return "Answer already recorded"
        Loop.answered(context, outcome)
        val titles = recorded.mapNotNull { dao.message(it)?.title }.joinToString(" · ").ifBlank { "a message" }
        return "You ${when (outcome) { Loop.ACTED -> "opened"; Loop.LATER -> "put off"; else -> "dismissed" }}: $titles" +
            " · ${Loop.budget(context).budget} a day now"
    }

    /**
     * Posts what may go now (quiet hours, budget, merging), worded for now, and sets a wake-up for the rest. Removes
     * messages whose item is gone. Does nothing if the records can't be read or Brain2 may not post notifications; the
     * next check-in, or Brain2 coming on screen, tries again.
     */
    private suspend fun dispatch() {
        val queued = dao.queued()
        if (queued.isEmpty()) return
        val items = items() ?: return
        val now = LocalDateTime.now()
        val r = LoopRules.refresh(queued, items, now)
        if (r.stale.isNotEmpty()) {
            dao.deleteQueued(r.stale.map { it.id })
            log("Dropped ${r.stale.size}: done or gone before it was shown")
        }
        if (r.current.isEmpty()) return
        if (!LoopNotifier.canNotify(context)) {
            logOnce("Not sent: notifications are off for Nodel")
            return
        }
        val d = Pacing.decide(r.current, now, System.currentTimeMillis(), dao.notificationsSince(Loop.startOfToday()), Loop.budget(context).budget)
        if (d.post.isNotEmpty()) {
            d.post.forEach { m -> dao.update(m) }
            val notification = LoopNotifier.post(context, d.post) ?: return logOnce("Not sent: notifications are off for Nodel")
            dao.sent(d.post.map { it.id }, System.currentTimeMillis(), notification)
            log("Sent: " + d.post.joinToString(" · ") { it.title })
        }
        if (r.current.size == d.post.size) return
        val at = d.retryAt ?: return
        // Logged once per new waiting time, not on every wake-up while it waits; "again now" needs no log.
        val already = dao.timers().any { it.key == Loop.DISPATCH_KEY && it.at == Loop.ms(at) }
        Loop.dispatchAt(context, at)
        if (!already && at.isAfter(now)) log("Waiting until ${at.toLocalTime().withSecond(0).withNano(0)}" +
            (if (at.toLocalDate() != now.toLocalDate()) " tomorrow" else "") + ": " +
            if (Pacing.quiet(now)) "quiet hours" else "today's ${Loop.budget(context).budget} already sent")
    }

    private suspend fun log(result: String) =
        dao.log(LoopRun(at = System.currentTimeMillis(), woke = "outbox", job = Loop.DISPATCH, result = result, ms = 0))

    /** Logs [result] unless it is already the latest line (a state that repeats on every wake-up). */
    private suspend fun logOnce(result: String) {
        if (dao.runs(1).firstOrNull()?.result != result) log(result)
    }

    /**
     * Brain2's records the jobs look at, read now: appointments in documents, repeats on prescriptions, open to-dos.
     *
     * @return The records; null if any of them couldn't be read (so a failed read is never taken for "nothing ahead").
     */
    private suspend fun items(): LoopRules.Items? = withContext(Dispatchers.IO) {
        runCatching {
            val todos = graph.db.actions().open()
            val appointments = graph.db.docs().stored().mapNotNull { d ->
                val at = d.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
                LoopRules.Appointment(d.noteId, d.appointmentWhat ?: d.title ?: "Appointment", at, d.type)
            }.distinctBy { it.noteId to it.at }
            val repeats = graph.medicines.current().mapNotNull { c ->
                val due = c.med.repeatDue ?: c.med.runsOut ?: return@mapNotNull null
                val ordered = todos.any { t -> t.text.contains(c.med.name, ignoreCase = true) && ORDER.containsMatchIn(t.text) }
                LoopRules.Repeat(c.med.key, c.med.name, due, ordered)
            }
            LoopRules.Items(appointments, repeats)
        }.onFailure { Loop.log("records unreadable: ${it.javaClass.simpleName}") }.getOrNull()
    }

    private companion object {
        /** How long a run may hold an event before another run can take it (a crash leaves it waiting this long). */
        const val LEASE_MS = 2 * 60_000L
        val ORDER = Regex("(?i)\\b(order|repeat|refill|collect)\\b")
    }
}
