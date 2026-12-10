package app.nodel.agent.loop

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Nodel's own goal for check-ins: **no promise the user writes down slips by**. An outcome, not an action: Nodel
 * measures it every week and changes how it asks when it falls short, as a persistent agent works toward a goal that
 * outlasts any one run.
 *
 * The measure: of the promises whose day fell in the 4 weeks before the last one (so each had a week), how many were
 * closed within 7 days of their day: answered Done or Drop it, or shown done by a note, a text or a ticked to-do. "Not
 * yet" and no answer don't close one. The aim is [TARGET]%.
 *
 * What Nodel may change, one thing at a time, each aimed at one way promises slip ([Lever]):
 * - questions never asked (the day's budget went to other check-ins): ask questions first;
 * - questions asked but never answered: ask once more, 2 days later;
 * - "Not yet", then nothing: ask again the next day instead of 3 days later.
 *
 * How: once a week, below the aim with at least [MIN_PROMISES] promises to judge, Nodel turns on the change for the most
 * common way they slipped (one not undone in the last 8 weeks). After [TRIAL_WEEKS] weeks it scores the promises due
 * since: it keeps the change if the score reached the aim or rose by [BETTER] points, and undoes it otherwise. Every
 * change is written down with why; the user can undo any or stop them all. Nothing here sends more notifications than
 * the day's budget or posts in quiet hours: a change only reorders or re-times questions.
 *
 * Limits: a few promises a month make a noisy score, so a change can be kept or undone by chance; the score can't tell
 * a promise forgotten from one done without telling Nodel.
 */
object LoopGoal {
    const val TARGET = 80
    const val WINDOW_DAYS = 28L
    const val GRACE_DAYS = 7L
    const val TRIAL_WEEKS = 2L
    const val MIN_PROMISES = 3
    const val BETTER = 10
    /** A change undone isn't tried again for this long. */
    const val RETRY_AFTER_DAYS = 56L

    /** How a promise slipped. */
    enum class Cause { NEVER_ASKED, NO_ANSWER, NOT_YET }

    /** A change in how Nodel asks, and the way of slipping it is for. [says] is what it does, for the log. */
    enum class Lever(val cause: Cause, val says: String) {
        QUESTIONS_FIRST(Cause.NEVER_ASKED, "questions go before other check-ins"),
        ASK_AGAIN(Cause.NO_ANSWER, "an unanswered question is asked once more, 2 days later"),
        SOONER_AGAIN(Cause.NOT_YET, "after \"Not yet\", Nodel asks again the next day, not 3 days later"),
    }

    /** One promise: its day, how often it was asked, and its answer (kept, not_yet, dropped or null) on [answeredOn]. */
    data class Promise(val askOn: LocalDate, val asks: Int, val answer: String?, val answeredOn: LocalDate?)

    /** How many promises were closed in time of [total], and how the others slipped. */
    data class Score(val closed: Int, val total: Int, val misses: Map<Cause, Int> = emptyMap()) {
        val pct: Int get() = if (total == 0) 0 else 100 * closed / total
    }

    /** A change being tried since [from], and the score it started from. */
    data class Trial(val lever: Lever, val from: LocalDate, val baseline: Score)

    /** One line of what Nodel changed: [action] is "on", "kept" or "undone". */
    data class Change(val on: LocalDate, val lever: Lever, val action: String, val why: String)

    /** What Nodel has changed so far. [undone] holds when each lever was last undone. */
    data class State(val on: Set<Lever> = emptySet(), val trial: Trial? = null, val undone: Map<Lever, LocalDate> = emptyMap(),
                     val log: List<Change> = emptyList(), val lastWeek: LocalDate? = null)

    /**
     * Scores the promises whose day is from [from] to [to].
     *
     * @return Closed within [GRACE_DAYS] of their day, of all of them; the others by how they slipped.
     */
    fun score(promises: List<Promise>, from: LocalDate, to: LocalDate): Score {
        val due = promises.filter { !it.askOn.isBefore(from) && !it.askOn.isAfter(to) }
        var closed = 0
        val misses = mutableMapOf<Cause, Int>()
        for (p in due) {
            val inTime = p.answeredOn != null && !p.answeredOn.isAfter(p.askOn.plusDays(GRACE_DAYS))
            if ((p.answer == Loop.KEPT || p.answer == Loop.DROPPED) && inTime) { closed++; continue }
            val cause = when { p.answer == Loop.NOT_YET -> Cause.NOT_YET; p.asks == 0 -> Cause.NEVER_ASKED; else -> Cause.NO_ANSWER }
            misses[cause] = (misses[cause] ?: 0) + 1
        }
        return Score(closed, due.size, misses)
    }

    /** The score for the week of [today]: promises whose day was 5 to 1 weeks ago. */
    fun current(promises: List<Promise>, today: LocalDate): Score =
        score(promises, today.minusDays(WINDOW_DAYS + GRACE_DAYS), today.minusDays(GRACE_DAYS))

    /**
     * Nodel's weekly look at its goal, on the first run of a week.
     *
     * @param state What it changed so far.
     * @param promises Every promise check-ins follow, any day.
     * @param today The day it looks.
     * @return The new state, and the change made, if any (null: nothing to change this week).
     */
    fun weekly(state: State, promises: List<Promise>, today: LocalDate): Pair<State, Change?> {
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        if (state.lastWeek == monday) return state to null
        val s = state.copy(lastWeek = monday)
        val trial = s.trial
        if (trial != null) {
            if (ChronoUnit.DAYS.between(trial.from, today) < TRIAL_WEEKS * 7) return s to null
            val after = score(promises, trial.from, today.minusDays(GRACE_DAYS))
            if (after.total < MIN_PROMISES) return s to null                    // too few to judge yet: keep trying
            val helped = after.pct >= TARGET || after.pct >= trial.baseline.pct + BETTER
            val c = Change(today, trial.lever, if (helped) "kept" else "undone",
                "${after.closed} of ${after.total} closed in time since (${after.pct}%), against ${trial.baseline.closed} of ${trial.baseline.total} before " +
                    "(${trial.baseline.pct}%)" + if (helped) ": it helped" else ": no better")
            return (if (helped) s.copy(trial = null, log = s.log + c)
                else s.copy(on = s.on - trial.lever, trial = null, undone = s.undone + (trial.lever to today), log = s.log + c)) to c
        }
        val now = current(promises, today)
        if (now.total < MIN_PROMISES || now.pct >= TARGET) return s to null
        val lever = now.misses.entries.sortedByDescending { it.value }.map { (cause, _) -> Lever.entries.first { it.cause == cause } }
            .firstOrNull { it !in s.on && s.undone[it]?.let { d -> ChronoUnit.DAYS.between(d, today) >= RETRY_AFTER_DAYS } != false } ?: return s to null
        val n = now.misses[lever.cause] ?: 0
        val c = Change(today, lever, "on", "${now.closed} of ${now.total} promises closed in time (${now.pct}%, aim $TARGET%); $n of the others " +
            when (lever.cause) { Cause.NEVER_ASKED -> "were never asked"; Cause.NO_ANSWER -> "were asked but never answered"; Cause.NOT_YET -> "got \"Not yet\", then nothing" })
        return s.copy(on = s.on + lever, trial = Trial(lever, today, now), log = s.log + c) to c
    }

    /** Undoes [lever] now, as the user asked: it isn't tried again for [RETRY_AFTER_DAYS]. */
    fun undo(state: State, lever: Lever, today: LocalDate): State {
        if (lever !in state.on) return state
        return state.copy(on = state.on - lever, trial = state.trial?.takeIf { it.lever != lever }, undone = state.undone + (lever to today),
            log = state.log + Change(today, lever, "undone", "you undid it"))
    }
}
