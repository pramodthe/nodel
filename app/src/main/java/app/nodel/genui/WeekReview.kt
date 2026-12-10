package app.nodel.genui

import app.nodel.AppGraph
import app.nodel.agent.loop.Loop
import app.nodel.agent.loop.OutcomesGraph
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The weekly review on Home ("Your week, 30 Nov – 6 Dec"), written by rules from records that carry real dates: the
 * promises kept that week and those still to do (check-ins' outcomes), what was spent (Finance's records), what is
 * coming up the week after (Plans' plans and the user's promises, and appointments in documents), how many notes were
 * written and what check-ins sent. No model, so every line is a record Nodel keeps.
 *
 * Shown on Sunday (the week ending that day) and Monday (the week before), until "Got it". Facts memory learned are
 * left out: a fact read from a document is dated when it was learned, not when it happened, so "what changed" from
 * them would list changes that never happened.
 */
object WeekRules {
    /** A promise kept that week, e.g. "visit Mum", on the day it was answered or shown done. */
    data class Done(val label: String, val on: LocalDate)

    /** A promise still to do, asked about since [since]. */
    data class Open(val label: String, val since: LocalDate)

    /** Something bought, e.g. £46.20 at Waitrose. [at] is the shop, null if none was read. */
    data class Spend(val amount: Double, val on: LocalDate, val what: String, val at: String?)

    /** A plan, appointment or promise of the user's on [on], e.g. "Blood test". [at] is its time, e.g. "09:15". */
    data class Ahead(val what: String, val on: LocalDate, val at: String?)

    /** A goal and whether it was met that week, e.g. "Write 3 notes a week" and true. */
    data class GoalWeek(val title: String, val met: Boolean)

    /** One line of the review. [kind] is "goals", "kept", "todo", "money", "next" or "notes", for its icon. */
    data class Line(val kind: String, val text: String)

    /**
     * The review of one week.
     *
     * @property key What "Got it" hides it by, e.g. "week:2026-11-30".
     * @property title E.g. "Your week, 30 Nov – 6 Dec".
     */
    data class Review(val key: String, val title: String, val lines: List<Line>)

    /**
     * Returns the Monday of the week Home reviews on [today]: this week's on a Sunday, last week's on a Monday; null on
     * other days.
     */
    fun weekShown(today: LocalDate): LocalDate? = when (today.dayOfWeek) {
        DayOfWeek.SUNDAY -> today.minusDays(6)
        DayOfWeek.MONDAY -> today.minusDays(7)
        else -> null
    }

    /**
     * Returns the review of the week starting [start] (a Monday), or null when nothing happened in it and nothing is
     * coming up.
     *
     * @param kept Promises kept, any week: only those of this week are listed.
     * @param open Promises still to do: those asked about by the week's end.
     * @param spent Purchases, any week: only this week's are added up.
     * @param ahead Plans, appointments and the user's promises: those in the 7 days after the week.
     * @param notes How many notes were written in the week.
     * @param asked How many questions and reminders check-ins sent in the week; [answered] how many the user answered.
     * @param goals The user's goals and whether each was met that week.
     * @param agent Nodel's own goal that week: promises closed in time, of all those due ([app.nodel.agent.loop.LoopGoal]).
     * @return The lines, in this order: goals, kept, still to do, spent, next week, notes and check-ins. Each list is cut at
     *     three, with how many more.
     */
    fun review(start: LocalDate, kept: List<Done>, open: List<Open>, spent: List<Spend>, ahead: List<Ahead>, notes: Int, asked: Int, answered: Int,
               goals: List<GoalWeek> = emptyList(), agent: Pair<Int, Int>? = null): Review? {
        val end = start.plusDays(6)
        fun inWeek(d: LocalDate) = !d.isBefore(start) && !d.isAfter(end)
        val lines = mutableListOf<Line>()
        if (goals.isNotEmpty()) {
            val met = goals.filter { it.met }
            lines += Line("goals", "Goals: ${if (met.size == goals.size) "all ${goals.size} met" else "${met.size} of ${goals.size} met"}" +
                (goals.filterNot { it.met }.takeIf { it.isNotEmpty() }?.let { "; missed: " + some(it.map { g -> g.title.replaceFirstChar { c -> c.lowercase() } }) } ?: "") + ".")
        }
        val done = kept.filter { inWeek(it.on) }.sortedBy { it.on }
        if (done.isNotEmpty()) lines += Line("kept", "You kept ${count(done.size, "promise")}: ${some(done.map { it.label })}.")
        val todo = open.filter { !it.since.isAfter(end) }.sortedBy { it.since }
        if (todo.isNotEmpty()) lines += Line("todo", "Still to do: ${some(todo.map { it.label })}.")
        val bought = spent.filter { inWeek(it.on) }
        if (bought.isNotEmpty()) {
            val top = bought.maxBy { it.amount }
            lines += Line("money", "You spent ${money(bought.sumOf { it.amount })} on ${count(bought.size, "thing")}" +
                (if (bought.size > 1) ", the most ${top.at?.let { "at $it" } ?: "on ${top.what}"} (${money(top.amount)})" else "") + ".")
        }
        val next = ahead.filter { it.on.isAfter(end) && !it.on.isAfter(end.plusDays(7)) }.sortedWith(compareBy({ it.on }, { it.at ?: "" }))
            .distinctBy { it.what.lowercase() to it.on }
        if (next.isNotEmpty()) lines += Line("next", "Next week: ${some(next.map { "${it.what.replaceFirstChar { c -> c.uppercase() }}, ${it.on.format(DAY)}" }, "; ")}.")
        val activity = listOfNotNull(
            notes.takeIf { it > 0 }?.let { "You wrote ${count(it, "note")}" },
            asked.takeIf { it > 0 }?.let { "check-ins sent you ${count(it, "reminder or question", "reminders or questions")} and you answered " +
                if (answered == 0) "none" else if (answered == it) "all of them" else "$answered" },
        )
        if (activity.isNotEmpty()) lines += Line("notes", activity.joinToString("; ").replaceFirstChar { it.uppercase() } + ".")
        agent?.let { (closed, total) ->
            lines += Line("agent", "Nodel's goal, no promise slips by: $closed of $total closed in time (aim ${app.nodel.agent.loop.LoopGoal.TARGET}%).")
        }
        if (lines.isEmpty()) return null
        return Review("week:$start", "Your week, ${start.format(SHORT)} – ${end.format(SHORT)}", lines)
    }

    private fun count(n: Int, what: String, many: String = what + "s") = "$n ${if (n == 1) what else many}"

    // Up to three, then how many more: "visit Mum, send the deck and 2 more".
    private fun some(items: List<String>, sep: String = ", "): String =
        if (items.size <= 3) items.joinToString(sep) else items.take(3).joinToString(sep) + " and ${items.size - 3} more"

    private fun money(v: Double) = if (v % 1.0 == 0.0) "£%,.0f".format(Locale.UK, v) else "£%,.2f".format(Locale.UK, v)

    private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
}

/**
 * Gathers the weekly review's records from the phone: check-ins' outcomes and messages (Nodel's and the loop's
 * databases), the notes, and Finance's and Plans' parts of the graph (read under their locks, as their answers are).
 */
class WeekReview(private val g: AppGraph) {
    /**
     * Returns the review of the week starting [start] (a Monday).
     *
     * @return The review; null when nothing happened that week and nothing is coming up. A part that can't be read is
     *     left out, not guessed.
     */
    suspend fun review(start: LocalDate): WeekRules.Review? {
        val end = start.plusDays(6)
        val zone = ZoneId.systemDefault()
        fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val outcomes = runCatching { g.db.outcomes().all() }.getOrDefault(emptyList())
        val kept = outcomes.filter { it.answer == Loop.KEPT }.mapNotNull { o ->
            val on = o.evidenceDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: o.answerAt?.let(::day) ?: return@mapNotNull null
            // What was to be done, or for one a note or text showed done, those words ("The money's sent").
            val label = if (o.question.isNotEmpty()) OutcomesGraph.task(o) else "“${o.evidence.orEmpty().substringAfter(": ").trim().trimEnd('.').take(60)}”"
            WeekRules.Done(label, on)
        }
        val open = outcomes.filter { o -> o.question.isNotEmpty() && ((o.answer == null && o.asks > 0) || o.answer == Loop.NOT_YET) }.mapNotNull { o ->
            val since = runCatching { LocalDate.parse(o.askOn) }.getOrNull() ?: return@mapNotNull null
            // Asked about more than three weeks before the week ends: check-ins stopped asking, so the review does too.
            if (since.plusDays(app.nodel.agent.loop.LoopRules.STALE_DAYS).isBefore(start)) null else WeekRules.Open(OutcomesGraph.task(o), since)
        }
        val spent = runCatching { spending() }.getOrDefault(emptyList())
        val ahead = runCatching { ahead() }.getOrDefault(emptyList())
        val notes = runCatching { g.db.notes().between(start.toString(), end.toString()).size }.getOrDefault(0)
        val sent = runCatching { Loop.db(g.context).sentSince(Loop.ms(start.atStartOfDay())) }.getOrDefault(emptyList())
            .filter { !day(it.sentAt).isAfter(end) }
        val answered = sent.count { it.outcome != null && it.outcome != Loop.IGNORED }
        // Each goal set by the week's end, as it stood then.
        val goals = runCatching {
            val all = g.db.goals().all().filter { !day(it.createdAt).isAfter(end) }
            if (all.isEmpty()) emptyList() else {
                val r = app.nodel.goals.GoalRecords(g).read(start.minusDays(30), end)
                all.map { goal -> app.nodel.goals.GoalRules.progress(goal, r, end).let { WeekRules.GoalWeek(it.title, it.met) } }
            }
        }.getOrDefault(emptyList())
        // Nodel's own goal, scored as at the week's end.
        val agent = runCatching {
            if (!Loop.outcomesOn(g.context)) null
            else app.nodel.agent.loop.LoopGoal.current(app.nodel.agent.loop.LoopGoalStore.promises(outcomes), end).takeIf { it.total > 0 }
        }.getOrNull()
        return WeekRules.review(start, kept, open, spent, ahead, notes, sent.size, answered, goals, agent?.let { it.closed to it.total })
    }

    // Finance's purchases: not a price someone else paid, not cancelled.
    private suspend fun spending(): List<WeekRules.Spend> = g.financeGraph.lock.withLock {
        g.memory.use { m ->
            m.client.db.runRaw("""
                MATCH (r:Spending) WHERE coalesce(r.price_only, false) = false AND coalesce(r.cancelled, false) = false
                OPTIONAL MATCH (r)-[:AT]->(e:Entity)
                RETURN r.amount AS amount, toString(r.on) AS on, r.what AS what, e.name AS at
            """.trimIndent(), emptyMap()).mapNotNull { r ->
                WeekRules.Spend((r["amount"] as? Number)?.toDouble() ?: return@mapNotNull null,
                    (r["on"] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null,
                    r["what"] as? String ?: "", r["at"] as? String)
            }
        }
    }

    // Plans' plans and the user's own promises ("visit" to Mum is "visit Mum"), with their day, and the appointments in
    // documents. Not deadlines: Plans words them as they were said ("Due date", "Tom asked for the Leeds deck").
    private suspend fun ahead(): List<WeekRules.Ahead> {
        val plans = g.plansGraph.lock.withLock {
            g.memory.use { m ->
                m.client.db.runRaw("""
                    MATCH (x) WHERE x:Plan OR (x:Promise AND x.by = 'me')
                    RETURN x.what AS what, x.to AS to, toString(coalesce(x.on, x.due)) AS on, x.at AS at
                """.trimIndent(), emptyMap()).mapNotNull { r ->
                    val what = r["what"] as? String ?: return@mapNotNull null
                    val to = (r["to"] as? String)?.takeIf { it.isNotBlank() && !what.contains(it, ignoreCase = true) }
                    WeekRules.Ahead(if (to != null) "$what $to" else what,
                        (r["on"] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null,
                        r["at"] as? String)
                }
            }
        }
        val documents = runCatching { g.db.docs().stored() }.getOrDefault(emptyList()).mapNotNull { d ->
            val at = d.appointmentAt?.let { runCatching { java.time.LocalDateTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
            WeekRules.Ahead(d.appointmentWhat ?: d.title ?: "Appointment", at.toLocalDate(), at.toLocalTime().toString())
        }
        return plans + documents
    }
}
