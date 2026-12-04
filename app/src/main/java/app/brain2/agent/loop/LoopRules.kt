package app.brain2.agent.loop

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * What the loop's first jobs decide, as plain functions of Brain2's records and the time (agent-v2.md §3.8, task 71).
 *
 * Rules only: no model, nothing sent, so they run in the background (the phone's model is used only in the foreground) and are tested
 * with a fake clock. Two jobs for now: the evening before an appointment found in a document, and a week before a
 * prescription's repeat is due.
 */
object LoopRules {
    /** An appointment a document mentions, e.g. a clinic letter's blood test. [type] is the document's type, e.g. "medical". */
    data class Appointment(val noteId: Long, val what: String, val at: LocalDateTime, val type: String?)

    /** A medicine's next repeat. [ordered] is true when an open to-do already says to order it. */
    data class Repeat(val key: String, val name: String, val due: LocalDate, val ordered: Boolean)

    /** Everything the jobs look at, read fresh for every run. */
    data class Items(val appointments: List<Appointment> = emptyList(), val repeats: List<Repeat> = emptyList())

    /** A follow-up to set: wake at [at] for the item [key] names. [label] says what it's for, e.g. "Blood test, Fri 4 Dec". */
    data class FollowUp(val key: String, val at: LocalDateTime, val label: String = "")

    /** A message for the outbox. [act] uses Home's suggestion format, so its button opens the same preview. */
    data class Message(
        val key: String, val job: String, val title: String, val text: String,
        val actLabel: String, val act: String, val actTitle: String, val why: String,
    )

    /** The evening before an appointment: 18:00. */
    const val EVENING = 18
    /** How many days before a repeat is due Brain2 nudges. */
    const val REPEAT_DAYS = 7L

    /** Returns the key of the follow-up for [a], e.g. "appointment:158:2026-12-04T09:15". */
    fun key(a: Appointment) = "appointment:${a.noteId}:${a.at}"

    /** Returns the key of the follow-up for [r], e.g. "repeat:levetiracetam:2026-12-18". */
    fun key(r: Repeat) = "repeat:${r.key}:${r.due}"

    /**
     * Returns the follow-ups to set for [items]: each appointment still ahead at 18:00 the day before, each repeat not
     * yet ordered at 9:00 a week before it's due. One already past its time but whose item is still ahead is due now.
     *
     * @param items Brain2's records, read now.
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
        return (appointments + repeats).distinctBy { it.key }
    }

    /**
     * Returns the message for the follow-up [key], or null when there is nothing to say any more: the appointment
     * passed or left Documents, or the repeat was ordered (R38.6).
     *
     * @param key A follow-up's key, from [followUps].
     * @param items Brain2's records, read now (not when the follow-up was set).
     * @param now The phone's time.
     */
    fun message(key: String, items: Items, now: LocalDateTime): Message? = when {
        key.startsWith("appointment:") -> items.appointments.firstOrNull { key(it) == key }?.takeIf { it.at.isAfter(now) }?.let { a ->
            Message(key, "appointment", "${a.what} ${day(a.at.toLocalDate(), now.toLocalDate())}, ${clock(a.at)}",
                "${app.brain2.genui.BriefRules.from(a.type).replaceFirstChar { it.uppercase() }}. Add it to your calendar?",
                "Add to calendar", "calendar:${a.at}|${a.what}", a.what,
                "It's in a document you kept, so Brain2 reminds you the evening before.")
        }
        key.startsWith("repeat:") -> items.repeats.firstOrNull { key(it) == key }?.takeIf { !it.ordered && !it.due.isBefore(now.toLocalDate()) }?.let { r ->
            val days = ChronoUnit.DAYS.between(now.toLocalDate(), r.due)
            val remindOn = maxOf(r.due.minusDays(2), now.toLocalDate().plusDays(1))
            Message(key, "repeat", "Order your ${r.name} repeat",
                "It's due ${day(r.due, now.toLocalDate())}" + (if (days > 1) ", in $days days." else ".") + " Want a reminder to order it?",
                "Remind me ${day(remindOn, now.toLocalDate())}", "remind:${remindOn.atTime(9, 0)}", "Order my ${r.name} repeat",
                "Your prescription says when the repeat is due, so Brain2 nudges you a week before.")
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
     * @param items Brain2's records, read now.
     * @param ahead Keys of Think ahead's reminders and appointments still ahead (e.g. "think:todo:31:…"): its question
     *   about one no longer there (done, deleted) is dropped. Null: not checked.
     * @return [Refreshed.current]: the messages with their wording for [now], in the same order; [Refreshed.stale]:
     *   those with nothing to say any more. Both empty if [queued] is.
     */
    fun refresh(queued: List<OutboxMessage>, items: Items, now: LocalDateTime, ahead: Set<String>? = null): Refreshed {
        val current = mutableListOf<OutboxMessage>(); val stale = mutableListOf<OutboxMessage>()
        val nowMs = now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        for (q in queued) {
            // Think ahead's questions and the look-ahead's findings carry their own wording: kept until their item has
            // passed or is gone.
            // Connect the dots' questions keep their wording until they expire (a week).
            if (q.job == Loop.CONNECT) { if (q.itemAt == null || q.itemAt > nowMs) current += q else stale += q; continue }
            if (q.job == Loop.THINK || q.job == Loop.LOOK) {
                // The reminder or appointment it is about: "think:todo:31:…", or a finding's "look:todo:31:…|<hash>".
                val about = if (q.job == Loop.LOOK) "think:" + q.key.removePrefix("look:").substringBefore('|') else q.key
                val gone = ahead != null && (about.startsWith("think:todo:") || about.startsWith("think:appt:")) && about !in ahead
                if (!gone && (q.itemAt == null || q.itemAt > nowMs)) current += q else stale += q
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
 * When the outbox may post (R38.5): never in quiet hours, at most the day's budget of notifications, and messages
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
     * @return Alerts always; otherwise up to [MAX_MERGED] messages if outside quiet hours and under budget. A Connect
     *   the dots question goes on its own, so its Yes and No buttons fit. Empty [Decision.post] when nothing may go
     *   now, with when to look again.
     */
    fun decide(queued: List<OutboxMessage>, now: LocalDateTime, nowMs: Long, sentToday: Int, budget: Int): Decision {
        val ready = queued.filter { it.notBefore <= nowMs }
        val later = queued.filter { it.notBefore > nowMs }.minOfOrNull { it.notBefore }
            ?.let { LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), java.time.ZoneId.systemDefault()) }
        val alerts = ready.filter { it.level == Loop.ALERT }
        if (alerts.isNotEmpty()) return Decision(alerts.take(MAX_MERGED), now)
        if (ready.isEmpty()) return Decision(emptyList(), later)
        if (quiet(now)) return Decision(emptyList(), nextMorning(now))
        if (sentToday >= budget) return Decision(emptyList(), now.toLocalDate().plusDays(1).atTime(QUIET_UNTIL, 0))
        val post = if (ready.first().job == Loop.CONNECT) ready.take(1) else ready.filter { it.job != Loop.CONNECT }.take(MAX_MERGED)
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
