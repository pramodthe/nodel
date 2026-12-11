package app.nodel.agent.loop

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import app.nodel.AppGraph
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Does the loop's work: takes events from the inbox one at a time, runs the job each one is for, then lets the outbox
 * post what may go now.
 *
 * Every run reads Nodel's records fresh (documents, prescriptions, to-dos) instead of remembering them, and a message
 * is worded again just before it is posted, so it is never stale: dropped if its item was done or is gone, reworded
 * if a day passed while it waited. If the records can't be read, the run changes nothing and the next one
 * looks again. Each run is logged for "What check-ins did".
 */
class LoopRunner(private val graph: AppGraph) {
    private val context = graph.context
    private val dao = Loop.db(context)

    /**
     * Drains the inbox, posts what may go, and arms the next wake-up.
     *
     * Events that need the phone's model are left waiting unless Nodel is on screen. A failing event is tried 3 times in all,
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
        Loop.PLACE -> place(e.payload)
        Loop.DISPATCH -> "Looked at what waits to be shown"
        else -> "Unknown kind ${e.kind}: skipped"
    }

    /** Sets a follow-up for everything ahead, and removes follow-ups whose item is gone (if they never fired). */
    private suspend fun plan(): String {
        // A failure to read Plans never stops the other jobs: their records are Nodel's database, not memory.
        val promises = if (Loop.outcomesOn(context)) outcomes() ?: ", couldn't read your plans (the next check-in looks again)" else ""
        val items = items() ?: return "Couldn't read your records; nothing changed, the next check-in looks again"
        val now = LocalDateTime.now()
        val wanted = LoopRules.followUps(items, now)
        val learned = runCatching { learned(now) }.getOrDefault("")
        val goal = runCatching { goalWeek() }.onFailure { Loop.log("goal: ${it.javaClass.simpleName}") }.getOrDefault("")
        var added = 0
        // One already set keeps its key; it moves if its time changed (questions follow the hour the user answers).
        for (f in wanted) {
            if (dao.addTimer(LoopTimer(f.key, Loop.FOLLOW_UP, Loop.FIRE, Loop.ms(f.at), label = f.label)) != -1L) added++
            else dao.moveUnfired(f.key, Loop.ms(f.at))
        }
        val keys = wanted.map { it.key }.toSet()
        val gone = dao.timers().filter { it.kind == Loop.FOLLOW_UP && it.job == Loop.FIRE && it.key !in keys }.map { it.key }
        if (gone.isNotEmpty()) dao.deleteUnfired(gone)
        return "Looked at your documents and prescriptions: ${wanted.size} coming up" +
            (if (added > 0) ", $added new" else "") + (if (gone.isNotEmpty()) ", ${gone.size} no longer needed" else "") + promises + learned + goal
    }

    /**
     * Nodel's weekly look at its own goal ([LoopGoal]): on the first plan of a week, it scores how many promises were
     * closed in time and, below the aim, changes one thing in how it asks, or keeps or undoes the change it was trying.
     * Nothing while the user has stopped it.
     *
     * @return What changed, for the log ("; Nodel's goal: …"); "" when nothing did.
     */
    private suspend fun goalWeek(): String {
        if (!LoopGoalStore.on(context) || !Loop.outcomesOn(context)) return ""
        val (s, change) = LoopGoal.weekly(LoopGoalStore.load(context), LoopGoalStore.promises(graph.db.outcomes().all()), java.time.LocalDate.now())
        LoopGoalStore.save(context, s)
        change ?: return ""
        return "; Nodel's goal: " + when (change.action) { "on" -> "from today, ${change.lever.says} (${change.why})"
            "kept" -> "keeps \"${change.lever.says}\" (${change.why})"; else -> "undid \"${change.lever.says}\" (${change.why})" }
    }

    // What the answers taught, for the log: ", appointment reminders paused until Mon 21 Dec (…)", ", questions at 20:00 (…)".
    private suspend fun learned(now: LocalDateTime): String {
        val history = history(now)
        val day = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.UK)
        val paused = LoopLearning.pauses(history, now).joinToString("") { p ->
            ", ${LoopLearning.name(p.job)} paused until ${p.until.format(day)} (you swiped away or didn't answer 3 of the last 4)"
        }
        val hour = LoopLearning.askHour(history)
        return paused + if (hour != LoopRules.ASK_HOUR && Loop.outcomesOn(context)) ", questions at $hour:00, when you usually answer them" else ""
    }

    /** What was sent in the last 90 days, and what the user did with it. */
    private suspend fun history(now: LocalDateTime): List<LoopLearning.Sent> {
        val zone = java.time.ZoneId.systemDefault()
        fun time(ms: Long) = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), zone)
        return dao.sentSince(Loop.ms(now.minusDays(90))).map { LoopLearning.Sent(it.job, time(it.sentAt), it.outcome, it.outcomeAt?.let(::time)) }
    }

    /**
     * Works out which of the user's promises and deadlines to ask about, and which a later note or text shows done
     * ([FollowUpRules]), and keeps both in Nodel's database ([app.nodel.core.data.Outcome]): a question once, its
     * wording kept up to date; a "done" with the words that showed it. An answer the user gave is never overwritten,
     * except by a note that shows it done.
     *
     * @return What changed, for the log (", 2 to ask about, 1 done in a note"); null if Plans' records or the notes
     *     couldn't be read.
     */
    private suspend fun outcomes(): String? {
        // Memory's file can be locked for a few seconds as Nodel starts ("storage locked"): try three times.
        var read: FollowUpSource.Read? = null
        for (attempt in 1..3) {
            read = runCatching { FollowUpSource.read(graph) }.onFailure { Loop.log("plans unreadable: ${it.javaClass.simpleName}: ${it.message?.take(160)}") }.getOrNull()
            if (read != null) break
            if (attempt < 3) kotlinx.coroutines.delay(3_000L * attempt)
        }
        if (read == null) return null
        val dao = graph.db.outcomes()
        var asking = 0; var kept = 0
        // As of today: a note written after an item's day can show it done too.
        val decided = FollowUpRules.decide(read.items, read.said, asOf = java.time.LocalDate.now(), ticked = read.ticked)
        val (carried, removed) = edited(read, decided)
        for ((key, d) in decided) {
            val item = read.items.first { it.id == key }
            val row = app.nodel.core.data.Outcome(key = key, kind = item.kind.name.lowercase(), question = "", person = item.person,
                due = item.due?.toString(), source = item.source, sentence = item.sentence, written = item.written.toString(), askOn = "")
            when (d) {
                is FollowUpRules.Decision.Ask -> {
                    if (dao.insert(row.copy(question = d.question, askOn = d.on.toString())) == -1L) {
                        dao.reword(key, d.question, d.on.toString(), item.sentence)
                        // Done only because of a to-do that was opened again: not done any more.
                        dao.untick(key)
                    } else asking++
                }
                is FollowUpRules.Decision.Kept -> {
                    val how = when { d.source.startsWith("audit-") -> "message"; d.source.startsWith("todo-") -> "todo"; else -> "note" }
                    val had = dao.get(key)
                    if (had == null) {
                        // Never asked, so no question: what it was is its sentence.
                        dao.insert(row.copy(askOn = FollowUpRules.askOn(item).toString(),
                            answer = Loop.KEPT, answerAt = System.currentTimeMillis(), how = how, evidence = d.text, evidenceDate = d.date.toString()))
                        kept++
                    } else if (had.answer != Loop.KEPT) {
                        dao.answer(key, Loop.KEPT, System.currentTimeMillis(), how, d.text, d.date.toString()); kept++
                    }
                }
                else -> Unit
            }
        }
        return (if (asking > 0) ", $asking promise${if (asking == 1) "" else "s"} to ask about" else "") +
            (if (kept > 0) ", $kept done in a note" else "") +
            (if (carried > 0) ", $carried kept its answer after its note was edited" else "") +
            (if (removed > 0) ", $removed gone from its note" else "")
    }

    /**
     * Follows edited notes: an outcome whose sentence left its note (as the note's text is now, in Nodel's database) is
     * moved to the new sentence that continues it ([FollowUpRules.carried]), keeping its answer and askings, or removed
     * when nothing does or the note is gone. An outcome whose sentence is still in its note is never touched, even if
     * Plans' records lack it for now (a rebuild part way), and nor is one from a text.
     *
     * @return How many were moved, and how many removed.
     */
    private suspend fun edited(read: FollowUpSource.Read, decided: Map<String, FollowUpRules.Decision>): Pair<Int, Int> {
        val dao = graph.db.outcomes()
        val rows = dao.all()
        val have = rows.map { it.key }.toSet()
        fun norm(s: String) = s.lowercase().replace('’', '\'').replace(Regex("\\s+"), " ").trim()
        val gone = rows.filter { o ->
            val note = o.source.removePrefix("doc:")
            if (o.key in decided || !note.startsWith("note-")) return@filter false
            val text = read.texts[note] ?: return@filter true
            o.sentence.isNotBlank() && !norm(text).contains(norm(o.sentence))
        }
        if (gone.isEmpty()) return 0 to 0
        val fresh = read.items.filter { it.id !in have && decided[it.id].let { d -> d is FollowUpRules.Decision.Ask || d is FollowUpRules.Decision.Kept } }
        val priors = gone.mapNotNull { o ->
            runCatching { FollowUpRules.Kind.valueOf(o.kind.uppercase()) }.getOrNull()?.let { FollowUpRules.Prior(o.key, o.source, it, o.sentence) }
        }
        val carry = FollowUpRules.carried(priors, fresh)
        for ((id, from) in carry) {
            val item = fresh.first { it.id == id }
            dao.rekey(from, id, item.sentence, item.due?.toString())
        }
        val removed = gone.filter { it.key !in carry.values }
        removed.forEach { dao.delete(it.key) }
        return carry.size to removed.size
    }

    /** A follow-up is due: queue its message, or nothing if its item was done or is gone. Throws (to retry) if unreadable. */
    private suspend fun fire(key: String): String {
        val items = items() ?: throw IllegalStateException("records unreadable")
        if (LoopRules.job(key) in items.paused) return "Not sent: ${LoopLearning.name(LoopRules.job(key))} are paused"
        val m = LoopRules.message(key, items, LocalDateTime.now()) ?: return "Nothing to say: done or gone since it was set"
        val id = dao.queue(OutboxMessage(key = m.key, job = m.job, title = m.title, text = m.text, actLabel = m.actLabel, act = m.act,
            actTitle = m.actTitle, why = m.why, createdAt = System.currentTimeMillis()))
        return if (id == -1L) "Already said: ${m.title}" else "Queued: ${m.title}"
    }

    /**
     * The user arrived at a place ([e.payload] its id, from places/PlaceFences): what's due there, if anything, is queued
     * now ([app.nodel.places.PlaceRules]), once a day per place, within check-ins' quiet hours and budget.
     */
    private suspend fun place(payload: String): String {
        val p = graph.db.places().get(payload.toLongOrNull() ?: return "Bad place: $payload") ?: return "That place was removed"
        val items = items() ?: throw IllegalStateException("records unreadable")
        if (Loop.PLACE in items.paused) return "Not sent: place reminders are paused"
        val todos = graph.db.actions().open().map { it.text }
        val m = app.nodel.places.PlaceRules.message(p.id, p.name, items, todos, LocalDateTime.now()) ?: return "At ${p.name}: nothing due there"
        val id = dao.queue(OutboxMessage(key = m.key, job = m.job, title = m.title, text = m.text, actLabel = m.actLabel, act = m.act,
            actTitle = m.actTitle, why = m.why, createdAt = System.currentTimeMillis()))
        return if (id == -1L) "Already said at ${p.name} today" else "Queued: ${m.title}"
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
        // Done, Not yet and Drop it are answers to a follow-up question: kept with it, and the user engaged.
        if (outcome in Loop.ANSWERS) recorded.mapNotNull { dao.message(it)?.key?.let(LoopRules::outcomeKey) }
            .forEach { graph.db.outcomes().answer(it, outcome, at, "checkin", null, null) }
        Loop.answered(context, if (outcome in Loop.ANSWERS) Loop.ACTED else outcome)
        val titles = recorded.mapNotNull { dao.message(it)?.title }.joinToString(" · ").ifBlank { "a message" }
        return "You ${when (outcome) { Loop.ACTED -> "opened"; Loop.LATER -> "put off"; Loop.KEPT -> "said done"
            Loop.NOT_YET -> "said not yet"; Loop.DROPPED -> "dropped"; else -> "dismissed" }}: $titles" +
            " · ${Loop.budget(context).budget} a day now"
    }

    /**
     * Posts what may go now (quiet hours, budget, merging), worded for now, and sets a wake-up for the rest. Removes
     * messages whose item is gone. Does nothing if the records can't be read or Nodel may not post notifications; the
     * next check-in, or Nodel coming on screen, tries again.
     */
    private suspend fun dispatch() {
        val queued = dao.queued()
        if (queued.isEmpty()) return
        val items = items() ?: return
        val now = LocalDateTime.now()
        val r = LoopRules.refresh(queued, items, now)
        if (r.stale.isNotEmpty()) {
            dao.deleteQueued(r.stale.map { it.id })
            val (paused, gone) = r.stale.partition { it.job in items.paused }
            if (gone.isNotEmpty()) log("Dropped ${gone.size}: done or gone before it was shown")
            if (paused.isNotEmpty()) log("Dropped ${paused.size}: " + paused.map { LoopLearning.name(it.job) }.distinct().joinToString(" and ") + " are paused")
        }
        if (r.current.isEmpty()) return
        if (!LoopNotifier.canNotify(context)) {
            logOnce("Not sent: notifications are off for Nodel")
            return
        }
        val d = Pacing.decide(r.current, now, System.currentTimeMillis(), dao.notificationsSince(Loop.startOfToday()), Loop.budget(context).budget,
            questionsFirst = LoopGoal.Lever.QUESTIONS_FIRST in items.levers)
        if (d.post.isNotEmpty()) {
            d.post.forEach { m -> dao.update(m) }
            val notification = LoopNotifier.post(context, d.post) ?: return logOnce("Not sent: notifications are off for Nodel")
            dao.sent(d.post.map { it.id }, System.currentTimeMillis(), notification)
            d.post.mapNotNull { LoopRules.outcomeKey(it.key) }.forEach { graph.db.outcomes().asked(it, System.currentTimeMillis()) }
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
     * Nodel's records the jobs look at, read now: appointments in documents, repeats on prescriptions, open to-dos, and
     * the follow-up questions [outcomes] keeps.
     *
     * @return The records; null if any of them couldn't be read (so a failed read is never taken for "nothing ahead").
     */
    private suspend fun items(): LoopRules.Items? = withContext(Dispatchers.IO) {
        runCatching {
            val todos = graph.db.actions().open()
            val appointments = graph.db.docs().stored().mapNotNull { d ->
                val at = d.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
                LoopRules.Appointment(d.noteId, d.appointmentWhat ?: d.title ?: "Appointment", at, d.type, d.title)
            }.distinctBy { it.noteId to it.at }
            val repeats = graph.medicines.current().mapNotNull { c ->
                val due = c.med.repeatDue ?: c.med.runsOut ?: return@mapNotNull null
                val ordered = todos.any { t -> t.text.contains(c.med.name, ignoreCase = true) && ORDER.containsMatchIn(t.text) }
                LoopRules.Repeat(c.med.key, c.med.name, due, ordered, c.pharmacy)
            }
            val zone = java.time.ZoneId.systemDefault()
            val asks = if (!Loop.outcomesOn(context)) emptyList() else graph.db.outcomes().all().filter { it.question.isNotEmpty() }.map { o ->
                LoopRules.Ask(o.key, o.question, o.sentence, java.time.LocalDate.parse(o.written), java.time.LocalDate.parse(o.askOn), o.asks,
                    o.answer, o.answerAt?.let { LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), zone) },
                    o.askedAt?.let { LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), zone) })
            }
            // What the answers taught: kinds paused, and the hour questions are asked.
            val history = history(LocalDateTime.now())
            // The user's goals as they stand this week (rules over Nodel's records, no model).
            val goals = graph.db.goals().all().takeIf { it.isNotEmpty() }?.let { all ->
                val today = java.time.LocalDate.now()
                val r = app.nodel.goals.GoalRecords(graph).read(today.minusDays(35), today)
                all.map { g -> app.nodel.goals.GoalRules.progress(g, r, today).let { p ->
                    LoopRules.GoalState(g.id, p.title, p.line, p.met, p.behind, p.canStillMake, weekly = g.kind in setOf("steps", "notes", "todos", "contact"))
                } }
            }.orEmpty()
            LoopRules.Items(appointments, repeats, asks, LoopLearning.pauses(history, LocalDateTime.now()).map { it.job }.toSet(),
                LoopLearning.askHour(history), goals, LoopGoalStore.levers(context))
        }.onFailure { Loop.log("records unreadable: ${it.javaClass.simpleName}") }.getOrNull()
    }

    private companion object {
        /** How long a run may hold an event before another run can take it (a crash leaves it waiting this long). */
        const val LEASE_MS = 2 * 60_000L
        val ORDER = Regex("(?i)\\b(order|repeat|refill|collect)\\b")
    }
}
