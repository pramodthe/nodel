package app.brain2.agent.loop

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import app.brain2.AppGraph
import app.brain2.agent.general.webSearch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Does the loop's work: takes events from the inbox one at a time, runs the job each one is for, then lets the outbox
 * post what may go now (agent-v2.md §3.8).
 *
 * Every run reads Brain2's records fresh (documents, prescriptions, to-dos) instead of remembering them, and a message
 * is worded again just before it is posted, so it is never stale: dropped if its item was done or is gone, reworded
 * if a day passed while it waited (R38.6). If the records can't be read, the run changes nothing and the next one
 * looks again. Each run is logged for "What check-ins did" (R38.9).
 */
class LoopRunner(private val graph: AppGraph) {
    private val context = graph.context
    private val dao = Loop.db(context)

    /**
     * Drains the inbox, posts what may go, and arms the next wake-up.
     *
     * Events that need the phone's model are left waiting unless Brain2 is on screen. A failing event is tried 3 times in all,
     * 1 and then 2 minutes apart (a wake-up is set for each retry), then marked failed. Not limited in count: it runs
     * until nothing runnable is left.
     */
    suspend fun drain() {
        val foreground = withContext(Dispatchers.Main) {
            ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        while (Loop.enabled(context)) {
            val now = System.currentTimeMillis()
            val e = dao.runnable(now).firstOrNull { it.needs != Loop.PHONE_MODEL || foreground } ?: break
            if (dao.claim(e.id, now, now + LEASE_MS) == 0) continue
            val started = System.nanoTime()
            val result = runCatching { handle(e) }
            val ms = (System.nanoTime() - started) / 1_000_000
            result.onSuccess { said ->
                dao.finish(e.id, "done", System.currentTimeMillis())
                // A wake-up only to post what waits says nothing itself; the outbox logs what it posts or why it waits.
                if (e.kind != Loop.DISPATCH) dao.log(LoopRun(at = now, woke = e.source, job = e.kind, result = said, ms = ms))
            }.onFailure { t ->
                if (e.attempts + 1 >= 3) dao.finish(e.id, "failed", System.currentTimeMillis(), t.javaClass.simpleName)
                else dao.retry(e.id, System.currentTimeMillis() + 60_000L * (e.attempts + 1), t.javaClass.simpleName)
                dao.log(LoopRun(at = now, woke = e.source, job = e.kind, result = "Failed: ${t.javaClass.simpleName}", ms = ms))
            }
            Loop.log("${e.source} ${e.kind}: ${if (result.isSuccess) "done" else "failed"} in $ms ms")
        }
        if (Loop.enabled(context)) dispatch()
        Loop.armNext(context)
        // Finished events are kept a week (enough to de-duplicate a late delivery); the run log 30 days.
        val day = 24 * 60 * 60_000L
        dao.pruneEvents(System.currentTimeMillis() - 7 * day); dao.pruneRuns(System.currentTimeMillis() - 30 * day)
        // A grounded answer and its Search suggestions are kept no longer than needed: gone once their plan has passed.
        dao.clearPastDetails(System.currentTimeMillis())
    }

    /** Runs one event's job. Returns what it did, in words, for the log; throws to be retried. */
    private suspend fun handle(e: InboxEvent): String = when (e.kind) {
        Loop.PLAN -> plan()
        Loop.FIRE -> fire(e.payload)
        Loop.REPLY -> reply(e.payload)
        Loop.THINK -> think(e.payload)
        Loop.CONNECT -> connect(e.payload.toLongOrNull() ?: -1L)
        Loop.LOOK -> look(e.payload.takeIf { it.isNotBlank() && it != Loop.LOOKAHEAD }?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
        Loop.DISPATCH -> "Looked at what waits to be shown"
        else -> "Unknown kind ${e.kind}: skipped"
    }

    /** Sets a follow-up for everything ahead, and removes follow-ups whose item is gone (if they never fired). */
    private suspend fun plan(): String {
        val items = items() ?: return "Couldn't read your records; nothing changed, the next check-in looks again"
        val now = LocalDateTime.now()
        val wanted = LoopRules.followUps(items, now)
        var added = 0
        for (f in wanted) if (dao.addTimer(LoopTimer(f.key, Loop.FOLLOW_UP, Loop.FIRE, Loop.ms(f.at), label = f.label)) != -1L) added++
        val keys = wanted.map { it.key }.toSet()
        val gone = dao.timers().filter { it.kind == Loop.FOLLOW_UP && it.job == Loop.FIRE && it.key !in keys }.map { it.key }
        if (gone.isNotEmpty()) dao.deleteUnfired(gone)
        // Think ahead: each new item ahead becomes one THINK event (once a day at most, until it is thought about).
        var toThink = 0
        if (Loop.thinkEnabled(context)) {
            val fresh = thinkItems(dao.thoughtKeys().toSet(), dao.thinkTitles().toSet())
            val day = LocalDate.now()
            for (i in fresh) if (dao.offer(InboxEvent(source = "plan", sourceId = "think:${i.key}:$day", kind = Loop.THINK, payload = i.key,
                    needs = Loop.CLOUD, createdAt = System.currentTimeMillis())) != -1L) toThink++
        }
        return "Looked at your documents and prescriptions: ${wanted.size} coming up" +
            (if (added > 0) ", $added new" else "") + (if (gone.isNotEmpty()) ", ${gone.size} no longer needed" else "") +
            (if (toThink > 0) "; $toThink new to think about" else "")
    }

    /**
     * Thinks ahead about one item ([ThinkAhead]) and queues the question if there is one. Each item is thought about once.
     *
     * @return What happened, for the log. Throws (to be retried) while offline or if the request fails.
     */
    private suspend fun think(key: String): String {
        if (!Loop.thinkEnabled(context)) return "Think ahead is off: skipped"
        val item = upcoming().firstOrNull { it.key == key } ?: return "Nothing to think about: done or gone"
        if (!app.brain2.core.ai.Online.now(context)) throw IllegalStateException("offline")
        val now = LocalDateTime.now()
        val r = thinkAbout(item, now) ?: run {
            dao.thought(Thought(item.key, System.currentTimeMillis(), false, "-"))
            return "Not sent: Brain2 stopped it, a name would have left the phone"
        }
        val t = r.thought
        dao.thought(Thought(item.key, System.currentTimeMillis(), t.say, r.used, t.question.takeIf { t.say }))
        if (!t.say) return "Thought about “${item.what}”: nothing to add · ${r.used}"
        if (r.guessed) return "Thought about “${item.what}”: the answer named something that wasn't sent, so Brain2 said nothing · ${r.used}"
        val at = t.remindAt
        dao.queue(OutboxMessage(key = "think:${item.key}", job = Loop.THINK, title = t.question,
            text = t.why.ifBlank { "About “${item.what}”." },
            actLabel = if (t.remindTitle != null && at != null) "Remind me ${LoopRules.dayTime(at, now)}" else null,
            act = at?.let { "remind:$it" }, actTitle = t.remindTitle,
            why = "You added “${item.what.take(50)}”, and Brain2 looked ahead (${r.used}, names hidden).",
            createdAt = System.currentTimeMillis(), itemAt = item.at?.let(Loop::ms)))
        return "Thought about “${item.what}”: asked “${t.question}” · ${r.used}"
    }

    /**
     * What one look at an item found: the [thought] with real names back in it, the model used ([used], e.g.
     * "qwen3p8-max, with memory (2 searches)"), and [guessed] true if the answer named something that wasn't sent
     * (then nothing should be said).
     */
    data class Thinking(val thought: ThinkAhead.Thought, val used: String, val guessed: Boolean)

    /**
     * One look at [item], for the loop or for a question in Ask ("anything to sort out before my flight?").
     *
     * First with the context graph ([app.brain2.memory.adk.ThinkAgent]): the cloud model (the user's Fireworks model,
     * Hydrogen by default) sees what memory knows about the item and may search it, through the same privacy wrapper as
     * Ask's agent. If that fails for any reason (memory unreadable, a request the privacy checks stopped, quota, an
     * answer that isn't JSON), one sealed request with the item alone ([plainThink]); [Thinking.used] says which.
     *
     * @return What it found; null if the privacy checks stopped even the plain request. Throws if the request fails.
     */
    suspend fun thinkAbout(item: ThinkAhead.Item, now: LocalDateTime): Thinking? {
        val viaMemory = runCatching { graph.thinkAgent.think(ThinkAhead.rules(), ThinkAhead.question(item, now), item.key) }
            .onFailure { Loop.log("think with memory failed: ${it.javaClass.simpleName}") }.getOrNull()
            // "I don't know." (out of search rounds) or prose instead of JSON: the plain request decides instead.
            ?.takeIf { '{' in it.text }
        val (answer, used, names) = if (viaMemory != null) {
            Triple(viaMemory.text, graph.ai.cloudModel + ", with memory (" +
                (if (viaMemory.tools.isEmpty()) "no searches" else viaMemory.tools.size.let { "$it search${if (it == 1) "" else "es"}" }) + ")",
                { s: String -> s })
        } else plainThink(ThinkAhead.prompt(item, now), item) ?: return null
        val t = ThinkAhead.parse(answer, item, now)
        if (!t.say) return Thinking(t, used, false)
        val back = t.copy(question = names(t.question), why = names(t.why), remindTitle = t.remindTitle?.let(names))
        // A token left in the answer is one that wasn't sent: putting a name back would be a guess.
        return Thinking(back, used, ThinkAhead.unknownTokens(back.question + " " + back.why + " " + back.remindTitle.orEmpty(), "").isNotEmpty())
    }

    /**
     * The evening look-ahead: tomorrow's reminders and appointments (or those of [day]) checked with Google Search
     * ([lookAt]), and a finding queued in Brain2's own words, tied to its plan. Offline, it tries again every 30 minutes
     * until 22:00.
     *
     * @param day The day to look at; tomorrow if null.
     * @return What happened, for the log, never the search's own words. Throws (to be retried) if the search fails.
     */
    private suspend fun look(day: LocalDate? = null): String {
        if (!Loop.thinkEnabled(context)) return "Think ahead is off: skipped"
        if (!app.brain2.agent.general.WEB_SEARCH_AVAILABLE) return "No web search on this build: look-ahead skipped"
        val now = LocalDateTime.now()
        val date = day ?: now.toLocalDate().plusDays(1)
        val items = upcoming().filter { it.at?.toLocalDate() == date }
        if (items.isEmpty()) return "Looked ahead at ${date.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}: nothing planned to look up"
        if (!app.brain2.core.ai.Online.now(context)) {
            val again = now.plusMinutes(30)
            if (again.hour >= LOOK_UNTIL) return "Offline: no look-ahead tonight"
            Loop.lookAgainAt(context, again)
            return "Offline: will look again at ${again.toLocalTime().withSecond(0).withNano(0)}"
        }
        val r = lookAt(items, now) ?: return "Not sent: Brain2 stopped it, a name would have left the phone"
        val found = r.found ?: return "Looked ahead at ${items.size} plan(s)${r.home?.let { " around $it" }.orEmpty()} with Google Search: nothing worth saying · ${r.model}"
        val plan = r.plan!!
        dao.queue(OutboxMessage(key = "look:${plan.key}|${found.say.hashCode()}", job = Loop.LOOK,
            title = "Worth a look before ${r.about} · ${ThinkAhead.whenLabel(plan.at!!)}",
            text = "Brain2 checked today's weather and news for it. Tap to see what it found, with its sources.",
            actLabel = "See what it found", act = Loop.LOOK, actTitle = r.about,
            why = "Looked up on the web; names of people hidden.",
            createdAt = System.currentTimeMillis(), itemAt = plan.at.let(Loop::ms), detail = r.detail))
        // In Brain2's own words: the grounded answer is shown only with its sources and Search suggestions, in Ask.
        return "Looked ahead at ${items.size} plan(s) with Google Search: found something about “${r.about}” · ${r.model}"
    }

    /**
     * What a look-ahead found. [found] is null when there was nothing worth saying. Otherwise [web] is the grounded
     * answer (to be shown only with its sources and Search suggestions), [detail] the same as JSON for the outbox,
     * [plan] the plan it is about and [about] its title (or "your plans").
     */
    data class Looked(val found: ThinkAhead.Found?, val web: app.brain2.agent.general.WebGrounded?, val detail: String?,
                      val plan: ThinkAhead.Item?, val about: String, val home: String?, val model: String)

    /**
     * Checks [items] against today's information with a web search (off: see WEB_SEARCH_AVAILABLE), for the evening
     * look-ahead or a question in Ask ("anything I should know before tomorrow?"). Recorded in the ledger as
     * "look_ahead".
     *
     * What is sent: each plan's title (a health appointment's only as "An appointment") and time, and the home town.
     * Place names and the home town stay readable so the search can use them; names of people and organisations are
     * always hidden, even when they contain the town ("Brighton Fertility Clinic").
     *
     * @return What it found; null if the privacy checks stopped the request. Throws if the search fails.
     */
    suspend fun lookAt(items: List<ThinkAhead.Item>, now: LocalDateTime): Looked? {
        val home = graph.noteMemory.home()
        // A health appointment is sent only as "An appointment": the search needs when, not what for.
        val sent = items.map { if (ThinkAhead.isHealth(it)) it.copy(what = "An appointment") else it }
        val prompt = ThinkAhead.lookPrompt(sent, home, now)
        // Places stay readable, and the home town even when it was learned as a plain name; people and organisations
        // never, and the town is not hidden as a part of their names while they are hidden whole.
        fun isTown(e: app.brain2.core.privacy.ScopeEntity) = home != null && e.type != "person" && e.type != "org" &&
            (e.aliases + e.canonical).any { it.equals(home, ignoreCase = true) }
        val scope = app.brain2.core.privacy.CloudScope.current().filter { it.type != "place" && !isTown(it) }
        val ledger = graph.db.ledger()
        val sealed = app.brain2.core.privacy.CloudPayload.seal(prompt, scope, app.brain2.core.privacy.ConsentLevel.ONE_ITEM, readable = listOfNotNull(home))
        val payload = (sealed as? app.brain2.core.privacy.CloudPayload.Outcome.Sealed)?.payload ?: run {
            val b = sealed as app.brain2.core.privacy.CloudPayload.Outcome.Blocked
            ledger.insert(app.brain2.core.data.LedgerItem(at = System.currentTimeMillis(), feature = LOOK_FEATURE, consentLevel = "-", model = "-",
                payloadText = "", payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
            return null
        }
        val id = ledger.insert(app.brain2.core.data.LedgerItem(at = System.currentTimeMillis(), feature = LOOK_FEATURE, consentLevel = "one_item",
            model = graph.ai.cloudModel, payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0,
            assertionReportJson = payload.report.toJson(), status = "pending"))
        val web = try { graph.ai.webSearch(payload).value }
            catch (e: Exception) { ledger.fail(id, graph.ai.cloudModel); throw e }
        val model = graph.ai.lastCloudModel
        ledger.finalize(id, "sent", payload.text, web.text.length, model)
        val found = ThinkAhead.parseLook(web.text) ?: return Looked(null, null, null, null, "", home, model)
        fun names(s: String) = app.brain2.core.privacy.Rehydrator.apply(s, payload.map)
        val text = names(found.say) + (if (found.why.isNotBlank()) "\n\n" + names(found.why) else "")
        val detail = kotlinx.serialization.json.buildJsonObject {
            put("text", kotlinx.serialization.json.JsonPrimitive(text))
            put("widget", kotlinx.serialization.json.JsonPrimitive(web.widget))
            put("queries", kotlinx.serialization.json.JsonArray(web.queries.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            put("sources", kotlinx.serialization.json.JsonArray(web.sources.map { s -> kotlinx.serialization.json.buildJsonObject {
                put("title", kotlinx.serialization.json.JsonPrimitive(s.title)); put("uri", kotlinx.serialization.json.JsonPrimitive(s.uri))
                put("domain", kotlinx.serialization.json.JsonPrimitive(s.domain)) } }))
        }.toString()
        // The plan the finding is about (matched on what was sent, shown with its real title), else the first one.
        val matched = ThinkAhead.aboutWhich(sent, found.say)?.let { w -> sent.indexOfFirst { it.what == w } }?.takeIf { it >= 0 }
        val plan = items[matched ?: items.indices.minBy { items[it].at ?: LocalDateTime.MAX }]
        val about = if (matched != null || items.size == 1) plan.what else "your plans"
        return Looked(ThinkAhead.Found(names(found.say), names(found.why)), web.copy(text = text), detail, plan, about, home, model)
    }

    /**
     * Connect the dots (agent-v2.md §3.10): looks in memory for earlier pieces that connect with the new note [noteId]
     * and, if two or more from different days add up to something unsaid, queues one gentle question naming each piece
     * and its date, with Yes and No. Most notes connect to nothing; then nothing is said.
     *
     * Needs memory (the agent with the context graph); without it, nothing is asked. At most [Loop.CONNECT_PER_DAY]
     * notes a day; a document, a note in the trash and Brain2's own answer notes are skipped.
     *
     * @return What happened, for the log. Throws (to be retried) while offline.
     */
    private suspend fun connect(noteId: Long): String {
        if (!Loop.thinkEnabled(context)) return "Think ahead is off: skipped"
        val note = graph.db.notes().get(noteId) ?: return "Nothing to connect: the note is gone"
        if (note.trashedAt != null || note.kind == app.brain2.core.data.Note.Kind.DOCUMENT || note.text.isBlank() ||
            note.text.startsWith(ThinkAhead.ANSWER_MARK)) return "Nothing to connect: not a note to think about"
        val key = "connect:${note.id}:${note.text.hashCode()}"
        if (key in dao.thoughtKeys()) return "Already connected this note"
        if (dao.thoughtsSince("connect:", Loop.startOfToday()) >= Loop.CONNECT_PER_DAY) return "Not today: ${Loop.CONNECT_PER_DAY} notes connected already"
        if (!app.brain2.core.ai.Online.now(context)) throw IllegalStateException("offline")
        val now = LocalDateTime.now()
        val written = LocalDateTime.ofInstant(Instant.ofEpochMilli(note.createdAt), ZoneId.systemDefault())
            .let { w -> runCatching { LocalDate.parse(note.noteDate).atTime(w.toLocalTime()) }.getOrDefault(w) }
        val answer = runCatching {
            graph.thinkAgent.think(ThinkAhead.connectRules(), ThinkAhead.connectQuestion(note.text, written, now,
                dao.recentAsked(Loop.CONNECT, Loop.ms(now.minusDays(14))).map { a -> "“${a.title}” (" + when {
                    a.state == "queued" -> "still waiting"; a.outcome == Loop.YES -> "they said yes"; a.outcome == Loop.NO -> "they said no"
                    a.outcome == Loop.LATER -> "they put it off"; else -> "shown, not answered" } + ")" }), key,
                instruction = app.brain2.memory.adk.ThinkAgent.CONNECT)
        }.onFailure { Loop.log("connect failed: ${it.javaClass.simpleName}") }.getOrNull()
            ?: return "Couldn't look in memory just now; nothing asked"
        val used = graph.ai.cloudModel + ", with memory (" +
            (if (answer.tools.isEmpty()) "no searches" else answer.tools.size.let { "$it search${if (it == 1) "" else "es"}" }) + ")"
        val insight = ThinkAhead.parseConnect(answer.text)
        dao.thought(Thought(key, System.currentTimeMillis(), insight.say, used, insight.question.takeIf { insight.say }))
        val about = note.text.trim().take(50)
        if (!insight.say) return "Connected “$about”: nothing to ask · $used"
        if (ThinkAhead.unknownTokens(insight.question + " " + insight.pieces.joinToString(" ") { it.what }, "").isNotEmpty())
            return "Connected “$about”: the answer named something that wasn't sent, so Brain2 said nothing · $used"
        if (insight.question in dao.recentQuestions(Loop.CONNECT, Loop.ms(now.minusDays(14)))) return "Connected “$about”: already asked that · $used"
        // A better guess replaces the one still waiting: one Connect the dots question at a time.
        dao.deleteQueuedJobs(listOf(Loop.CONNECT))
        dao.queue(OutboxMessage(key = "connect:${note.id}", job = Loop.CONNECT, title = insight.question,
            text = insight.pieces.joinToString("\n") { "• ${it.`when`}: ${it.what}" },
            why = "Brain2 connected things you told it, by itself ($used, names hidden). Yes or No is kept as a note.",
            createdAt = System.currentTimeMillis(), itemAt = Loop.ms(now.plusDays(7))))
        return "Connected “$about”: asked “${insight.question}” · $used"
    }

    /**
     * Think ahead without memory: one sealed request with the item alone, recorded in the ledger. Uses the policy's
     * think model, or Brain2's usual cloud model if this project can't use it.
     *
     * @return The answer (names still as tokens), the model, and how to put names back; null if sealing stopped it.
     */
    private suspend fun plainThink(prompt: String, item: ThinkAhead.Item): Triple<String, String, (String) -> String>? {
        val ledger = graph.db.ledger()
        val sealed = app.brain2.core.privacy.CloudPayload.seal(prompt, app.brain2.core.privacy.CloudScope.current(), app.brain2.core.privacy.ConsentLevel.ONE_ITEM)
        val payload = (sealed as? app.brain2.core.privacy.CloudPayload.Outcome.Sealed)?.payload ?: run {
            val b = sealed as app.brain2.core.privacy.CloudPayload.Outcome.Blocked
            ledger.insert(app.brain2.core.data.LedgerItem(at = System.currentTimeMillis(), feature = FEATURE, consentLevel = "-", model = "-",
                payloadText = "", payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
            dao.thought(Thought(item.key, System.currentTimeMillis(), false, "-"))
            return null
        }
        val model = graph.ai.cloudModel
        val id = ledger.insert(app.brain2.core.data.LedgerItem(at = System.currentTimeMillis(), feature = FEATURE, consentLevel = "one_item",
            model = model, payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0,
            assertionReportJson = payload.report.toJson(), status = "pending"))
        val answer = try {
            graph.ai.cloudText(payload).value
        } catch (e: Exception) { ledger.fail(id, model); throw e }
        ledger.finalize(id, "sent", payload.text, answer.length, graph.ai.lastCloudModel)
        // Only tokens that were sent are put back; any other stays a token, and is caught by the caller.
        return Triple(answer, graph.ai.lastCloudModel + ", item only") { s: String ->
            if (ThinkAhead.unknownTokens(s, payload.text).isNotEmpty()) s else app.brain2.core.privacy.Rehydrator.apply(s, payload.map)
        }
    }

    /**
     * The items Think ahead can look at, read now: reminders with a time, appointments in documents, and notes from
     * the last 3 days that mention a time ahead ([ThinkAhead.items]).
     */
    /** Every reminder, appointment and note ahead that Think ahead can look at, not filtered by what it thought about. */
    suspend fun upcoming(): List<ThinkAhead.Item> = thinkItems(emptySet(), emptySet(), limit = Int.MAX_VALUE)

    private suspend fun thinkItems(thought: Set<String>, own: Set<String>, limit: Int = ThinkAhead.MAX_PER_PLAN): List<ThinkAhead.Item> =
        withContext(Dispatchers.IO) {
            val now = LocalDateTime.now()
            fun time(s: String?) = s?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            val todos = graph.db.actions().open().map { ThinkAhead.Todo(it.id, it.text, time(it.dueAt)) }
            val docs = graph.db.docs().stored().mapNotNull { d ->
                val at = time(d.appointmentAt) ?: return@mapNotNull null
                ThinkAhead.DocAppointment(d.noteId, d.appointmentWhat ?: d.title ?: "Appointment", at, d.type, d.title, d.text)
            }.distinctBy { it.noteId to it.at }
            val notes = graph.db.notes().writtenSince(Loop.ms(now.minusDays(3)), 20).map { n ->
                val written = LocalDateTime.ofInstant(Instant.ofEpochMilli(n.createdAt), ZoneId.systemDefault())
                ThinkAhead.Note(n.id, n.text, written, app.brain2.core.time.DateResolver.resolve(n.text, written)?.at)
            }
            ThinkAhead.items(todos, docs, notes, now, thought, own, limit)
        }

    /** A follow-up is due: queue its message, or nothing if its item was done or is gone. Throws (to retry) if unreadable. */
    private suspend fun fire(key: String): String {
        val items = items() ?: throw IllegalStateException("records unreadable")
        val m = LoopRules.message(key, items, LocalDateTime.now()) ?: return "Nothing to say: done or gone since it was set"
        val id = dao.queue(OutboxMessage(key = m.key, job = m.job, title = m.title, text = m.text, actLabel = m.actLabel, act = m.act,
            actTitle = m.actTitle, why = m.why, createdAt = System.currentTimeMillis()))
        return if (id == -1L) "Already said: ${m.title}" else "Queued: ${m.title}"
    }

    /**
     * The user answered a notification ("4,5|later"): the answer is recorded for each of its messages once, and moves
     * the budget once (decision 16 counts notifications, not the messages merged into them).
     */
    private suspend fun reply(payload: String): String {
        val ids = payload.substringBefore('|').split(',').mapNotNull { it.trim().toLongOrNull() }
        val outcome = payload.substringAfter('|', "")
        if (ids.isEmpty() || outcome.isBlank()) return "Bad reply"
        val at = System.currentTimeMillis()
        val recorded = ids.filter { dao.outcome(it, outcome, at) > 0 }
        if (recorded.isEmpty()) return "Answer already recorded"
        // Yes or No to Connect the dots is acting on it; the answer becomes a note, so memory learns it.
        Loop.answered(context, if (outcome == Loop.YES || outcome == Loop.NO) Loop.ACTED else outcome)
        if (outcome == Loop.YES || outcome == Loop.NO) for (id in recorded) {
            val m = dao.message(id)?.takeIf { it.job == Loop.CONNECT } ?: continue
            val today = LocalDate.now()
            graph.notes.addText(ThinkAhead.answerNote(m.title, outcome == Loop.YES, today), today)
        }
        val titles = recorded.mapNotNull { dao.message(it)?.title }.joinToString(" · ").ifBlank { "a message" }
        return "You ${when (outcome) { Loop.ACTED -> "opened"; Loop.LATER -> "put off"; Loop.YES -> "said yes to"; Loop.NO -> "said no to"
            else -> "dismissed" }}: $titles" +
            " · ${Loop.budget(context).budget} a day now"
    }

    /**
     * Posts what may go now (quiet hours, budget, merging), worded for now, and sets a wake-up for the rest. Removes
     * messages whose item is gone. Does nothing if the records can't be read or Brain2 may not post notifications; the
     * next check-in, or Brain2 coming on screen, tries again.
     */
    private suspend fun dispatch() {
        val waiting = dao.queued()
        if (waiting.isEmpty()) return
        // A Connect the dots question whose note was deleted is dropped, so it never quotes a note that's gone.
        val deleted = waiting.filter { q -> q.job == Loop.CONNECT &&
            graph.db.notes().get(q.key.substringAfter(':').toLongOrNull() ?: -1L)?.takeIf { it.trashedAt == null } == null }
        if (deleted.isNotEmpty()) { dao.deleteQueued(deleted.map { it.id }); log("Dropped a question: its note was deleted") }
        val queued = waiting - deleted.toSet()
        if (queued.isEmpty()) return
        val items = items() ?: return
        val now = LocalDateTime.now()
        // Reminders and appointments still ahead, for Think ahead's questions (one about a finished reminder is dropped).
        val ahead = if (queued.any { it.job == Loop.THINK || it.job == Loop.LOOK })
            upcoming().map { "think:${it.key}" }.toSet() else null
        val r = LoopRules.refresh(queued, items, now, ahead)
        if (r.stale.isNotEmpty()) {
            dao.deleteQueued(r.stale.map { it.id })
            log("Dropped ${r.stale.size}: done or gone before it was shown")
        }
        if (r.current.isEmpty()) return
        if (!LoopNotifier.canNotify(context)) {
            logOnce("Not sent: notifications are off for Brain2")
            return
        }
        val d = Pacing.decide(r.current, now, System.currentTimeMillis(), dao.notificationsSince(Loop.startOfToday()), Loop.budget(context).budget)
        if (d.post.isNotEmpty()) {
            d.post.forEach { m -> dao.update(m) }
            val notification = LoopNotifier.post(context, d.post) ?: return logOnce("Not sent: notifications are off for Brain2")
            dao.sent(d.post.map { it.id }, System.currentTimeMillis(), notification)
            log("Sent: " + d.post.joinToString(" · ") { it.title })
        }
        if (r.current.size == d.post.size) return
        val at = d.retryAt ?: return
        // Logged once per new waiting time, not on every wake-up while it waits; "again now" needs no log.
        val already = dao.timers().any { it.key == Loop.DISPATCH_KEY && it.at == Loop.ms(at) }
        Loop.dispatchAt(context, at)
        if (!already && at.isAfter(now)) log("Waiting until ${at.toLocalTime().withSecond(0).withNano(0)}" +
            (if (at.toLocalDate() != now.toLocalDate()) " tomorrow" else "") + ": " +
            if (Pacing.quiet(now)) "quiet hours" else "today's ${Loop.budget(context).budget} already sent")
    }

    private suspend fun log(result: String) =
        dao.log(LoopRun(at = System.currentTimeMillis(), woke = "outbox", job = Loop.DISPATCH, result = result, ms = 0))

    /** Logs [result] unless it is already the latest line (a state that repeats on every wake-up). */
    private suspend fun logOnce(result: String) {
        if (dao.runs(1).firstOrNull()?.result != result) log(result)
    }

    /**
     * Brain2's records the jobs look at, read now: appointments in documents, repeats on prescriptions, open to-dos.
     *
     * @return The records; null if any of them couldn't be read (so a failed read is never taken for "nothing ahead").
     */
    private suspend fun items(): LoopRules.Items? = withContext(Dispatchers.IO) {
        runCatching {
            val todos = graph.db.actions().open()
            val appointments = graph.db.docs().stored().mapNotNull { d ->
                val at = d.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
                LoopRules.Appointment(d.noteId, d.appointmentWhat ?: d.title ?: "Appointment", at, d.type)
            }.distinctBy { it.noteId to it.at }
            val repeats = graph.medicines.current().mapNotNull { c ->
                val due = c.med.repeatDue ?: c.med.runsOut ?: return@mapNotNull null
                val ordered = todos.any { t -> t.text.contains(c.med.name, ignoreCase = true) && ORDER.containsMatchIn(t.text) }
                LoopRules.Repeat(c.med.key, c.med.name, due, ordered)
            }
            LoopRules.Items(appointments, repeats)
        }.onFailure { Loop.log("records unreadable: ${it.javaClass.simpleName}") }.getOrNull()
    }

    private companion object {
        /** How long a run may hold an event before another run can take it (a crash leaves it waiting this long). */
        const val LEASE_MS = 2 * 60_000L
        /** Think ahead's requests in the ledger ("What left this phone"). */
        const val FEATURE = "think_ahead"
        /** The evening look-ahead's requests in the ledger. */
        const val LOOK_FEATURE = "look_ahead"
        /** An offline look-ahead is tried again until this hour. */
        const val LOOK_UNTIL = 22
        val ORDER = Regex("(?i)\\b(order|repeat|refill|collect)\\b")
    }
}
