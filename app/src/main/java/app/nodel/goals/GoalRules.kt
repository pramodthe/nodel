package app.nodel.goals

import app.nodel.core.data.Goal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil

/**
 * Goals' progress, worked out by rules from records Nodel already keeps: no model, nothing stored but the goal itself.
 *
 * Six kinds, each counted over the week (Monday to Sunday) that holds the day asked about, except promises (the last
 * 30 days) and saving (since the goal was set):
 * - steps: days with at least N steps (the phone's step counter or Health Connect);
 * - notes: notes written or spoken (not documents or photos kept), those with a word in them if the goal names one
 *   ("gym");
 * - todos: to-dos ticked off;
 * - contact: calls, texts and emails to someone that Nodel opened (others it can't see);
 * - promises: the share of check-ins' questions answered Done;
 * - save: money put into savings, as Finance read it in the notes.
 */
object GoalRules {
    /** What goals are counted from, read by the caller. */
    data class Records(
        val steps: Map<LocalDate, Int> = emptyMap(),
        val notes: List<Dated> = emptyList(),
        val outcomes: List<Asked> = emptyList(),
        val ticked: List<LocalDate> = emptyList(),
        val contacts: List<Contact> = emptyList(),
        val saved: List<Saved> = emptyList(),
    )

    /** A note written on [on]. */
    data class Dated(val on: LocalDate, val text: String)

    /** A check-in question due on [askOn], asked [asks] times, answered [answer] ("kept", "not_yet", "dropped") or null. */
    data class Asked(val askOn: LocalDate, val answer: String?, val asks: Int)

    /** A call, text or email to [person] that Nodel opened on [on]; [how] is "call", "text" or "email". */
    data class Contact(val on: LocalDate, val how: String, val person: String)

    /** Money put into savings on [on]. */
    data class Saved(val on: LocalDate, val amount: Double)

    /**
     * Where a goal stands.
     *
     * @property line E.g. "3 of 5 days so far", "Texted Mum on Tue 8 Dec", "£150 of £500, by Wed 31 Mar".
     * @property met True when the goal is reached (for the week, or overall for saving and promises).
     * @property behind True when it's short of where an even pace would have it by now.
     * @property canStillMake True while the week (or the saving's day) leaves room to reach it.
     */
    data class Progress(val title: String, val line: String, val met: Boolean, val behind: Boolean, val canStillMake: Boolean)

    /** Returns the goal in words, e.g. "8,000 steps on 5 days a week" or "Call or text Mum every week". */
    fun title(g: Goal): String = when (g.kind) {
        "steps" -> "${"%,d".format(Locale.UK, g.target.toInt())} steps on ${g.days ?: 7} days a week"
        "notes" -> "Write ${count(g.target.toInt(), "note")} a week" + (g.about?.let { " about $it" } ?: "")
        "todos" -> "Tick off ${count(g.target.toInt(), "to-do")} a week"
        "contact" -> "Call or text ${g.about ?: "someone"} every week"
        "promises" -> "Keep ${g.target.toInt()}% of my promises"
        "save" -> "Save ${money(g.target)}" + (g.until?.let { runCatching { " by " + LocalDate.parse(it).format(LONG) }.getOrNull() } ?: "")
        else -> g.kind
    }

    /**
     * Returns where [g] stands on [asOf].
     *
     * @param r The records, any dates: each kind takes the ones in its own span.
     * @param asOf The day asked about, e.g. today; a past Sunday for that week's review.
     * @return The progress, with "so far" while the week runs.
     */
    fun progress(g: Goal, r: Records, asOf: LocalDate): Progress {
        val start = asOf.minusDays((asOf.dayOfWeek.value - 1).toLong())
        val end = start.plusDays(6)
        fun inWeek(d: LocalDate) = !d.isBefore(start) && !d.isAfter(asOf)
        val left = ChronoUnit.DAYS.between(asOf, end).toInt()           // whole days after asOf in the week
        val soFar = if (left > 0) " so far" else ""
        val elapsed = 7 - left                                           // days of the week up to and with asOf
        fun weekly(done: Int, target: Int, what: String, open: Boolean): Progress {
            val met = done >= target
            val expected = ceil(target * elapsed / 7.0).toInt()
            // Past the goal, the count and the goal: "5 notes so far (goal 3)", not "5 of 3".
            val line = if (done > target) "${count(done, what)}$soFar (goal $target)" else "$done of ${count(target, what)}$soFar"
            return Progress(title(g), line, met, !met && done < expected, met || (open && left >= 0))
        }
        return when (g.kind) {
            "steps" -> {
                val days = g.days ?: 7
                val good = r.steps.count { (d, s) -> inWeek(d) && s >= g.target }
                // Today can still count while its steps are short; the days after it can.
                val todayOpen = (r.steps[asOf] ?: 0) < g.target
                val chances = left + (if (todayOpen) 1 else 0)
                val met = good >= days
                Progress(title(g), "$good of $days days$soFar", met, !met && good < ceil(days * elapsed / 7.0).toInt() - (if (todayOpen) 1 else 0),
                    met || good + chances >= days)
            }
            "notes" -> {
                val words = g.about?.lowercase()?.split(Regex("\\s+"))?.filter { it.isNotBlank() }.orEmpty()
                val n = r.notes.count { inWeek(it.on) && (words.isEmpty() || words.any { w -> Regex("\\b${Regex.escape(w)}").containsMatchIn(it.text.lowercase()) }) }
                weekly(n, g.target.toInt(), "note", true)
            }
            "todos" -> weekly(r.ticked.count(::inWeek), g.target.toInt(), "to-do", true)
            "contact" -> {
                val who = g.about.orEmpty()
                val last = r.contacts.filter { inWeek(it.on) && it.person.equals(who, ignoreCase = true) }.maxByOrNull { it.on }
                if (last != null) Progress(title(g), "${HOW[last.how] ?: "Called"} $who on ${last.on.format(DAY)}", true, false, true)
                else Progress(title(g), "Not yet this week", false, left < 3, left >= 0)
            }
            "promises" -> {
                val from = asOf.minusDays(29)
                val due = r.outcomes.filter { !it.askOn.isBefore(from) && !it.askOn.isAfter(asOf) && (it.asks > 0 || it.answer != null) }
                if (due.isEmpty()) Progress(title(g), "No promises due in the last 30 days", false, false, true)
                else {
                    val kept = due.count { it.answer == "kept" }
                    val pct = 100 * kept / due.size
                    Progress(title(g), "$kept of ${due.size} kept in the last 30 days ($pct%)", pct >= g.target, pct < g.target, true)
                }
            }
            "save" -> {
                val since = Instant.ofEpochMilli(g.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
                val until = g.until?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                val sum = r.saved.filter { !it.on.isBefore(since) && !it.on.isAfter(asOf) }.sumOf { it.amount }
                val met = sum >= g.target
                val pace = if (until == null || !until.isAfter(since)) 0.0
                    else g.target * ChronoUnit.DAYS.between(since, asOf).coerceAtLeast(0) / ChronoUnit.DAYS.between(since, until)
                Progress(title(g), "${money(sum)} of ${money(g.target)}" + (until?.let { ", by ${it.format(DAY)}" } ?: ""), met,
                    !met && sum < pace, met || until == null || !asOf.isAfter(until))
            }
            else -> Progress(title(g), "", false, false, false)
        }
    }

    private val HOW = mapOf("call" to "Called", "text" to "Texted", "email" to "Emailed")

    private fun count(n: Int, what: String) = "$n $what${if (n == 1) "" else "s"}"

    /** £500, or £12.50. */
    fun money(v: Double) = if (v % 1.0 == 0.0) "£%,.0f".format(Locale.UK, v) else "£%,.2f".format(Locale.UK, v)

    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
    private val LONG = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
}
