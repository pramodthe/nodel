package app.nodel.agent.loop

import java.time.LocalDateTime

/**
 * What check-ins learn from how the user answers them, worked out again on every run from what was sent and what the
 * user did with it (the outbox), so there is nothing else to keep. Rules only, like the rest of the loop.
 *
 * Two things are learned:
 * - **A kind that isn't wanted pauses.** When the user swiped away, or left unanswered for 2 days, 3 of the last 4
 *   messages of one kind (appointment reminders, repeat nudges, questions about what they said they'd do), that kind
 *   isn't sent for 14 days. The other kinds go on. After the pause it starts again with a clean slate.
 * - **Questions come when the user answers them.** A question about what they said they'd do is asked at the hour they
 *   usually answered the last ones (the middle of their last 5 answers' hours, once there are 3), between 08:00 and
 *   21:00; at 09:00 until then.
 *
 * Limits: "Not now" isn't counted either way, since it asks for later; a notification that sits unseen for 2 days
 * counts as unwanted; a pause can't be ended early. Learned from the last 90 days only, and the loop's own database is
 * started afresh when its schema changes, which forgets what was learned.
 */
object LoopLearning {
    /** How many of the last [WINDOW] messages of a kind must be unwanted to pause it. */
    const val UNWANTED = 3
    const val WINDOW = 4
    /** How long a pause lasts. */
    const val PAUSE_DAYS = 14L
    /** A message with no answer this long after it was sent counts as unwanted. */
    const val UNANSWERED_HOURS = 48L
    /** How many answers the ask hour is learned from, and how many it needs. */
    const val HOURS_FROM = 5
    const val HOURS_NEEDED = 3
    /** The ask hour is kept between these (quiet hours are 22:00 to 08:00). */
    const val EARLIEST = 8
    const val LATEST = 21

    /**
     * One message the loop sent, and what the user did with it.
     *
     * @property job Its kind, e.g. "appointment", "repeat" or [Loop.OUTCOME].
     * @property outcome [Loop.ACTED], [Loop.LATER], [Loop.IGNORED], one of [Loop.ANSWERS], or null (no answer yet).
     */
    data class Sent(val job: String, val sentAt: LocalDateTime, val outcome: String?, val outcomeAt: LocalDateTime?)

    /**
     * A kind that isn't sent for now.
     *
     * @property from When the last of the unwanted messages counted: swiped away, or 2 days unanswered.
     */
    data class Pause(val job: String, val from: LocalDateTime, val until: LocalDateTime)

    /**
     * Returns the kinds paused at [now].
     *
     * @param history What was sent, in any order, e.g. the last 90 days.
     * @param now The phone's time.
     * @return One pause per kind still paused at [now]; empty if none is.
     */
    fun pauses(history: List<Sent>, now: LocalDateTime): List<Pause> = history.groupBy { it.job }.mapNotNull { (job, sent) ->
        var window = ArrayDeque<Boolean>()
        var pause: Pause? = null
        for (s in sent.sortedBy { it.sentAt }) {
            // Nothing is sent while a kind is paused; one that was (sent just before the pause began) doesn't count.
            if (pause != null && s.sentAt.isBefore(pause.until)) continue
            val unwanted = unwantedAt(s, now) ?: continue
            window.addLast(unwanted != NOT); if (window.size > WINDOW) window.removeFirst()
            if (window.count { it } >= UNWANTED) {
                pause = Pause(job, unwanted, unwanted.plusDays(PAUSE_DAYS))
                window = ArrayDeque()
            }
        }
        pause?.takeIf { it.until.isAfter(now) }
    }

    // When [s] became unwanted (swiped away, or 2 days with no answer); NOT if it was wanted (acted on, answered, put
    // off); null if it can't be told yet.
    private fun unwantedAt(s: Sent, now: LocalDateTime): LocalDateTime? = when {
        s.outcome == Loop.IGNORED -> s.outcomeAt ?: s.sentAt
        s.outcome != null -> NOT
        now.isBefore(s.sentAt.plusHours(UNANSWERED_HOURS)) -> null
        else -> s.sentAt.plusHours(UNANSWERED_HOURS)
    }

    private val NOT = LocalDateTime.MIN

    /**
     * Returns the hour to ask questions about what the user said they'd do.
     *
     * @param history What was sent, in any order.
     * @return The middle hour of the last [HOURS_FROM] questions answered from their notification (Done, Not yet, Drop
     *     it, or opened), kept between [EARLIEST] and [LATEST]; [LoopRules.ASK_HOUR] (9) with fewer than [HOURS_NEEDED].
     */
    fun askHour(history: List<Sent>): Int {
        val hours = history.filter { it.job == Loop.OUTCOME && (it.outcome in Loop.ANSWERS || it.outcome == Loop.ACTED) && it.outcomeAt != null }
            .sortedByDescending { it.outcomeAt }.take(HOURS_FROM).map { it.outcomeAt!!.hour }.sorted()
        if (hours.size < HOURS_NEEDED) return LoopRules.ASK_HOUR
        return hours[hours.size / 2].coerceIn(EARLIEST, LATEST)
    }

    /** Returns what a kind is called in "What check-ins did", e.g. "appointment reminders". */
    fun name(job: String): String = when (job) {
        "appointment" -> "appointment reminders"
        "repeat" -> "repeat prescription nudges"
        Loop.OUTCOME -> "questions about what you said you'd do"
        "goal" -> "goal nudges"
        else -> job
    }
}
