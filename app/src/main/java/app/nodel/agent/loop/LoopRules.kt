package app.nodel.agent.loop

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * What the loop's first jobs decide, as plain functions of Nodel's records and the time.
 *
 * Rules only: no model, nothing sent, so they run in the background (the phone's model is used only in the foreground) and are tested
 * with a fake clock. Three jobs: the evening before an appointment found in a document, a week before a
 * prescription's repeat is due, and the day after one of the user's promises or deadlines was due, a question whether
 * it was done ([FollowUpRules] picks which, and when).
 */
object LoopRules {
    /** An appointment a document mentions, e.g. a clinic letter's blood test. [type] is the document's type, e.g. "medical". */
    data class Appointment(val noteId: Long, val what: String, val at: LocalDateTime, val type: String?, val title: String? = null)

    /** A medicine's next repeat. [ordered] is true when an open to-do already says to order it. */
    data class Repeat(val key: String, val name: String, val due: LocalDate, val ordered: Boolean, val pharmacy: String? = null)

    /**
     * A follow-up question about one of the user's promises or deadlines, with what has happened since.
     *
     * @property key The item's key (an [app.nodel.core.data.Outcome]'s).
     * @property askOn The day the rules chose to ask; [asks] how many times it was asked; [answer] "kept", "not_yet",
     *     "dropped" or null; [answeredAt] when; [askedAt] when it was last asked.
     */
    data class Ask(val key: String, val question: String, val sentence: String, val written: LocalDate, val askOn: LocalDate,
                   val asks: Int, val answer: String?, val answeredAt: LocalDateTime?, val askedAt: LocalDateTime? = null)

    /**
     * A goal of the user's as it stands this week ([app.nodel.goals.GoalRules.progress]).
     *
     * @property line Where it stands, e.g. "1 of 3 notes so far".
     * @property weekly True for a goal counted by the week (steps, notes, to-dos, keeping in touch): only those are
     *     nudged, since "there's still time this week" means nothing for the share of promises kept or a saving's day.
     */
    data class GoalState(val id: Long, val title: String, val line: String, val met: Boolean, val behind: Boolean, val canStillMake: Boolean,
                         val weekly: Boolean = true)

    /**
     * Everything the jobs look at, read fresh for every run.
     *
     * @property paused Kinds not sent for now, e.g. "appointment" ([LoopLearning.pauses]).
     * @property askHour The hour questions are asked ([LoopLearning.askHour]), e.g. 20.
     * @property goals The user's goals as they stand this week.
     * @property levers What Nodel changed in how it asks, to keep its own goal ([LoopGoal]).
     */
    data class Items(val appointments: List<Appointment> = emptyList(), val repeats: List<Repeat> = emptyList(),
                     val asks: List<Ask> = emptyList(), val paused: Set<String> = emptySet(), val askHour: Int = ASK_HOUR,
                     val goals: List<GoalState> = emptyList(), val levers: Set<LoopGoal.Lever> = emptySet())

    /** A follow-up to set: wake at [at] for the item [key] names. [label] says what it's for, e.g. "Blood test, Fri 4 Dec". */
    data class FollowUp(val key: String, val at: LocalDateTime, val label: String = "")

    /** A message for the outbox. [act] uses Home's suggestion format, so its button opens the same preview. */
    data class Message(
        val key: String, val job: String, val title: String, val text: String,
        val actLabel: String, val act: String, val actTitle: String, val why: String,
    )

    /** The evening before an appointment: 18:00. */
    const val EVENING = 18
    /** How long a place reminder may wait to be shown (quiet hours, the budget) before the user has moved on. */
    const val PLACE_MS = 60 * 60_000L
    /** How many days before a repeat is due Nodel nudges. */
    const val REPEAT_DAYS = 7L
    /** The hour a follow-up question is asked until the user's answers say another ([LoopLearning.askHour]). */
    const val ASK_HOUR = 9
    /** A follow-up question is asked at most this many times: once, and once more 3 days after "Not yet". */
    const val MAX_ASKS = 2
    const val AGAIN_DAYS = 3L
    /** Never asked more than this many days after its day: by then it's history, not a loop to close. */
    const val STALE_DAYS = 21L
    /** A goal behind but still possible is nudged once a week, from Thursday at 18:00, until Saturday ends. */
    val GOAL_DAY: java.time.DayOfWeek = java.time.DayOfWeek.THURSDAY
    const val GOAL_HOUR = 18

    /** Returns the key of the follow-up for [a], e.g. "appointment:158:2026-12-04T09:15". */
    fun key(a: Appointment) = "appointment:${a.noteId}:${a.at}"

    /** Returns the key of the follow-up for [r], e.g. "repeat:levetiracetam:2026-12-18". */
    fun key(r: Repeat) = "repeat:${r.key}:${r.due}"

    /** Returns the key of the nudge about goal [id] in the week starting [monday], e.g. "goal:3:2026-12-07". */
    fun goalKey(id: Long, monday: LocalDate) = "goal:$id:$monday"

    private fun monday(now: LocalDateTime): LocalDate = now.toLocalDate().minusDays((now.dayOfWeek.value - 1).toLong())

    // The goal to nudge about this week, if any: the first one behind that can still be made, between Thursday 18:00
    // and the end of Saturday. One a week at most, so goals never crowd out the rest.
    private fun goalNudge(items: Items, now: LocalDateTime): Pair<GoalState, LocalDateTime>? {
        val monday = monday(now)
        if (now.toLocalDate().isAfter(monday.plusDays(5))) return null
        val g = items.goals.firstOrNull { it.weekly && !it.met && it.behind && it.canStillMake } ?: return null
        return g to maxOf(monday.plusDays((GOAL_DAY.value - 1).toLong()).atTime(GOAL_HOUR, 0), now)
    }

    /** Returns the key of the [n]th asking of [a], e.g. "outcome:PROMISE:note-37:1a2b3c4d:2026-11-22#1". */
    fun key(a: Ask, n: Int) = "outcome:${a.key}#$n"

    /** The outcome key in a follow-up's key, e.g. "PROMISE:note-37:1a2b3c4d:2026-11-22"; null if it isn't a question. */
    fun outcomeKey(followUp: String): String? = followUp.takeIf { it.startsWith("outcome:") }?.removePrefix("outcome:")?.substringBeforeLast('#')

    /**
     * Returns which asking of [a] is due next (1 or 2), or null when none: answered done or dropped, asked twice,
     * waiting for an answer, or too long after its day.
     *
     * @param levers What Nodel's goal turned on: with [LoopGoal.Lever.ASK_AGAIN], a question asked once and never
     *     answered is asked a second time.
     */
    fun nextAsking(a: Ask, today: LocalDate, levers: Set<LoopGoal.Lever> = emptySet()): Int? = when {
        a.answer == Loop.KEPT || a.answer == Loop.DROPPED || a.asks >= MAX_ASKS -> null
        today.isAfter(a.askOn.plusDays(STALE_DAYS)) -> null
        a.asks == 0 && a.answer == null -> 1
        a.asks == 1 && a.answer == Loop.NOT_YET -> 2
        a.asks == 1 && a.answer == null && LoopGoal.Lever.ASK_AGAIN in levers && a.askedAt != null -> 2
        else -> null
    }

    /** The kind of message a follow-up's key is for, e.g. "appointment" for "appointment:158:2026-12-04T09:15". */
    fun job(key: String): String = when {
        key.startsWith("appointment:") -> "appointment"
        key.startsWith("repeat:") -> "repeat"
        key.startsWith("outcome:") -> Loop.OUTCOME
        key.startsWith("place:") -> Loop.PLACE
        else -> key.substringBefore(':')
    }

    /**
     * Returns the follow-ups to set for [items]: each appointment still ahead at 18:00 the day before, each repeat not
     * yet ordered at 9:00 a week before it's due, each question at [Items.askHour] on its day. One already past its time
     * but whose item is still ahead is due now. None of a kind that is paused ([Items.paused]).
     *
     * @param items Nodel's records, read now.
     * @param now The phone's time.
     * @return One follow-up per item, at most; empty if nothing is ahead.
     */
    fun followUps(items: Items, now: LocalDateTime): List<FollowUp> {
        val appointments = items.appointments.filter { it.at.isAfter(now) }.map { a ->
            FollowUp(key(a), maxOf(a.at.toLocalDate().minusDays(1).atTime(EVENING, 0), now), "${a.what}, ${a.at.format(DAY)}")
        }
        val repeats = items.repeats.filter { !it.ordered && !it.due.isBefore(now.toLocalDate()) }.map { r ->
            FollowUp(key(r), maxOf(r.due.minusDays(REPEAT_DAYS).atTime(9, 0), now), "${r.name} repeat, due ${r.due.format(DAY)}")
        }
        val asks = items.asks.mapNotNull { a ->
            val n = nextAsking(a, now.toLocalDate(), items.levers) ?: return@mapNotNull null
            val day = askDay(a, n, now.toLocalDate(), items.levers)
            FollowUp(key(a, n), maxOf(day.atTime(items.askHour, 0), now), a.question)
        }
        val goal = goalNudge(items, now)?.let { (g, at) -> FollowUp(goalKey(g.id, monday(now)), at, g.title) }
        return (appointments + repeats + asks + listOfNotNull(goal)).distinctBy { it.key }.filter { job(it.key) !in items.paused }
    }

    /**
     * The day the [n]th asking of [a] is due: its day; 3 days after "Not yet" (the next day with
     * [LoopGoal.Lever.SOONER_AGAIN]); 2 days after an unanswered asking ([LoopGoal.Lever.ASK_AGAIN]).
     */
    fun askDay(a: Ask, n: Int, today: LocalDate, levers: Set<LoopGoal.Lever> = emptySet()): LocalDate = when {
        n == 1 -> a.askOn
        a.answer == null -> (a.askedAt?.toLocalDate() ?: today).plusDays(2)
        else -> (a.answeredAt?.toLocalDate() ?: today).plusDays(if (LoopGoal.Lever.SOONER_AGAIN in levers) 1 else AGAIN_DAYS)
    }

    /**
     * Returns the message for the follow-up [key], or null when there is nothing to say any more: the appointment
     * passed or left Documents, the repeat was ordered, the question was answered, or its kind is paused.
     *
     * @param key A follow-up's key, from [followUps].
     * @param items Nodel's records, read now (not when the follow-up was set).
     * @param now The phone's time.
     */
    fun message(key: String, items: Items, now: LocalDateTime): Message? = when {
        job(key) in items.paused -> null
        key.startsWith("appointment:") -> items.appointments.firstOrNull { key(it) == key }?.takeIf { it.at.isAfter(now) }?.let { a ->
            Message(key, "appointment", "${a.what} ${day(a.at.toLocalDate(), now.toLocalDate())}, ${clock(a.at)}",
                "${app.nodel.genui.BriefRules.from(a.type).replaceFirstChar { it.uppercase() }}. Add it to your calendar?",
                "Add to calendar", "calendar:${a.at}|${a.what}", a.what,
                "It's in a document you kept, so Nodel reminds you the evening before.")
        }
        key.startsWith("repeat:") -> items.repeats.firstOrNull { key(it) == key }?.takeIf { !it.ordered && !it.due.isBefore(now.toLocalDate()) }?.let { r ->
            val days = ChronoUnit.DAYS.between(now.toLocalDate(), r.due)
            val remindOn = maxOf(r.due.minusDays(2), now.toLocalDate().plusDays(1))
            Message(key, "repeat", "Order your ${r.name} repeat",
                "It's due ${day(r.due, now.toLocalDate())}" + (if (days > 1) ", in $days days." else ".") + " Want a reminder to order it?",
                "Remind me ${day(remindOn, now.toLocalDate())}", "remind:${remindOn.atTime(9, 0)}", "Order my ${r.name} repeat",
                "Your prescription says when the repeat is due, so Nodel nudges you a week before.")
        }
        key.startsWith("outcome:") -> items.asks.firstOrNull { it.key == outcomeKey(key) }
            ?.takeIf { nextAsking(it, now.toLocalDate(), items.levers) == key.substringAfterLast('#').toIntOrNull() }?.let { a ->
                Message(key, Loop.OUTCOME, a.question, "You wrote ${day(a.written, now.toLocalDate())}: “${a.sentence.trim()}”",
                    "", "", a.question, "You said you would, so Nodel asks once, the day after, so you can tick it off.")
            }
        // A goal's nudge, only while it is still this week's and still behind but possible.
        key.startsWith("goal:") -> goalNudge(items, now)?.first?.takeIf { goalKey(it.id, monday(now)) == key }?.let { g ->
            Message(key, "goal", g.title, "${g.line.replaceFirstChar { it.uppercase() }}. There's still time this week.", "Open goals", "open:goals", g.title,
                "You set this goal, so Nodel looks mid-week and nudges only when you're behind but can still make it.")
        }
        else -> null
    }

    /** Queued messages split into those still worth posting and those whose item is done or gone. */
    data class Refreshed(val current: List<OutboxMessage>, val stale: List<OutboxMessage>)

    /**
     * Works out each queued message again at [now], just before it is posted: a message held overnight says "today",
     * not the "tomorrow" it said when it was queued (R38.6, "drop or update").
     *
     * @param queued Messages waiting in the outbox.
     * @param items Nodel's records, read now.
     * @return [Refreshed.current]: the messages with their wording for [now], in the same order; [Refreshed.stale]:
     *   those with nothing to say any more. Both empty if [queued] is.
     */
    fun refresh(queued: List<OutboxMessage>, items: Items, now: LocalDateTime): Refreshed {
        val current = mutableListOf<OutboxMessage>(); val stale = mutableListOf<OutboxMessage>()
        for (q in queued) {
            // A place reminder was written for the moment the user arrived: kept as it is, for an hour, then gone.
            if (q.job == Loop.PLACE) {
                if (now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() - q.createdAt < PLACE_MS) current += q else stale += q
                continue
            }
            val m = message(q.key, items, now)
            if (m == null) stale += q
            else current += q.copy(title = m.title, text = m.text, actLabel = m.actLabel, act = m.act, actTitle = m.actTitle, why = m.why)
        }
        return Refreshed(current, stale)
    }

    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

    /** Returns e.g. "tomorrow, 9 pm" or "on Thu 3 Dec, 9:15 pm", for a button. */
    fun dayTime(t: LocalDateTime, now: LocalDateTime) = "${day(t.toLocalDate(), now.toLocalDate())}, ${clock(t)}"

    private fun day(d: LocalDate, today: LocalDate) = when (d) {
        today -> "today"; today.plusDays(1) -> "tomorrow"; else -> "on " + d.format(DAY)
    }

    private fun clock(t: LocalDateTime) = t.format(DateTimeFormatter.ofPattern(if (t.minute == 0) "h a" else "h:mm a", Locale.UK)).lowercase()
}

/**
 * When the outbox may post: never in quiet hours, at most the day's budget of notifications, and messages
 * due together merged into one. Alerts skip both limits.
 */
object Pacing {
    /** Quiet hours start at 22:00 and end at 08:00. */
    const val QUIET_FROM = 22
    const val QUIET_UNTIL = 8
    /** The most messages merged into one notification (a notification shows up to three buttons). */
    const val MAX_MERGED = 2

    /** What to do now: post [post] together in one notification; try the rest again at [retryAt] (null: nothing waits). */
    data class Decision(val post: List<OutboxMessage>, val retryAt: LocalDateTime?)

    // What goes first when several are ready.
    // A place reminder first: the user is there now.
    private val RANK = mapOf(Loop.PLACE to -1, "appointment" to 0, "repeat" to 1, Loop.OUTCOME to 2, "goal" to 3)

    /** Returns true between 22:00 and 08:00. */
    fun quiet(t: LocalDateTime) = t.hour >= QUIET_FROM || t.hour < QUIET_UNTIL

    /** Returns the next 08:00 after [t]. */
    fun nextMorning(t: LocalDateTime): LocalDateTime =
        if (t.hour < QUIET_UNTIL) t.toLocalDate().atTime(QUIET_UNTIL, 0) else t.toLocalDate().plusDays(1).atTime(QUIET_UNTIL, 0)

    /**
     * Decides what the outbox posts now.
     *
     * @param queued Messages waiting, oldest first.
     * @param now The phone's time; [nowMs] the same instant in epoch ms (for [OutboxMessage.notBefore]).
     * @param sentToday Notifications the loop already posted today.
     * @param budget Today's budget of notifications (D8), 1 to 3.
     * @param questionsFirst True when Nodel's goal put follow-up questions before the other check-ins
     *     ([LoopGoal.Lever.QUESTIONS_FIRST]).
     * @return Alerts always; otherwise up to [MAX_MERGED] messages if outside quiet hours and under budget,
     *   appointments first, then repeats, then follow-up questions. A follow-up question goes on its own, so its
     *   Done, Not yet and Drop it buttons fit. Empty [Decision.post] when nothing may go now, with when to look again.
     */
    fun decide(queued: List<OutboxMessage>, now: LocalDateTime, nowMs: Long, sentToday: Int, budget: Int, questionsFirst: Boolean = false): Decision {
        val ready = queued.filter { it.notBefore <= nowMs }.sortedBy { if (questionsFirst && it.job == Loop.OUTCOME) -1 else RANK[it.job] ?: RANK.size }
        val later = queued.filter { it.notBefore > nowMs }.minOfOrNull { it.notBefore }
            ?.let { LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), java.time.ZoneId.systemDefault()) }
        val alerts = ready.filter { it.level == Loop.ALERT }
        if (alerts.isNotEmpty()) return Decision(alerts.take(MAX_MERGED), now)
        if (ready.isEmpty()) return Decision(emptyList(), later)
        if (quiet(now)) return Decision(emptyList(), nextMorning(now))
        // A place reminder is of use only while the user is there, and comes once a day per place: the budget doesn't
        // hold it back (quiet hours do), and it doesn't use the budget up (LoopDao.notificationsSince).
        if (sentToday >= budget) {
            val places = ready.filter { it.job == Loop.PLACE }
            return Decision(places.take(MAX_MERGED), now.toLocalDate().plusDays(1).atTime(QUIET_UNTIL, 0))
        }
        val post = if (ready.first().job == Loop.OUTCOME) ready.take(1) else ready.filter { it.job != Loop.OUTCOME }.take(MAX_MERGED)
        // More than fits in one notification: again now if the budget allows another today, else tomorrow morning.
        val rest = if (sentToday + 1 < budget) now else now.toLocalDate().plusDays(1).atTime(QUIET_UNTIL, 0)
        return Decision(post, if (ready.size > post.size) rest else later)
    }
}

/**
 * How many notifications a day the loop may post (D8): it starts at 1, goes up by one after the user acts on 3 in a
 * row, and down by one after 2 in a row are put off or ignored, between 1 and 3. Start quiet; earn attention.
 */
object Budget {
    const val START = 1
    const val MIN = 1
    const val MAX = 3

    /** The budget and the two runs of answers that move it. */
    data class State(val budget: Int = START, val acted: Int = 0, val missed: Int = 0)

    /**
     * Returns the state after one answer.
     *
     * @param s The state before.
     * @param outcome [Loop.ACTED], [Loop.LATER] or [Loop.IGNORED].
     * @return The new state; the budget changes only when a run of 3 acted or 2 missed completes, and then the run restarts.
     */
    fun after(s: State, outcome: String): State = if (outcome == Loop.ACTED) {
        if (s.acted + 1 >= 3) State(minOf(s.budget + 1, MAX), 0, 0) else s.copy(acted = s.acted + 1, missed = 0)
    } else {
        if (s.missed + 1 >= 2) State(maxOf(s.budget - 1, MIN), 0, 0) else s.copy(missed = s.missed + 1, acted = 0)
    }
}
