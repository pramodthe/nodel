package app.brain2.genui

import android.content.Context
import app.brain2.AppGraph
import app.brain2.agent.DateResolver
import app.brain2.extract.Supersession
import app.brain2.extract.Traces
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Daily brief (R27, design.md §7.7, task 45) — Brain2 brings things to you. Deterministic candidates over the context
 * graph, no model call: promises overdue / due soon, open promises to people, what changed and what you fulfilled this
 * week, people you've gone quiet on. Top 5, each with a reason; Done / Later are remembered on the device.
 */
object BriefRules {
    data class Promise(val factId: Long, val text: String, val written: LocalDate, val due: LocalDate?, val noteId: Long, val person: String?)
    data class Event(val factId: Long, val text: String, val date: LocalDate, val noteId: Long, val before: String? = null)
    data class Person(val entityId: Long, val name: String, val mentions: List<LocalDate>)
    data class Item(val key: String, val kind: String, val title: String, val reason: String, val noteId: Long?, val entityId: Long?, val rank: Int)

    /** "by Thursday night" written on Fri 20 Nov → Thu 26 Nov; "on the 29th" → 29th. Null when the text names no day. */
    fun dueOf(text: String, written: LocalDate): LocalDate? =
        DateResolver.resolve(text, written.atTime(8, 0))?.at?.toLocalDate()?.takeIf { !it.isBefore(written) }

    /** "Promise to send the deck…" → "Send the deck…"; "Task to complete…" → "Complete…". */
    fun tidy(s: String): String = s.trim().trimEnd('.')
        .replace(Regex("^(promise(d)? to|task to|need to|needs to|will|have to|must|i'?ll)\\s+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\bthe writer\\b", RegexOption.IGNORE_CASE), "you")
        .replaceFirstChar { it.uppercase() }

    /** Overdue for longer than this is a stale loose end, not something to bring up today. */
    const val STALE_DAYS = 14

    fun build(today: LocalDate, open: List<Promise>, changed: List<Event>, fulfilled: List<Event>, people: List<Person>, max: Int = 5): List<Item> {
        val out = mutableListOf<Item>()
        val fmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
        val recentChange = changed.filter { ChronoUnit.DAYS.between(it.date, today) in 0..7 }.associateBy { it.factId }
        // The same promise noted twice ("Visit Mum on the 29th" / "Visit on the 29th"): same due date and one's words
        // contained in the other's — keep the more detailed one.
        val deduped = open.sortedByDescending { Supersession.words(it.text).size }.fold(mutableListOf<Promise>()) { acc, p ->
            val w = Supersession.words(p.text)
            if (acc.none { o -> o.due != null && o.due == p.due && Supersession.words(o.text).containsAll(w) }) acc += p
            acc
        }
        for (p in deduped) {
            val due = p.due
            val days = due?.let { ChronoUnit.DAYS.between(today, it) }
            // A promise that changed this week says so in its own line (one item, not two).
            // "Due Thu 26 Nov, was Sunday night": only the words that changed.
            val changedNote = recentChange[p.factId]?.before?.let { before ->
                val now = p.text.lowercase().split(Regex("\\W+")).toSet()
                val was = tidy(before).split(Regex("\\s+")).filter { w -> w.lowercase().trim(',', '.') !in now }.joinToString(" ")
                    .replace(Regex("^(by|on|at|for)\\s+", RegexOption.IGNORE_CASE), "")
                if (was.isBlank()) ", changed ${recentChange[p.factId]!!.date.format(fmt)}" else ", was $was"
            } ?: ""
            val (kind, rank, reason) = when {
                days == null && ChronoUnit.DAYS.between(p.written, today) > 30 -> continue   // an undated promise from months ago is stale
                days == null -> Triple("open", 50, "From your note on ${p.written.format(fmt)}" + (p.person?.let { " — still open with $it" } ?: ""))
                days < -STALE_DAYS -> continue
                days < 0 -> Triple("overdue", 0, "Was due ${due.format(fmt)} (${-days} day${if (days == -1L) "" else "s"} ago)")
                days == 0L -> Triple("today", 10, "Due today")
                days <= 3 -> Triple("soon", 20, "Due ${due.format(fmt)} — in $days day${if (days == 1L) "" else "s"}")
                days <= 7 -> Triple("week", 30, "Due ${due.format(fmt)}")
                else -> continue
            }
            out += Item("promise:${p.factId}", kind, tidy(p.text), reason + changedNote, p.noteId, null, rank + (days?.toInt()?.coerceIn(0, 9) ?: 0))
        }
        val promiseIds = open.map { it.factId }.toSet()
        recentChange.values.filter { it.factId !in promiseIds }.forEach { c ->
            out += Item("changed:${c.factId}", "changed", tidy(c.text), "Changed ${c.date.format(fmt)}" + (c.before?.let { " — before: ${tidy(it).replaceFirstChar { ch -> ch.lowercase() }}" } ?: ""), c.noteId, null, 35)
        }
        fulfilled.filter { ChronoUnit.DAYS.between(it.date, today) in 0..7 }.forEach { k ->
            out += Item("fulfilled:${k.factId}", "fulfilled", tidy(k.text), "Promise fulfilled ${k.date.format(fmt)}", k.noteId, null, 40)
        }
        for (p in people) {
            val days = p.mentions.distinct().sorted()
            if (days.size < 3) continue
            val gaps = days.zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b) }.filter { it > 0 }.sorted()
            if (gaps.isEmpty()) continue
            val median = gaps[gaps.size / 2]
            val since = ChronoUnit.DAYS.between(days.last(), today)
            if (since >= 10 && since > median * 1.5) {
                val weeks = since / 7
                out += Item("quiet:${p.entityId}", "quiet", "You haven't mentioned ${p.name} in ${if (weeks >= 2) "$weeks weeks" else "$since days"}",
                    "Usually every ~$median days", null, p.entityId, 45 + (since / 7).toInt().coerceAtMost(4))
            }
        }
        return out.sortedBy { it.rank }.take(max)
    }
}

/** Builds the brief from the phone's memory and renders-ready A2UI messages. */
class Brief(private val g: AppGraph, private val context: Context) {
    private val prefs get() = context.getSharedPreferences("brief", Context.MODE_PRIVATE)

    /** Done = hidden for good; Later = hidden until tomorrow. */
    fun mark(key: String, action: String, today: LocalDate = LocalDate.now()) {
        prefs.edit().putString(key, if (action == "done") "done" else "until:${today.plusDays(1)}").apply()
    }

    private fun hidden(key: String, today: LocalDate): Boolean {
        val v = prefs.getString(key, null) ?: return false
        return v == "done" || (v.startsWith("until:") && runCatching { !today.isAfter(LocalDate.parse(v.removePrefix("until:")).minusDays(1)) }.getOrDefault(false))
    }

    suspend fun items(today: LocalDate = LocalDate.now()): List<BriefRules.Item> {
        val db = g.db
        val fulfilled = runCatching { db.graph().linkTargets(Traces.FULFILS).map { it.factId }.toSet() }.getOrDefault(emptySet())
        val replaced = runCatching { db.graph().linkTargets(Supersession.LINK).map { it.factId }.toSet() }.getOrDefault(emptySet())
        val commitments = db.retrieval().factsOfType("Commitment", 100).filter { it.id !in fulfilled && it.id !in replaced }
        val who = if (commitments.isEmpty()) emptyMap() else db.retrieval().entitiesForFacts(commitments.map { it.id })
            .filter { it.type == "person" }.groupBy({ it.factId }, { it.name })
        val open = commitments.map { f ->
            val written = LocalDate.parse((f.factDate ?: f.noteDate).take(10))
            BriefRules.Promise(f.id, f.summary, written, BriefRules.dueOf(f.summary, written), f.noteId, who[f.id]?.firstOrNull())
        }
        suspend fun fact(id: Long) = db.retrieval().facts(listOf(id)).firstOrNull()
        val changed = db.graph().supersedePairs().mapNotNull { p ->
            val n = fact(p.newerId) ?: return@mapNotNull null
            BriefRules.Event(n.id, n.summary, LocalDate.parse((n.factDate ?: n.noteDate).take(10)), n.noteId, fact(p.olderId)?.summary)
        }.distinctBy { it.factId }
        val fulfilledEvents = db.graph().linksOfKind(Traces.FULFILS).mapNotNull { l ->
            val done = fact(l.fromFactId) ?: return@mapNotNull null
            BriefRules.Event(done.id, done.summary, LocalDate.parse((done.factDate ?: done.noteDate).take(10)), done.noteId)
        }
        val self = db.graph().selfEntity()?.id
        val people = db.retrieval().aliases().filter { it.type == "person" && it.entityId != self }.distinctBy { it.entityId }
            .filterNot { app.brain2.extract.Validator.isStopEntity(it.canonicalName) }
            .map { a -> BriefRules.Person(a.entityId, a.canonicalName, db.memory().factsForEntity(a.entityId).map { LocalDate.parse((it.factDate ?: it.noteDate).take(10)) }) }
        return BriefRules.build(today, open, changed, fulfilledEvents, people, max = 12).filterNot { hidden(it.key, today) }.take(5)
    }

    suspend fun messages(today: LocalDate = LocalDate.now()): List<String> {
        val items = items(today)
        if (items.isEmpty()) return emptyList()
        val record = buildJsonObject {
            put("kind", "brief"); put("about", "today"); put("date", today.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)))
            put("items", JsonArray(items.map { i ->
                buildJsonObject {
                    put("key", i.key); put("kind", i.kind); put("title", i.title); put("reason", i.reason)
                    i.noteId?.let { put("note", it) }; i.entityId?.let { put("entity", it) }
                }
            }))
        }
        val d = Dataset(buildJsonObject { put("brief", record) })
        return GenUiEngine.compile(listOf(Part("brief", "DailyBrief", "d.brief", null)), d)
    }
}
