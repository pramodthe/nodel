package app.brain2.genui

import app.brain2.AppGraph
import app.brain2.core.data.NoteDoc
import app.brain2.core.time.DateResolver
import app.brain2.memory.MemoryGraph
import app.brain2.memory.WhoIs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Step 1 of generative UI (R30): gathers what a question could need into a [Dataset], on the phone.
 *
 * The data comes from memory's graph (people, how they connect, what the user said, as relate-memory learned it)
 * and from Brain2's own records (to-dos and reminders, receipts, notes). A record is added only when the question makes
 * it relevant, so the writer's menu stays short. Every record has a `kind` that components accept; the writer only
 * ever sees the dataset's shape ([Dataset.shape]), never its values.
 */
class Gatherer(private val g: AppGraph) {

    /**
     * What the question asks for, worked out from its words and the people it names.
     *
     * @property people The people named, in order of length of name (see [MemoryGraph.peopleIn]).
     */
    data class Signals(
        val people: List<String>, val wantsMoney: Boolean, val wantsPromises: Boolean, val wantsPeople: Boolean,
        val wantsTimeline: Boolean, val wantsPath: Boolean, val prepare: Boolean, val why: Boolean,
    ) {
        /** True if the question asks for something a card shows better than text. */
        val any get() = people.isNotEmpty() || wantsMoney || wantsPromises || wantsPeople || wantsTimeline || wantsPath || why
    }

    /**
     * Gathers the records [question] could need.
     *
     * @param question As asked, e.g. "Prepare me for Priya".
     * @param now The phone's time, for "last week", due dates and drafts.
     * @param mg Memory's graph; read from memory when null.
     * @return The records and what the question asks for. The dataset is empty when nothing fits.
     */
    suspend fun gather(question: String, now: LocalDateTime = LocalDateTime.now(), mg: MemoryGraph? = null): Pair<Dataset, Signals> {
        val graph = mg ?: g.noteMemory.graph()
        val t = question.lowercase()
        val named = graph?.peopleIn(question).orEmpty()
        val today = now.toLocalDate()
        val period = period(question, today)
        val sig = Signals(
            people = named.map { graph!!.display(it) },
            wantsMoney = MONEY.containsMatchIn(t),
            wantsPromises = PROMISES.containsMatchIn(t) || PREPARE.containsMatchIn(t),
            wantsPeople = PEOPLE.containsMatchIn(t),
            wantsTimeline = TIMELINE.containsMatchIn(t) || (period != null && !MONEY.containsMatchIn(t)),
            wantsPath = named.size >= 2 && CONNECTED.containsMatchIn(t),
            prepare = PREPARE.containsMatchIn(t),
            why = WHY.containsMatchIn(t),
        )
        val root = buildJsonObject {
            if (graph != null) named.take(2).forEachIndexed { i, e -> put(if (i == 0) "person" else "person2", person(graph, e, today)) }
            if (graph != null && sig.wantsPath) path(graph, named[0], named[1])?.let { put("path", it) }
            if (sig.wantsPromises || named.isNotEmpty()) promises(sig.people.firstOrNull(), today)?.let { put("promises", it) }
            if (sig.wantsMoney) put("money", money(period, today))
            if (graph != null && sig.wantsPeople) put("people", people(graph, today))
            if (sig.wantsTimeline) timeline(graph, period ?: (today.minusDays(6) to today), named.firstOrNull())?.let { put("timeline", it) }
            drafts(question, sig.people.firstOrNull(), now)?.let { put("draft", it) }
            if (sig.why) decision(question, graph)?.let { put("decision", it) }
        }
        return Dataset(root) to sig
    }

    // ------------------------------------------------------------------ records

    /** One person: who they are to the user, what's ahead, what memory holds with the user's words, and links. */
    private fun person(mg: MemoryGraph, e: MemoryGraph.Entity, today: LocalDate): JsonObject {
        val name = mg.display(e)
        val facts = mg.factsOf(e)
        val aliases = mg.aliasesOf(e)
        val profile = WhoIs.profile(name, listOf(WhoIs.Person(name, aliases)),
            facts.mapNotNull { f -> WhoIs.Fact(side(mg, f.source) ?: return@mapNotNull null, f.type, side(mg, f.target) ?: f.value ?: return@mapNotNull null, f.quote) })
        val you = mg.you?.let { mg.same(it) }.orEmpty()
        // Who they are to the user: what the user calls them, else a fact from them to the user ("Knows you").
        val subtitle = aliases.firstOrNull()?.let { "Your $it" }
            ?: facts.firstOrNull { it.target in you }?.let { f -> MemoryGraph.verb(f.type).replaceFirstChar { it.uppercase() } + " you" }
            ?: "In your memory"
        val notes = facts.mapNotNull { it.noteId }.distinct().size
        val since = facts.mapNotNull { it.from }.minOrNull()
        return buildJsonObject {
            put("kind", "person"); put("about", name); put("id", name); put("name", name); put("subtitle", subtitle)
            listOfNotNull(since?.let { "In your notes since ${it.format(MONTH)}" }, "$notes ${if (notes == 1) "note" else "notes"}".takeIf { notes > 0 })
                .joinToString(" · ").takeIf { it.isNotBlank() }?.let { put("line", it) }
            put("items", JsonArray(profile?.lines.orEmpty().map { (s, q) -> buildJsonObject { put("text", s); q?.let { put("quote", it) } } }))
            profile?.more?.takeIf { it > 0 }?.let { put("more", it) }
            put("next", record("facts", name, facts.filter { it.from?.isBefore(today) == false }.sortedBy { it.from }.take(3).mapNotNull { factRow(mg, it) }))
            put("recent", record("facts", name, facts.filter { it.from?.isBefore(today) != false }.take(6).mapNotNull { factRow(mg, it) }))
            put("relations", record("relations", name, facts.filter { f -> f.target != null && f.source !in you && f.target !in you }
                .mapNotNull { f ->
                    val other = if (f.source in mg.same(e)) f.target else f.source
                    val o = mg.entity(other) ?: return@mapNotNull null
                    buildJsonObject {
                        put("label", MemoryGraph.verb(f.type).replaceFirstChar { it.uppercase() }); put("name", mg.display(o))
                        if (o.type == "PERSON") put("entity", mg.display(o))
                    }
                }.distinctBy { it.toString() }.take(8)))
            put("quotes", record("quotes", name, facts.filter { !it.quote.isNullOrBlank() }.distinctBy { it.quote!!.trim().lowercase() }.take(4).map { f ->
                buildJsonObject { put("quote", f.quote!!.trim()); put("date", f.from?.format(DAY) ?: ""); f.noteId?.let { put("note", it) } }
            }))
        }
    }

    private fun side(mg: MemoryGraph, id: String?): String? = mg.entity(id)?.let { if (it.you) "user" else mg.display(it) }

    /** How two people are connected, step by step. */
    private fun path(mg: MemoryGraph, a: MemoryGraph.Entity, b: MemoryGraph.Entity): JsonObject? {
        val steps = mg.path(a, b) ?: return null
        return record("path", "${mg.display(a)} and ${mg.display(b)}", steps.map { (e, how) ->
            buildJsonObject { put("name", mg.display(e)); if (how.isNotBlank()) put("edge", how) }
        }, extra = { put("from", mg.display(a)); put("to", mg.display(b)) })
    }

    /** Open to-dos and reminders, about [person] if one is named (null when they have none). */
    private suspend fun promises(person: String?, today: LocalDate): JsonObject? {
        val open = g.db.actions().open()
        val rows = if (person == null) open else open.filter { a -> Regex("(?i)(?<![\\p{L}])" + Regex.escape(person) + "(?![\\p{L}])").containsMatchIn(a.text) }
        if (person != null && rows.isEmpty()) return null
        return record("promises", person ?: "you", rows.take(8).map { a ->
            buildJsonObject {
                put("date", java.time.Instant.ofEpochMilli(a.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(DAY))
                put("text", a.text); put("actionId", a.id)
                a.dueAt?.let { runCatching { LocalDateTime.parse(it).toLocalDate() }.getOrNull() }?.let { due ->
                    put("due", due.format(DAY)); if (due.isBefore(today)) put("overdue", true)
                }
            }
        })
    }

    /** Spending in [period] (the last 90 days by default): receipts and "spent £…" notes, each purchase once. */
    private suspend fun money(period: Pair<LocalDate, LocalDate>?, today: LocalDate): JsonObject {
        val (from, to) = period ?: (today.minusDays(89) to today)
        val receipts = g.db.docs().stored().filter { it.type == NoteDoc.Type.RECEIPT && amount(it.total.orEmpty()) != null }
            .mapNotNull { d -> day(d.docDate ?: d.noteDate)?.let { Purchase(it, d.merchant ?: d.title ?: "Receipt", amount(d.total!!)!!, d.noteId) } }
        val typed = g.db.notes().between(from.toString(), to.toString())
            .filter { it.kind == app.brain2.core.data.Note.Kind.TEXT || it.kind == app.brain2.core.data.Note.Kind.VOICE }
            .filter { SPENT.containsMatchIn(it.text) && !INCOME.containsMatchIn(it.text) }
            .mapNotNull { n -> amount(n.text)?.let { v -> day(n.noteDate)?.let { Purchase(it, item(n.text), v, n.id) } } }
        var all = merge(receipts.filter { !it.date.isBefore(from) && !it.date.isAfter(to) } + typed)
        var label = if (period == null) "Last 90 days" else "${from.format(DAY)} – ${to.format(DAY)}"
        if (all.isEmpty() && period == null) { all = merge(receipts + typed).sortedByDescending { it.date }.take(8); label = "Recent" }
        val sum = all.sumOf { it.amount }
        val first = (all.minOfOrNull { it.date } ?: from).let { if (period == null) it else from }.with(DayOfWeek.MONDAY)
        val last = if (period == null) (all.maxOfOrNull { it.date } ?: to) else to
        // At most 12 weeks: the newest ones, so the chart never leaves out the latest week the total counts.
        val weeks = (ChronoUnit.WEEKS.between(first, last.with(DayOfWeek.MONDAY)) + 1).toInt().coerceIn(1, 12)
        val firstShown = maxOf(first, last.with(DayOfWeek.MONDAY).minusWeeks(weeks - 1L))
        return buildJsonObject {
            put("kind", "money"); put("about", label); put("period", label); put("total", gbp(sum))
            put("stats", record("stats", "spending", listOf(
                stat("Purchases", all.size.toString()),
                stat("Largest", all.maxOfOrNull { it.amount }?.let(::gbp) ?: "—"),
                stat("Average", if (all.isEmpty()) "—" else gbp(sum / all.size)),
            )))
            put("byWeek", record("series", "spending", (0 until weeks).map { w ->
                val ws = firstShown.plusWeeks(w.toLong())
                val v = all.filter { !it.date.isBefore(ws) && it.date.isBefore(ws.plusWeeks(1)) }.sumOf { it.amount }
                buildJsonObject { put("label", ws.format(DAY)); put("value", v); put("display", gbp(v)) }
            }, extra = { put("label", "By week") }))
            put("purchases", record("purchases", "spending", all.sortedByDescending { it.date }.map { p ->
                buildJsonObject { put("date", p.date.format(DAY)); put("text", p.what); put("amount", gbp(p.amount)); put("note", p.noteId) }
            }))
        }
    }

    private data class Purchase(val date: LocalDate, val what: String, val amount: Double, val noteId: Long)

    // The same purchase kept twice (a receipt photo and a typed note) counts once: same amount within two days.
    private fun merge(ps: List<Purchase>): List<Purchase> = ps.sortedBy { it.date }.fold(mutableListOf<Purchase>()) { acc, p ->
        if (acc.none { it.amount == p.amount && kotlin.math.abs(it.date.toEpochDay() - p.date.toEpochDay()) <= 2 }) acc += p
        acc
    }

    /** Everyone memory knows, with who they are to the user and when they last came up. */
    private fun people(mg: MemoryGraph, today: LocalDate): JsonObject {
        val you = mg.you?.let { mg.same(it) }.orEmpty()
        return record("people", "everyone", mg.people.map { p ->
            val facts = mg.factsOf(p)
            val rel = mg.aliasesOf(p).firstOrNull()?.replaceFirstChar { it.uppercase() }
                ?: facts.firstOrNull { it.source in you || it.target in you }?.let { MemoryGraph.verb(it.type).replaceFirstChar { c -> c.uppercase() } }
                ?: "—"
            val last = facts.mapNotNull { it.from }.filter { !it.isAfter(today) }.maxOrNull()
            Triple(p, rel, last)
        }.sortedByDescending { it.third ?: LocalDate.MIN }.map { (p, rel, last) ->
            buildJsonObject { put("name", mg.display(p)); put("relationship", rel); put("lastSeen", last?.let { ago(it, today) } ?: "—"); put("entity", mg.display(p)) }
        })
    }

    /** What happened in [period]: memory's dated facts (about [person] if named), else the notes written then. */
    private suspend fun timeline(mg: MemoryGraph?, period: Pair<LocalDate, LocalDate>, person: MemoryGraph.Entity?): JsonObject? {
        val (from, to) = period
        val label = if (from == to) from.format(DAY) else "${from.format(DAY)} – ${to.format(DAY)}"
        val facts = mg?.let { m -> (person?.let { m.factsOf(it, all = true) } ?: m.facts)
            .filter { f -> f.from?.let { !it.isBefore(from) && !it.isAfter(to) } == true }.sortedBy { it.from }.mapNotNull { factRow(m, it) } }.orEmpty()
        val rows = facts.ifEmpty {
            g.db.notes().between(from.toString(), to.toString()).filter { it.kind != app.brain2.core.data.Note.Kind.DOCUMENT && it.text.isNotBlank() }
                .map { n -> buildJsonObject { put("date", day(n.noteDate)?.format(DAY) ?: n.noteDate); put("text", firstLine(n.text)); put("note", n.id) } }
        }
        return if (rows.isEmpty()) null else record("facts", label, rows.distinctBy { it["text"].toString() }.take(12))
    }

    /**
     * Editable drafts for forms, filled from the question. Only for a request to do something ("remind me…",
     * "plan…", "log £12…", "make a note…"): the user edits and confirms before anything happens.
     */
    private fun drafts(question: String, person: String?, now: LocalDateTime): JsonObject? {
        val d = Drafts.of(question, person, now) ?: return null
        return buildJsonObject { d.forEach { (k, v) -> put(k, v) } }
    }

    /** The decision a "why" question is about: the note that says what was decided, with its reason. */
    private suspend fun decision(question: String, mg: MemoryGraph?): JsonObject? {
        val words = words(question) - STOP
        if (words.isEmpty()) return null
        val notes = g.db.notes().between(LocalDate.now().minusYears(2).toString(), LocalDate.now().toString())
            .filter { DECIDED.containsMatchIn(it.text) }
        val best = notes.map { n -> n to (words intersect words(n.text)).size }.filter { it.second > 0 }.maxByOrNull { it.second }?.first ?: return null
        val sentences = best.text.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotBlank() }
        val sentence = sentences.firstOrNull { DECIDED.containsMatchIn(it) } ?: firstLine(best.text)
        // The reason in the user's words: a "because…" anywhere in the note, else the sentence after the decision.
        val reason = Regex("(?i)\\b(?:because|since|so that)\\b\\s+([^.!?]+)").find(best.text)?.groupValues?.get(1)?.trim()
            ?: sentences.getOrNull(sentences.indexOf(sentence) + 1)?.trimEnd('.', '!')
        val noted = day(best.noteDate)
        // What it led to: later notes that name at least two of the same people, places or things.
        val names = proper(best.text)
        val later = noted?.let { g.db.notes().between(it.plusDays(1).toString(), LocalDate.now().toString()) }.orEmpty()
            .filter { (proper(it.text) intersect names).size >= 2 }.take(3)
        return buildJsonObject {
            // "about" goes to the writer in the data's shape: it says what the record is, never the note's words.
            put("kind", "decision"); put("about", "a decision"); put("date", noted?.format(DAY) ?: best.noteDate)
            put("text", sentence.trimEnd('.')); put("note", best.id); put("quote", sentence)
            reason?.let { put("reason", it) }
            put("because", JsonArray(emptyList())); put("replacedBy", JsonArray(emptyList())); put("replaces", JsonArray(emptyList()))
            put("ledTo", JsonArray(later.map { n -> buildJsonObject { put("date", day(n.noteDate)?.format(DAY) ?: n.noteDate); put("text", firstLine(n.text)); put("note", n.id) } }))
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun factRow(mg: MemoryGraph, f: MemoryGraph.Fact): JsonObject? {
        val text = mg.sentence(f) ?: return null
        return buildJsonObject {
            put("date", f.from?.format(DAY) ?: ""); put("text", text); f.noteId?.let { put("note", it) }; put("type", f.type)
            if (f.replacedBy != null) put("changed", mg.fact(f.replacedBy)?.from?.let { "changed ${it.format(DAY)}" } ?: "changed")
        }
    }

    private fun record(kind: String, about: String, items: List<JsonObject>, extra: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject {
        put("kind", kind); put("about", about); put("items", JsonArray(items)); extra()
    }

    private fun stat(label: String, value: String) = buildJsonObject { put("label", label); put("value", value) }

    companion object {
        private val MONEY = Regex("\\b(spend|spent|spending|cost|costs|paid|money|bought|budget|purchases?)\\b")
        private val PROMISES = Regex("\\b(need to do|to-?dos?|promis(e|es|ed)|owe|owed|said i would|said i'd|open loops|commitments?|what do i need|still (holding|owe|need))\\b")
        private val PREPARE = Regex("\\b(prepare me|prep me|before i (see|meet)|catch me up on)\\b")
        private val PEOPLE = Regex("\\b(people in my life|who do i know|my people|everyone i know|list (the )?people|who are the people)\\b")
        private val TIMELINE = Regex("\\b(what happened|summari[sz]e|recap|timeline|what did i do)\\b")
        private val CONNECTED = Regex("\\b(connected|connection|related|relationship between|know each other|linked|how (do|does) .+ know)\\b")
        private val WHY = Regex("\\b(why did i|why do i|reason|what made me|how come|what led)\\b")
        private val SPENT = Regex("(?i)\\b(spent|paid|bought|cost)\\b")
        private val INCOME = Regex("(?i)\\b(invoice[sd]?|received|earned|paid me|refund(ed)?|income|salary)\\b")
        private val DECIDED = Regex("(?i)\\b(decided|decide|chose|choose|went with|picked|switched to|going with|settled on)\\b")
        private val STOP = setOf("why", "did", "decide", "decided", "what", "made", "the", "and", "for", "with", "how", "come", "reason", "led", "that", "this", "was", "you", "your", "about")
        private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
        private val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.UK)

        private fun day(iso: String?): LocalDate? = iso?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.toSet()
        // Capitalised words ("Leeds", "Tom"): the names in a note, without words that only start a sentence.
        internal fun proper(s: String) = Regex("\\b[A-Z][\\p{L}]{2,}\\b").findAll(s).map { it.value }.toSet() - CAPS
        private val CAPS = setOf("The", "This", "That", "Then", "They", "There", "She", "Her", "His", "And", "But", "Also", "Decided",
            "Today", "Yesterday", "Tomorrow", "Finally", "Proper", "Just", "Need", "Got", "Had", "Was", "Our", "Its", "What", "When",
            "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        private fun firstLine(s: String) = s.trim().lineSequence().first().let { if (it.length > 120) it.take(117).trimEnd() + "…" else it }
        private fun gbp(v: Double) = if (v % 1.0 == 0.0) "£%,.0f".format(Locale.UK, v) else "£%,.2f".format(Locale.UK, v)

        /** Returns the first amount in pounds in [text], e.g. 12.5 for "Spent £12.50 on lunch"; null if none. */
        fun amount(text: String): Double? =
            Regex("£\\s?(\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?)|(\\d+(?:\\.\\d{1,2})?)\\s?(?:pounds|GBP)", RegexOption.IGNORE_CASE).find(text)
                ?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] }.replace(",", "").toDoubleOrNull() }

        /**
         * Returns what a note's purchase was, from the sentence with the amount: "Lunch at Bond Street café" for
         * "Spent £12.50 on lunch at Bond Street café.", "Paid Rosa my half of the holding deposit" for "Paid Rosa my
         * half of the holding deposit, £150." At most 70 characters.
         */
        fun item(text: String): String {
            val s = text.split(Regex("(?<=[.!?])\\s+|\\n")).firstOrNull { amount(it) != null }?.trim() ?: firstLine(text)
            val spentOn = Regex("(?i)^(?:i )?spent £\\s?[\\d.,]+\\s+(?:on|for)\\s+(.+)$").find(s)?.groupValues?.get(1)
            val out = (spentOn ?: s.replace(Regex("(?i)[,(]?\\s*(?:for|of|at|costing|cost|was)?\\s*£\\s?\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\)?"), ""))
                .trim().trimEnd('.', ',', '!', ' ').replaceFirstChar { it.uppercase() }.ifBlank { "Purchase" }
            return if (out.length > 70) out.take(67).trimEnd() + "…" else out
        }

        /** Returns "Today", "3 days ago", "2 weeks ago" or the month, for when someone last came up. */
        fun ago(d: LocalDate, today: LocalDate): String {
            val n = ChronoUnit.DAYS.between(d, today)
            return when { n <= 0 -> "Today"; n == 1L -> "Yesterday"; n < 14 -> "$n days ago"; n < 60 -> "${n / 7} weeks ago"; else -> d.format(MONTH) }
        }

        /**
         * Returns the days a question is about, both included: "today", "yesterday", "this week", "last week",
         * "this month", "last month", "last 30 days", or a month by name ("in October": the latest October not in
         * the future). Null if it names no period.
         */
        fun period(question: String, today: LocalDate): Pair<LocalDate, LocalDate>? {
            val t = question.lowercase()
            Regex("\\b(?:last|past) (\\d{1,3}) days\\b").find(t)?.let { return today.minusDays(it.groupValues[1].toLong() - 1) to today }
            return when {
                Regex("\\byesterday\\b").containsMatchIn(t) -> today.minusDays(1) to today.minusDays(1)
                Regex("\\btoday\\b").containsMatchIn(t) -> today to today
                Regex("\\blast week\\b").containsMatchIn(t) -> today.with(DayOfWeek.MONDAY).minusWeeks(1).let { it to it.plusDays(6) }
                Regex("\\bthis week\\b").containsMatchIn(t) -> today.with(DayOfWeek.MONDAY) to today
                Regex("\\blast month\\b").containsMatchIn(t) -> today.minusMonths(1).withDayOfMonth(1).let { it to it.withDayOfMonth(it.lengthOfMonth()) }
                Regex("\\bthis month\\b").containsMatchIn(t) -> today.withDayOfMonth(1) to today
                else -> Month.entries.firstOrNull { m -> Regex("\\b(in|during|for|of) ${m.getDisplayName(TextStyle.FULL, Locale.UK).lowercase()}\\b").containsMatchIn(t) }?.let { m ->
                    val y = if (m.value > today.monthValue) today.year - 1 else today.year
                    val start = LocalDate.of(y, m, 1)
                    start to minOf(start.withDayOfMonth(start.lengthOfMonth()), today)
                }
            }
        }
    }
}

/**
 * Drafts for the forms in a card, read from a request to do something. Pure, so it is unit-tested.
 *
 * Only clear requests get a draft: "remind me to…", "plan / arrange / book … (with someone, at a time)", "log £12
 * for lunch", "make a note…". A statement such as "I spent £12 on lunch" is saved as a note by Ask, not drafted.
 */
object Drafts {
    private val REMIND = Regex("(?i)^\\s*(please )?(remind me( to)?|set (a )?reminder( to)?|add (a )?reminder( to)?|don'?t let me forget( to)?)\\s*")
    private val EVENT = Regex("(?i)^\\s*(please )?(plan|arrange|organi[sz]e|book|schedule)( a| an| my)?\\s+")
    // "Book club is at Rosa's", "Plan B is to take the train": a statement, not a plan.
    private val STATEMENT = Regex("(?i)^\\s*\\S+\\s+\\S+\\s+(is|are|was|were|has|had)\\b")
    // A reminder, alarm, timer, to-do or note is the agent's or the phone's, never a calendar event or an expense.
    private val NOT_A_FORM = Regex("(?i)\\b(remind(er)?|alarm|timer|to-?do|task|note|wake me)\\b")
    private val EXPENSE = Regex("(?i)^\\s*(please )?((log|record|track)( an?)?( expense| purchase| spend(ing)?)?( of)?|add (an? )?(expense|purchase)( of)?)\\s*(?=.*(£\\s?\\d|\\d+\\s?(pounds|GBP)))")
    private val NOTE = Regex("(?i)^\\s*(please )?(make a note( that)?|draft a note( that)?|write a note( that)?|jot down|write down)[:,]?\\s*")
    private val WHEN_TAIL = Regex("(?i)\\s+(on |at |this |next |by )?(today|tonight|tomorrow|monday|tuesday|wednesday|thursday|friday|saturday|sunday|next week|this week|\\d{1,2}(:\\d{2})?\\s?(am|pm)|\\d{1,2}(st|nd|rd|th)( of \\w+)?).*$")

    /**
     * Returns the drafts in [request], keyed "reminder", "event", "expense" or "note", each a record with its kind
     * ("draft.reminder"…) and fields; null if it isn't a request a form fits.
     *
     * @param person The person the request names, for an event's invitee.
     */
    fun of(request: String, person: String?, now: LocalDateTime): Map<String, JsonObject>? {
        val t = request.trim()
        val resolved = DateResolver.resolve(t, now)
        val out = LinkedHashMap<String, JsonObject>()
        when {
            REMIND.containsMatchIn(t) -> out["reminder"] = buildJsonObject {
                put("kind", "draft.reminder"); put("about", "a reminder")
                put("text", clean(t.replace(REMIND, "").replace(WHEN_TAIL, "")))
                put("when", (resolved?.at ?: now.plusDays(1).withHour(9).withMinute(0)).withSecond(0).withNano(0).toString())
                person?.let { put("person", it) }
            }
            EXPENSE.containsMatchIn(t) && !NOT_A_FORM.containsMatchIn(t) -> Gatherer.amount(t)?.let { a ->
                out["expense"] = buildJsonObject {
                    put("kind", "draft.expense"); put("about", "a purchase"); put("amount", "%.2f".format(Locale.UK, a))
                    put("what", clean(t.replace(EXPENSE, "").replace(Regex("(?i)£\\s?\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*(on|for)?\\s*"), "")
                        .replace(Regex("(?i)\\s+(today|yesterday|this (morning|afternoon|evening)|tonight|last night)\\b.*$"), "")).ifBlank { "Purchase" })
                    put("date", now.toLocalDate().toString())
                }
            }
            NOTE.containsMatchIn(t) -> out["note"] = buildJsonObject {
                put("kind", "draft.note"); put("about", "a new note"); put("text", clean(t.replace(NOTE, "")))
            }
            EVENT.containsMatchIn(t) && !STATEMENT.containsMatchIn(t) && !NOT_A_FORM.containsMatchIn(t) && resolved != null -> out["event"] = buildJsonObject {
                put("kind", "draft.event"); put("about", "a calendar event")
                put("title", clean(t.replace(EVENT, "").replace(WHEN_TAIL, "")))
                // No time given: a social plan goes in the evening, not at the resolver's 9 am.
                val at = when { resolved == null -> now.plusDays(1).withHour(19).withMinute(0); !resolved.hadTime -> resolved.at.withHour(19).withMinute(0); else -> resolved.at }
                put("when", at.withSecond(0).withNano(0).toString())
                Regex("\\bat ([A-Z][\\p{L}\\p{N}'’ ]{2,30})").find(t)?.let { put("place", it.groupValues[1].trim()) }
                person?.let { put("invitee", it) }
            }
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun clean(s: String) = s.trim().trimEnd('.', '?', '!').replaceFirstChar { it.uppercase() }
}
