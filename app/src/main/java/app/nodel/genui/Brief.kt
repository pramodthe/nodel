package app.nodel.genui

import android.content.Context
import app.nodel.AppGraph
import app.nodel.core.time.DateResolver
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Daily brief: Nodel brings things to you, without a model call. Appointments found in the documents you kept (the
 * next seven days), and for someone who logs meals, the meal that's missing at this time of day. Each has a reason;
 * Done / Later are remembered on the device.
 */
object BriefRules {
    /**
     * [action] is the one-tap button ("Remind me", "Add to calendar", "Log lunch"); [act] says what it does:
     * "remind:<ISO time>", "calendar:<ISO time>|<title>", "ask:<what to say to Nodel>" or "camera".
     */
    data class Item(val key: String, val kind: String, val title: String, val reason: String, val noteId: Long?, val entityId: Long?, val rank: Int,
                    val action: String? = null, val act: String? = null)
    data class Appointment(val noteId: Long, val what: String, val at: LocalDateTime, val type: String?)

    /**
     * The follow-up question Home shows, if one is due: the one check-ins would ask now ("Did you send the Leeds deck to
     * Tom?"), answered with Done / Not yet / Drop it on its card as on its notification. One at a time, the one waiting
     * longest, so Home never lists several.
     *
     * @param asks Check-ins' questions with the note each came from (null for a text).
     * @return The item, first in the brief (rank 0); null when none is due today.
     */
    fun question(asks: List<Pair<app.nodel.agent.loop.LoopRules.Ask, Long?>>, today: LocalDate): Item? {
        val (a, noteId) = asks.mapNotNull { (a, note) ->
            val n = app.nodel.agent.loop.LoopRules.nextAsking(a, today) ?: return@mapNotNull null
            val day = app.nodel.agent.loop.LoopRules.askDay(a, n, today)
            if (day.isAfter(today)) null else Triple(a, note, day)
        }.minByOrNull { it.third }?.let { it.first to it.second } ?: return null
        val wrote = a.written.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
        val said = a.sentence.trim().let { if (it.length > 90) it.take(87).trimEnd() + "…" else it }
        return Item("question:${a.key}", "question", a.question, "You wrote on $wrote: “$said”", noteId, null, 0)
    }

    /**
     * A "maybe the same" question for Home: two people, places or things memory couldn't tell apart ("Is Tom the same
     * person as Tom Baker?"), answered Same, Different or Not sure on its card.
     *
     * @param what What both are, e.g. "person" ([app.nodel.chat.SameText.what]).
     * @param why Why memory wonders, e.g. "Both are linked to Acme.".
     * @param facts What memory knows of each, one line each, e.g. "Tom Baker works at Acme".
     * @return The item, after a due check-in question (rank 1).
     */
    fun same(aId: String, bId: String, a: String, b: String, what: String, why: String, facts: List<String>): Item {
        // A person's name reads as one; another thing's ("appointment") needs quotes to be read as a name.
        fun name(n: String) = if (what == "person") n else "“$n”"
        return Item("same:$aId|$bId", "same", "Is ${name(a)} the same $what as ${name(b)}?",
            (listOf(why) + facts).joinToString("\n") { it.replaceFirstChar { c -> c.uppercase() } }, null, null, 1)
    }

    /**
     * A "Still true?" question for Home: a fact the memory tidy found its own note doesn't quite say
     * ([app.nodel.memory.TidyRules.Doubt]), e.g. "Still true: you use Levetiracetam tablets?", answered Yes, No or Not
     * sure on its card.
     *
     * @param fact The fact in plain words, e.g. "you use Levetiracetam tablets".
     * @param written The day of the note it came from; null if not from a note.
     * @param said The start of that note's words.
     * @return The item, after a due check-in question and a "maybe the same" (rank 1).
     */
    fun still(factId: String, fact: String, noteId: Long?, written: LocalDate?, said: String): Item {
        val quote = said.let { if (it.length > 90) it.take(87).trimEnd() + "…" else it }
        val from = written?.let { "your note of ${it.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))}" } ?: "a note"
        return Item("still:$factId", "still", "Still true: $fact?",
            "Memory learned it from $from, whose words don't quite say it" + (if (quote.isNotEmpty()) ": “$quote”" else "."), noteId, null, 1)
    }

    /**
     * The memory tidy's documents kept twice, for Home, once per run that moved any to the trash: "You kept 6 documents
     * twice", with which, and "Put back".
     *
     * @param day The day of that run, e.g. "2026-12-11" (the item's key).
     * @return The item, after the questions (rank 2), with act "restore:<id>,<id>…".
     */
    fun copies(day: String, copies: List<app.nodel.memory.TidyRules.Copy>): Item {
        val one = copies.size == 1
        val names = copies.map { it.title }.distinct()
        val listed = if (names.size <= 3) names.joinToString(", ") else names.take(3).joinToString(", ") + " and ${names.size - 3} more"
        return Item("copies:$day", "copies", if (one) "You kept “${copies[0].title}” twice" else "You kept ${copies.size} documents twice",
            (if (one) "The later copy is in the trash" else "The later copies are in the trash ($listed)") +
                ", so nothing is counted twice. Each said the same, word for word, as the one you kept.",
            null, null, 2, "Put back", "restore:" + copies.joinToString(",") { it.noteId.toString() })
    }

    /** When "Remind me" on a promise rings: overdue or undated → tomorrow 9:00; due today → 18:00 (or in an hour); later → that day, 9:00. */
    fun remindAt(kind: String, due: LocalDate?, now: LocalDateTime): LocalDateTime = when {
        // Due today: this evening, or in 30–90 minutes (on the hour) if it's already evening.
        kind == "today" -> if (now.hour < 17) now.toLocalDate().atTime(18, 0) else now.plusMinutes(90).truncatedTo(ChronoUnit.HOURS)
        due != null && due.isAfter(now.toLocalDate()) -> due.atTime(9, 0)
        else -> now.toLocalDate().plusDays(1).atTime(9, 0)
    }

    /**
     * Beyond promises: appointments found in documents (the next 7 days) and, for someone who logs meals, the meal
     * that's missing at this time of day. Deterministic, like the rest of the brief.
     */
    fun extras(now: LocalDateTime, appointments: List<Appointment>, mealsToday: Set<String>, mealDaysThisWeek: Int): List<Item> {
        val out = mutableListOf<Item>()
        val today = now.toLocalDate()
        val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)
        val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
        appointments.filter { it.at.isAfter(now) && !it.at.isAfter(now.plusDays(7)) }.distinctBy { it.noteId to it.at }.forEach { a ->
            val days = ChronoUnit.DAYS.between(today, a.at.toLocalDate())
            val whenText = (when (days) { 0L -> "Today"; 1L -> "Tomorrow"; else -> a.at.format(day) }) + ", " + a.at.format(clock).lowercase()
            val from = from(a.type)
            out += Item("appt:${a.noteId}:${a.at}", "appointment", a.what, "$whenText · $from", a.noteId, null, 12 + days.toInt(),
                action = "Add to calendar", act = "calendar:${a.at}|${a.what}")
        }
        if (mealDaysThisWeek >= 2) {
            val missing = when (now.hour) { in 10..11 -> "breakfast"; in 14..16 -> "lunch"; in 20..22 -> "dinner"; else -> null }
            if (missing != null && missing !in mealsToday)
                out += Item("meal:$missing:$today", "meal", "No $missing logged yet", "Snap your plate and Nodel works out the calories", null, null, 25,
                    action = "Log $missing", act = "camera")
        }
        return out
    }

    /**
     * Returns where an appointment was found, for its suggestion, e.g. "from a medical document" or "from a letter".
     *
     * @param type The document's type, e.g. "medical"; null, "other" or "photo" give "from a document you kept".
     */
    fun from(type: String?): String = when (type) {
        null, "other", "photo" -> "from a document you kept"
        "medical" -> "from a medical document"
        "invoice" -> "from a bill"
        "id" -> "from an ID document"
        else -> "from a $type"
    }

    /** "by Thursday night" written on Fri 20 Nov → Thu 26 Nov; "on the 29th" → 29th. Null when the text names no day. */
    fun dueOf(text: String, written: LocalDate): LocalDate? =
        DateResolver.resolve(text, written.atTime(8, 0))?.at?.toLocalDate()?.takeIf { !it.isBefore(written) }

    /** "Promise to send the deck…" → "Send the deck…"; "Task to complete…" → "Complete…". */
    fun tidy(s: String): String = s.trim().trimEnd('.')
        .replace(Regex("^(promise(d)? to|task to|need to|needs to|will|have to|must|i'?ll)\\s+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\bthe writer\\b", RegexOption.IGNORE_CASE), "you")
        .replaceFirstChar { it.uppercase() }
}

/** Builds the brief from the phone's memory and renders-ready A2UI messages. */
class Brief(private val g: AppGraph, private val context: Context) {
    private val prefs get() = context.getSharedPreferences("brief", Context.MODE_PRIVATE)

    /** Today, or the day a test set (debug `--es brief_today 2026-12-06`, to see a Sunday's review on another day). */
    fun today(): LocalDate = prefs.getString("debug_today", null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()

    /**
     * Answers Home's "maybe the same" question: memory merges the two ("same") or keeps them apart for good
     * ("different"), as Ask's card does; "later" asks again another day. Either way no other such question comes today.
     *
     * @param key The item's key, e.g. "same:<id>|<id>".
     * @param answer "same", "different" or "later".
     */
    suspend fun answerSame(key: String, answer: String, today: LocalDate = today()) {
        prefs.edit().putString("same_day", today.toString()).apply()
        if (answer == "later") { mark(key, "later", today); return }
        val pair = g.memoryAgent.duplicates().firstOrNull { key == "same:${it.aId}|${it.bId}" } ?: return
        val r = runCatching { g.memoryAgent.settle(pair, answer == "same") }
        android.util.Log.i("NodelBrief", "maybe the same on Home: ${pair.aName} / ${pair.bName} → $answer: ${r.getOrNull()?.action ?: r.exceptionOrNull()}")
    }

    /**
     * Answers Home's "Still true?": Yes keeps the fact and it isn't asked again; No ends it as a correction
     * ([app.nodel.memory.MemoryTidy.correct]); "later" asks again another day. Either way no other such question comes
     * today.
     *
     * @param key The item's key, e.g. "still:<fact id>".
     * @param answer "yes", "no" or "later".
     */
    suspend fun answerStill(key: String, answer: String, today: LocalDate = today()) {
        prefs.edit().putString("still_day", today.toString()).apply()
        if (answer == "later") { mark(key, "later", today); return }
        val ended = answer == "no" && runCatching { app.nodel.memory.MemoryTidy(g, context).correct(key.removePrefix("still:")) }.getOrDefault(false)
        mark(key, "done", today)
        android.util.Log.i("NodelBrief", "still true on Home: $key → $answer${if (ended) " (ended as corrected)" else ""}")
    }

    /**
     * "Put back" on the documents kept twice: takes them out of the trash, and the tidy keeps them from now on.
     *
     * @param act "restore:<id>,<id>…".
     */
    suspend fun putBack(key: String, act: String) {
        val ids = act.removePrefix("restore:").split(',').mapNotNull { it.trim().toLongOrNull() }
        ids.forEach { runCatching { g.notes.restore(it) } }
        app.nodel.memory.MemoryTidy(g, context).keep(ids)
        mark(key, "done")
        android.util.Log.i("NodelBrief", "put back ${ids.size} document(s) the tidy took for copies")
    }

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
        val now = LocalDateTime.now().let { if (it.toLocalDate() == today) it else today.atTime(9, 0) }
        val appts = runCatching { db.docs().stored() }.getOrDefault(emptyList()).mapNotNull { d ->
            val at = d.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
            BriefRules.Appointment(d.noteId, d.appointmentWhat ?: d.title ?: "Appointment", at, d.type)
        }
        val week = runCatching { db.health().foodBetween(today.minusDays(7).toString(), today.toString()) }.getOrDefault(emptyList())
        val extras = BriefRules.extras(now, appts, week.filter { it.day == today.toString() }.map { it.meal }.toSet(), week.map { it.day }.distinct().size)
        // A follow-up question check-ins would ask now, answered here as on its notification.
        val question = if (!app.nodel.agent.loop.Loop.outcomesOn(context)) null else runCatching {
            val zone = java.time.ZoneId.systemDefault()
            BriefRules.question(db.outcomes().all().filter { it.question.isNotEmpty() }.map { o ->
                app.nodel.agent.loop.LoopRules.Ask(o.key, o.question, o.sentence, LocalDate.parse(o.written), LocalDate.parse(o.askOn), o.asks, o.answer,
                    o.answerAt?.let { LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), zone) }) to
                    o.source.removePrefix("doc:").removePrefix("note-").toLongOrNull()
            }, today)
        }.getOrNull()
        // One "maybe the same" question a day at most, the oldest memory flagged.
        val same = if (prefs.getString("same_day", null) == today.toString()) null else runCatching {
            val types = g.memory.ontology?.relationshipTypes().orEmpty().toSet()
            g.memoryAgent.duplicates().firstOrNull { !hidden("same:${it.aId}|${it.bId}", today) }?.let { p ->
                fun line(name: String, facts: List<String>) = facts.take(2).joinToString("; ") { app.nodel.chat.SameText.readable(it, types) }.ifEmpty { "$name: nothing else known yet" }
                BriefRules.same(p.aId, p.bId, p.aName, p.bName, app.nodel.chat.SameText.what(p.type),
                    "Both are linked to " + p.shared.take(2).joinToString(" and ") { app.nodel.chat.SameText.readable(it, types) } + ".",
                    listOf(line(p.aName, p.aFacts), line(p.bName, p.bFacts)))
            }
        }.getOrNull()
        // One "Still true?" a day at most, about a fact the memory tidy found its note doesn't quite say.
        val still = if (prefs.getString("still_day", null) == today.toString()) null else runCatching {
            val types = g.memory.ontology?.relationshipTypes().orEmpty().toSet()
            app.nodel.memory.MemoryTidy(g, context).doubts().firstOrNull { !hidden("still:${it.factId}", today) }?.let { d ->
                BriefRules.still(d.factId, app.nodel.chat.SameText.readable(d.fact, types), d.noteId,
                    d.written?.let { runCatching { LocalDate.parse(it) }.getOrNull() }, d.said)
            }
        }.getOrNull()
        // The documents the memory tidy found kept twice, once, until Got it or Put back.
        val copies = runCatching {
            app.nodel.memory.MemoryTidy(g, context).copies()?.takeIf { (day, list) -> list.isNotEmpty() && !hidden("copies:$day", today) }
                ?.let { (day, list) -> BriefRules.copies(day, list) }
        }.getOrNull()
        return (listOfNotNull(question, same, still, copies) + extras.sortedBy { it.rank }.filterNot { hidden(it.key, today) }).take(max)
    }

    /** How many items Home shows; the rest wait for tomorrow's brief or a Done. */
    var max = 3

    suspend fun messages(today: LocalDate = today()): List<String> {
        val items = items(today)
        // After the suggestions, one card at a time, each until "Got it": the week's review (Sunday and Monday), else what
        // the user wrote this day a month or more ago (it has its day), else a pattern in the notes (the strongest not yet
        // seen; it comes back only when new notes change its counts). The next one shows once this one is dismissed.
        val week = WeekRules.weekShown(today)?.takeIf { !hidden("week:$it", today) }?.let { runCatching { WeekReview(g).review(it) }.getOrNull() }
        val otd = if (week != null) null else runCatching { OnThisDay(g).review(today) }.getOrNull()?.takeIf { !hidden(it.key, today) }
        val pattern = if (week != null || otd != null) null
            else runCatching { app.nodel.patterns.Patterns(g).find() }.getOrNull()?.firstOrNull { !hidden(it.key, today) }
                ?.let { WeekRules.Review(it.key, "A pattern, in your notes", app.nodel.patterns.PatternRules.lines(it, today)) }
        if (items.isEmpty() && week == null && otd == null && pattern == null) return emptyList()
        val record = buildJsonObject {
            put("kind", "brief"); put("about", "today"); put("date", today.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)))
            put("items", JsonArray(items.map { i ->
                buildJsonObject {
                    put("key", i.key); put("kind", i.kind); put("title", i.title); put("reason", i.reason)
                    i.noteId?.let { put("note", it) }; i.entityId?.let { put("entity", it) }
                    i.action?.let { put("action", it) }; i.act?.let { put("act", it) }
                }
            }))
        }
        val d = Dataset(buildJsonObject {
            if (items.isNotEmpty()) put("brief", record)
            week?.let { w ->
                put("week", buildJsonObject {
                    put("kind", "week"); put("key", w.key); put("title", w.title)
                    put("lines", JsonArray(w.lines.map { l -> buildJsonObject { put("kind", l.kind); put("text", l.text) } }))
                })
            }
            otd?.let { o ->
                put("otd", buildJsonObject {
                    put("kind", "week"); put("key", o.key); put("title", o.title)
                    put("lines", JsonArray(o.lines.map { l -> buildJsonObject { put("kind", l.kind); put("text", l.text) } }))
                })
            }
            pattern?.let { p ->
                put("pattern", buildJsonObject {
                    put("kind", "week"); put("key", p.key); put("title", p.title)
                    put("lines", JsonArray(p.lines.map { l -> buildJsonObject { put("kind", l.kind); put("text", l.text) } }))
                })
            }
        })
        return GenUiEngine.compile(listOfNotNull(
            items.takeIf { it.isNotEmpty() }?.let { Part("brief", "DailyBrief", "d.brief", "Nodel suggests") },
            week?.let { Part("week", "WeekReview", "d.week", "Your week") },
            otd?.let { Part("otd", "WeekReview", "d.otd", "On this day") },
            pattern?.let { Part("pattern", "WeekReview", "d.pattern", "A pattern") },
        ), d)
    }
}
