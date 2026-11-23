package app.brain2.genui

import app.brain2.AppGraph
import app.brain2.agent.AgentOutcome
import app.brain2.agent.DateResolver
import app.brain2.agent.Tool
import app.brain2.data.FactSource
import app.brain2.extract.Validator
import app.brain2.graph.Ontology
import app.brain2.graph.PathStep
import app.brain2.graph.Relation
import app.brain2.retrieval.ContextPacket
import app.brain2.retrieval.Query
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Step 1 of GenUI: gather everything the request could need into a [Dataset] (on-device, deterministic, from the
 * context graph and Room). Records are only added when the request makes them relevant, so the writer's menu stays short.
 */
class Gatherer(private val g: AppGraph) {

    data class Signals(val entityIds: List<Long>, val wantsMoney: Boolean, val wantsPromises: Boolean, val wantsPeople: Boolean,
                       val wantsTimeline: Boolean, val wantsPath: Boolean, val prepare: Boolean)

    /** Superseded fact id → date it changed (rows show it struck through with "changed …"). */
    private var changed: Map<Long, String> = emptyMap()

    suspend fun gather(q: Query, preview: AgentOutcome.Preview? = null, now: LocalDateTime = LocalDateTime.now()): Pair<Dataset, Signals> {
        changed = runCatching { g.db.graph().supersededFacts().associate { it.factId to it.changedOn.take(10) } }.getOrDefault(emptyMap())
        val t = q.text.lowercase()
        val ids = ContextPacket.resolveEntities(g.db, q).filter { id -> g.db.memory().entity(id)?.let { !Validator.isStopEntity(it.canonicalName) } == true }
        val sig = Signals(
            entityIds = ids,
            wantsMoney = q.intent == "money" || MONEY.containsMatchIn(t),
            wantsPromises = q.intent == "commitments" || PROMISES.containsMatchIn(t) || PREPARE.containsMatchIn(t),
            wantsPeople = PEOPLE.containsMatchIn(t) || (q.isPeople && ids.isEmpty()),
            wantsTimeline = q.start != null && (q.intent == "period_summary" || TIMELINE.containsMatchIn(t)),
            wantsPath = ids.size >= 2 && ContextPacket.CONNECTED.containsMatchIn(t),
            prepare = PREPARE.containsMatchIn(t),
        )
        val self = g.db.graph().selfEntity()
        val root = buildJsonObject {
            ids.take(2).forEachIndexed { i, id -> person(id, self?.id)?.let { put(if (i == 0) "person" else "person2", it) } }
            if (sig.wantsPath) put("path", path(ids[0], ids[1]))
            else if (ids.isNotEmpty() && self != null && ids[0] != self.id && (q.isPeople || sig.prepare)) put("path", path(self.id, ids[0]))
            if (sig.wantsPromises || ids.isNotEmpty()) promises(ids.firstOrNull().takeIf { ids.isNotEmpty() })?.let { put("promises", it) }
            if (sig.wantsMoney) put("money", money(q.start, q.end, now.toLocalDate()))
            if (sig.wantsPeople) put("people", people(self?.id))
            if (sig.wantsTimeline) put("timeline", timeline(q.start!!, q.end ?: q.start, ids.firstOrNull()))
            drafts(q, preview, ids, now)?.let { put("draft", it) }
            if (WHY.containsMatchIn(t)) decision(q.text)?.let { put("decision", it) }
        }
        return Dataset(root) to sig
    }

    // ------------------------------------------------------------------ records

    private suspend fun person(id: Long, selfId: Long?): JsonObject? {
        val e = g.db.memory().entity(id) ?: return null
        val rels = g.contextGraph.relations(id)
        val facts = g.db.memory().factsForEntity(id)
        val toYou = rels.firstOrNull { it.otherId == selfId }
        val attr = Regex("\"relationship\"\\s*:\\s*\"([^\"]+)\"").find(e.attributesJson)?.groupValues?.get(1)?.takeIf { it.length <= 16 && " who " !in it }
        // Who they are to *you* first; else their closest typed relationship ("Daniel's sister"); the model's free-text
        // attribute only when the graph knows nothing (it is often relative to someone else, e.g. "sister").
        val familyOut = rels.firstOrNull { it.outgoing && it.predicate == "family_of" && it.qualifier != null && it.otherId != selfId }
        val subtitle = toYou?.let { pill(it).first.removePrefix("Your ").replaceFirstChar { c -> c.uppercase() } }
            ?: familyOut?.let { "${it.other}'s ${it.qualifier}" }
            // The model's label is often relative to someone else ("sister" of Daniel): use it only when it isn't a family role.
            ?: attr?.takeIf { a -> rels.none { it.predicate == "family_of" && it.qualifier?.contains(a, ignoreCase = true) == true } }?.replaceFirstChar { it.uppercase() }
            ?: Ontology.Cls.of(e.type)?.table ?: e.type
        val nowMonth = LocalDate.now().withDayOfMonth(1)
        return buildJsonObject {
            put("kind", "person"); put("about", e.canonicalName); put("id", e.id)
            put("name", e.canonicalName); put("subtitle", subtitle)
            put("stats", record("stats", e.canonicalName, listOf(
                stat("Known since", month(e.firstSeen)), stat("Memories", facts.size.toString()), stat("Last seen", ago(e.lastSeen)),
            )))
            put("relations", record("relations", e.canonicalName, rels.take(8).map { r ->
                val (label, name) = pill(r); buildJsonObject { put("label", label); put("name", name); put("entity", r.otherId) }
            }))
            put("recent", record("facts", e.canonicalName, withReplacements(facts.take(6)).sortedByDescending { it.factDate ?: it.noteDate }.take(7).map(::factRow)))
            put("activity", record("series", e.canonicalName, (5 downTo 0).map { k ->
                val m = nowMonth.minusMonths(k.toLong())
                val c = facts.count { (it.factDate ?: it.noteDate).take(7) == m.toString().take(7) }
                buildJsonObject { put("label", m.format(MON)); put("value", c); put("display", c.toString()) }
            }, extra = { put("label", "Memories by month") }))
            put("quotes", record("quotes", e.canonicalName, (rels.mapNotNull { r ->
                r.quote?.takeIf { it.isNotBlank() }?.let { q -> buildJsonObject { put("quote", q); put("date", r.validFrom?.let { day(it.toString()) } ?: ""); r.noteId?.let { put("note", it) } } }
            } + facts.take(3).map { f -> buildJsonObject { put("quote", f.quote); put("date", day(f.factDate ?: f.noteDate)); put("note", f.noteId) } })
                .distinctBy { it["quote"].toString() }.take(4)))
        }
    }

    private suspend fun path(a: Long, b: Long): JsonObject {
        val ea = g.db.memory().entity(a)?.canonicalName ?: "?"; val eb = g.db.memory().entity(b)?.canonicalName ?: "?"
        val p = g.contextGraph.pathBetween(a, b)
        return record("path", "$ea and $eb", steps(p), extra = { put("from", ea); put("to", eb) })
    }

    private suspend fun promises(personId: Long?): JsonObject? {
        val all = if (personId != null) g.db.memory().factsForEntity(personId).filter { it.type == "Commitment" }
            else g.db.retrieval().factsOfType("Commitment", 20)
        // Open = not fulfilled by a later note (fulfils) and not replaced by a newer promise (supersedes).
        val fulfilled = runCatching { g.db.graph().linkTargets(app.brain2.extract.Traces.FULFILS).map { it.factId }.toSet() }.getOrDefault(emptySet())
        val facts = all.filter { it.id !in fulfilled && it.id !in changed }
        val who = personId?.let { g.db.memory().entity(it)?.canonicalName }
        if (personId != null && all.isEmpty()) return null
        return record("promises", who ?: "you", facts.take(8).map { f -> factRow(f) }, extra = { put("fulfilled", all.count { it.id in fulfilled }) })
    }

    private suspend fun money(start: LocalDate?, end: LocalDate?, today: LocalDate): JsonObject {
        val from = start ?: today.minusDays(90); val to = end ?: today
        var facts = g.db.retrieval().factsInRange(from.toString(), to.toString()).filter { it.type == "Purchase" }
        var period = if (start == null) "Last 90 days" else "${day(from.toString())} – ${day(to.toString())}"
        if (facts.isEmpty() && start == null) { facts = g.db.retrieval().factsOfType("Purchase", 8); period = "Recent" }
        // Money in is not spending; the same purchase recorded twice (receipt photo + typed note) counts once.
        val priced = facts.filterNot { INCOME.containsMatchIn(it.summary) }
            .mapNotNull { f -> amount(f.summary)?.let { f to it } }
            .sortedBy { it.first.factDate ?: it.first.noteDate }
            .fold(mutableListOf<Pair<FactSource, Double>>()) { acc, x ->
                val d = date(x.first)
                if (acc.none { it.second == x.second && kotlin.math.abs(date(it.first).toEpochDay() - d.toEpochDay()) <= 2 }) acc += x
                acc
            }.sortedByDescending { it.first.factDate ?: it.first.noteDate }
        val sum = priced.sumOf { it.second }
        val firstWeek = from.with(DayOfWeek.MONDAY)
        val weeks = (ChronoUnit.WEEKS.between(firstWeek, to) + 1).toInt().coerceIn(1, 26)
        return buildJsonObject {
            put("kind", "money"); put("about", period); put("period", period); put("total", gbp(sum))
            put("stats", record("stats", "spending", listOf(
                stat("Purchases", priced.size.toString()),
                stat("Largest", priced.maxOfOrNull { it.second }?.let(::gbp) ?: "—"),
                stat("Average", if (priced.isEmpty()) "—" else gbp(sum / priced.size)),
            )))
            put("byWeek", record("series", "spending", (0 until weeks).map { w ->
                val ws = firstWeek.plusWeeks(w.toLong())
                val v = priced.filter { (p, _) -> date(p).let { !it.isBefore(ws) && it.isBefore(ws.plusWeeks(1)) } }.sumOf { it.second }
                val newMonth = w == 0 || ws.month != ws.minusWeeks(1).month
                buildJsonObject { put("label", if (newMonth) ws.plusDays(6).format(MON) else ""); put("value", v); put("display", gbp(v)) }
            }, extra = { put("label", "By week") }))
            put("purchases", record("purchases", "spending", priced.map { (f, v) ->
                buildJsonObject { put("date", day(f.factDate ?: f.noteDate)); put("text", stripAmount(f.summary)); put("amount", gbp(v)); put("note", f.noteId) }
            }))
        }
    }

    private suspend fun people(selfId: Long?): JsonObject {
        val people = g.db.retrieval().aliases().filter { it.type == "person" && it.entityId != selfId }.distinctBy { it.entityId }
            .mapNotNull { g.db.memory().entity(it.entityId) }.filterNot { Validator.isStopEntity(it.canonicalName) }
            .sortedByDescending { it.lastSeen }
        return record("people", "everyone", people.map { e ->
            val toYou = selfId?.let { s -> g.contextGraph.relations(e.id).firstOrNull { it.otherId == s } }
            val attr = Regex("\"relationship\"\\s*:\\s*\"([^\"]+)\"").find(e.attributesJson)?.groupValues?.get(1)?.takeIf { it.length <= 16 && " who " !in it }
            val rel = toYou?.let { pill(it).first.removePrefix("Your ") } ?: attr ?: "—"
            buildJsonObject { put("name", e.canonicalName); put("relationship", rel.replaceFirstChar { it.uppercase() }); put("lastSeen", ago(e.lastSeen)); put("entity", e.id) }
        })
    }

    private suspend fun timeline(start: LocalDate, end: LocalDate, personId: Long?): JsonObject {
        val facts = g.db.retrieval().factsInRange(start.toString(), end.toString())
            .let { fs -> if (personId == null) fs else { val mine = g.db.memory().factsForEntity(personId).map { it.id }.toSet(); fs.filter { it.id in mine } } }
            .filter { it.type != "Feeling" }.take(12)
            .let { withReplacements(it) }
        val period = if (start == end) day(start.toString()) else "${day(start.toString())} – ${day(end.toString())}"
        return record("facts", period, facts.map(::factRow))
    }

    /** Editable drafts for forms, pre-filled from the request (the user edits and confirms before anything happens). */
    private suspend fun drafts(q: Query, preview: AgentOutcome.Preview?, ids: List<Long>, now: LocalDateTime): JsonObject? {
        val t = q.text
        val who = ids.firstOrNull()?.let { g.db.memory().entity(it)?.canonicalName }
        val resolved = DateResolver.resolve(t, now)
        val whenAt = resolved?.at
        val out = buildJsonObject {
            if (preview != null && preview.tool == Tool.ADD_ACTION) put("reminder", buildJsonObject {
                put("kind", "draft.reminder"); put("about", "a reminder"); put("text", preview.args.text ?: preview.summary)
                preview.args.dueAt?.let { put("when", it) }; preview.args.personName?.let { put("person", it) }
            }) else if (REMIND.containsMatchIn(t)) put("reminder", buildJsonObject {
                put("kind", "draft.reminder"); put("about", "a reminder")
                put("text", t.replace(REMIND_LEAD, "").replace(WHEN_TAIL, "").trim().trimEnd('.', '?').replaceFirstChar { it.uppercase() })
                (whenAt ?: now.plusDays(1).withHour(9).withMinute(0)).let { put("when", it.withSecond(0).withNano(0).toString()) }
            })
            if (EVENT.containsMatchIn(t)) put("event", buildJsonObject {
                put("kind", "draft.event"); put("about", "a calendar event")
                put("title", t.replace(EVENT_LEAD, "").replace(WHEN_TAIL, "").trim().trimEnd('.', '?').replaceFirstChar { it.uppercase() })
                // No time given: a social plan defaults to the evening, not the resolver's 9 am.
                val at = when { resolved == null -> now.plusDays(1).withHour(19).withMinute(0); !resolved.hadTime -> resolved.at.withHour(19).withMinute(0); else -> resolved.at }
                put("when", at.withSecond(0).withNano(0).toString())
                Regex("\\bat ([A-Z][\\w'’ ]{2,30})").find(t)?.let { put("place", it.groupValues[1].trim()) }
                who?.let { put("invitee", it) }
            })
            if (EXPENSE.containsMatchIn(t)) amount(t)?.let { a ->
                put("expense", buildJsonObject {
                    put("kind", "draft.expense"); put("about", "a purchase"); put("amount", "%.2f".format(a))
                    put("what", t.replace(Regex("(?i)^(i )?(spent|paid|bought)\\s*"), "").replace(Regex("(?i)£\\s?\\d+(\\.\\d{1,2})?( on| for)?\\s*"), "").trim().trimEnd('.'))
                    put("date", now.toLocalDate().toString())
                })
            }
            if (NOTE.containsMatchIn(t)) put("note", buildJsonObject {
                put("kind", "draft.note"); put("about", "a new note"); put("text", t.replace(NOTE, "").trim().replaceFirstChar { it.uppercase() })
            })
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /**
     * The decision a "why" question is about: the Decision whose summary + recorded reason share the most words with
     * the question; "first / initially / originally" picks the earliest, otherwise the current (not replaced) one.
     */
    private suspend fun decision(question: String): JsonObject? {
        val qw = app.brain2.extract.Supersession.words(question)
        val decisions = g.db.retrieval().factsOfType("Decision", 200)
        val scored = decisions.map { d -> d to (qw intersect app.brain2.extract.Supersession.words(d.summary + " " + (g.db.graph().factReason(d.id) ?: ""))).size }
            .filter { it.second > 0 }
        if (scored.isEmpty()) return null
        val best = scored.maxOf { it.second }
        val top = scored.filter { it.second == best }.map { it.first }
        val d = if (FIRST.containsMatchIn(question)) top.minBy { it.factDate ?: it.noteDate } else top.firstOrNull { it.id !in changed } ?: top.maxBy { it.factDate ?: it.noteDate }
        val gd = g.db.graph()
        suspend fun facts(ids: List<Long>) = if (ids.isEmpty()) emptyList() else g.db.retrieval().facts(ids)
        val because = facts(gd.linksFrom(app.brain2.extract.Traces.BECAUSE, d.id).map { it.toFactId })
        val ledTo = facts(gd.linksFrom(app.brain2.extract.Traces.LED_TO, d.id).map { it.toFactId })
        val replacedBy = facts(gd.linksTo(app.brain2.extract.Supersession.LINK, d.id).map { it.fromFactId })
        val replaces = facts(gd.linksFrom(app.brain2.extract.Supersession.LINK, d.id).map { it.toFactId })
        return buildJsonObject {
            put("kind", "decision"); put("about", d.summary.take(60)); put("id", d.id)
            put("date", day(d.factDate ?: d.noteDate)); put("text", d.summary.trimEnd('.')); put("note", d.noteId); put("quote", d.quote)
            gd.factReason(d.id)?.takeIf { it.isNotBlank() }?.let { put("reason", it.trim().trimEnd('.')) }
            put("because", JsonArray(because.map(::factRow)))
            put("ledTo", JsonArray(ledTo.map(::factRow)))
            put("replacedBy", JsonArray(replacedBy.map(::factRow)))
            put("replaces", JsonArray(replaces.map(::factRow)))
        }
    }

    // ------------------------------------------------------------------ helpers

    /** A list that shows a replaced fact also shows what replaced it (what is true now), even if extraction didn't link it. */
    private suspend fun withReplacements(facts: List<FactSource>): List<FactSource> {
        if (facts.isEmpty()) return facts
        val ids = facts.map { it.id }.toSet()
        val newer = runCatching { g.db.graph().supersedePairs() }.getOrDefault(emptyList())
            .filter { it.olderId in ids && it.newerId !in ids }.map { it.newerId }.distinct()
        if (newer.isEmpty()) return facts
        return (facts + g.db.retrieval().facts(newer)).sortedBy { it.factDate ?: it.noteDate }
    }

    private fun record(kind: String, about: String, items: List<JsonObject>, extra: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject {
        put("kind", kind); put("about", about); put("items", JsonArray(items)); extra()
    }

    private fun factRow(f: FactSource) = buildJsonObject {
        put("date", day(f.factDate ?: f.noteDate)); put("text", f.summary.trimEnd('.')); put("note", f.noteId); put("type", f.type)
        changed[f.id]?.let { put("changed", "changed ${day(it)}") }
    }

    private fun steps(p: List<PathStep>) = p.map { s -> buildJsonObject { put("name", s.label); s.via?.let { put("edge", it.replace('_', ' ')) } } }

    private fun stat(label: String, value: String) = buildJsonObject { put("label", label); put("value", value) }

    /** A relationship as a pill, from this person's side: ("Sister", "Rosa"), ("Friend", "Priya"), ("Your mother", ""). */
    private fun pill(r: Relation): Pair<String, String> {
        val label = when (r.predicate) {
            "family_of" -> r.qualifier ?: "family"
            "friend_of" -> "friend"; "colleague_of" -> "colleague"; "partner_of" -> "partner"; "ex_partner_of" -> "ex"
            "manages" -> if (r.outgoing) "manages" else "manager"
            "works_at" -> if (r.outgoing) "works at" else "colleague"
            "client_of" -> if (r.outgoing) "client of" else "client"
            "lives_in" -> if (r.outgoing) "lives in" else "home of"
            "owns" -> if (r.outgoing) "owns" else "owned by"
            else -> r.predicate.replace('_', ' ')
        }
        if (r.other == "You" && r.outgoing) return "Your ${if (r.predicate == "family_of") label else label.removeSuffix(" of")}" to ""
        // Outgoing family edge: this person is the other's <role> → "Sister of · Daniel"; incoming: "Sister · Rosa".
        if (r.predicate == "family_of" && r.outgoing) return "${label.replaceFirstChar { it.uppercase() }} of" to r.other
        return label.replaceFirstChar { it.uppercase() } to r.other
    }

    private fun date(f: FactSource) = LocalDate.parse((f.factDate ?: f.noteDate).take(10))
    private fun day(iso: String): String = runCatching { LocalDate.parse(iso.take(10)).format(DAY) }.getOrDefault(iso)
    private fun month(iso: String): String = runCatching { LocalDate.parse(iso.take(10)).format(MONTH) }.getOrDefault(iso)
    private fun ago(iso: String): String = runCatching {
        val d = ChronoUnit.DAYS.between(LocalDate.parse(iso.take(10)), LocalDate.now())
        when { d <= 0 -> "Today"; d == 1L -> "Yesterday"; d < 14 -> "$d days ago"; d < 60 -> "${d / 7} weeks ago"; else -> month(iso) }
    }.getOrDefault(iso)
    private fun gbp(v: Double) = if (v % 1.0 == 0.0) "£%,.0f".format(v) else "£%,.2f".format(v)
    private fun amount(text: String): Double? =
        Regex("£\\s?(\\d+(?:\\.\\d{1,2})?)|(\\d+(?:\\.\\d{1,2})?)\\s?(?:pounds|GBP)", RegexOption.IGNORE_CASE).find(text)
            ?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toDoubleOrNull() }
    private fun stripAmount(s: String) = s.replace(Regex("\\s*(for|at|of|costing)?\\s*(£\\s?\\d+(\\.\\d{1,2})?|\\d+(\\.\\d{1,2})?\\s?(pounds|GBP))( each)?", RegexOption.IGNORE_CASE), "")
        .trim().trimEnd('.', ',').ifBlank { s }

    companion object {
        private val MONEY = Regex("\\b(spend|spent|spending|cost|paid|money|bought|budget)\\b")
        private val PROMISES = Regex("\\b(need to do|to-?dos?|promis(e|es|ed)|owe|owed|said i would|said i'd|open loops|commitments?|what do i need|still (holding|owe|need))\\b")
        private val PREPARE = Regex("\\b(prepare me|prep me|before i (see|meet)|catch me up on)\\b")
        private val PEOPLE = Regex("\\b(people in my life|who do i know|my people|everyone i know|list (the )?people|who are the people)\\b")
        private val TIMELINE = Regex("\\b(what happened|summari[sz]e|recap|timeline|what did i do)\\b")
        private val WHY = Regex("(?i)\\b(why|reason|what made me|how come|what led)\\b")
        private val FIRST = Regex("(?i)\\b(first|initially|originally|at first|to begin with)\\b")
        private val REMIND = Regex("(?i)\\b(remind me|reminder|don'?t let me forget)\\b")
        private val REMIND_LEAD = Regex("(?i)^\\s*(please )?(remind me( to)?|set (a )?reminder( to)?|add (a )?reminder( to)?|don'?t let me forget( to)?)\\s*")
        private val EVENT = Regex("(?i)\\b(plan|book|schedule|meet( up)?|dinner|lunch|coffee|drinks|invite|catch up|party|visit)\\b")
        private val EVENT_LEAD = Regex("(?i)^\\s*(please )?(plan|book|schedule|organi[sz]e|set up|arrange|add)( a| an)?\\s*")
        private val WHEN_TAIL = Regex("(?i)\\s+(on |at |this |next |by )?(today|tonight|tomorrow|monday|tuesday|wednesday|thursday|friday|saturday|sunday|next week|this week|\\d{1,2}(:\\d{2})?\\s?(am|pm)|\\d{1,2}(st|nd|rd|th)( of \\w+)?).*$")
        private val EXPENSE = Regex("(?i)\\b(i )?(spent|paid|bought)\\b.*(£\\s?\\d|\\d+\\s?(pounds|GBP))")
        private val NOTE = Regex("(?i)^\\s*(note( that)?|make a note( that)?|jot down|remember that|write down)[:,]?\\s*")
        private val INCOME = Regex("\\b(invoice[sd]?|received|earned|paid me|refund(ed)?|income|salary)\\b", RegexOption.IGNORE_CASE)
        private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.UK)
        private val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.UK)
        private val MON: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", Locale.US)
    }
}
