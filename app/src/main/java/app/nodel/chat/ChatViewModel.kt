package app.nodel.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.text.format.DateFormat
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nodel.AppGraph
import app.nodel.agent.Intent
import app.nodel.agent.RouteMemory
import app.nodel.agent.Router
import app.nodel.agent.RouterRules
import app.nodel.agent.device.DeviceCall
import app.nodel.agent.device.DevicePlan
import app.nodel.agent.device.DeviceResult
import app.nodel.agent.device.DeviceRules
import app.nodel.agent.device.DeviceTool
import app.nodel.agent.device.DeviceValidator
import app.nodel.agent.device.Engine
import app.nodel.agent.device.Tier
import app.nodel.agent.device.Understanding
import app.nodel.agent.general.GeneralAgent
import app.nodel.agent.tasks.Agent
import app.nodel.agent.tasks.AgentOutcome
import app.nodel.agent.tasks.PlanArgs
import app.nodel.agent.tasks.TextTask
import app.nodel.agent.tasks.TextTaskAgent
import app.nodel.agent.tasks.Tool
import app.nodel.capture.PhotoSort
import app.nodel.core.time.WorldClock
import app.nodel.genui.Brief
import app.nodel.genui.GenUiEngine
import app.nodel.genui.HealthSurface
import app.nodel.genui.LabSurface
import app.nodel.genui.MedSurface
import app.nodel.health.Health
import app.nodel.health.HealthMath
import app.nodel.health.HealthRequest
import app.nodel.health.HealthRules
import app.nodel.health.LabParser
import app.nodel.health.LabRules
import app.nodel.health.MedRules
import app.nodel.retrieval.AskOutcome
import app.nodel.retrieval.Focus
import app.nodel.retrieval.FoundDoc
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Something the chat needs the screen to do: open another page, open the camera, or ask for a permission. */
sealed interface ChatEvent {
    data object OpenHealth : ChatEvent
    data object OpenActions : ChatEvent
    data object OpenCamera : ChatEvent
    data object AskNotificationPermission : ChatEvent
}

/**
 * The assistant's conversation: takes each message, photo or document, hands it to the right agent, and fills in
 * Nodel's side of the turn as the work finishes.
 *
 * Order for a typed message: a text task on a pinned note ("summarise it"), medicines, lab reports, then the router
 * picks the device, health, save, general, to-do or memory agent. Anything that needs the screen comes back as a
 * [ChatEvent] in [requests]. The turns are the one app-wide [Conversation], saved on the phone by [ConversationStore].
 *
 * @param graph The app's services.
 */
class ChatViewModel(private val graph: AppGraph) : ViewModel() {
    /** The conversation, oldest first. */
    val turns: SnapshotStateList<Turn> get() = Conversation.turns

    /** The note the user pinned: questions are answered from it first. Null when nothing is pinned. */
    var focus by mutableStateOf<Focus?>(null)
        private set

    /** Example questions for an empty conversation, one per kind of help. */
    var starters by mutableStateOf(emptyList<String>())
        private set

    private val events = Channel<ChatEvent>(Channel.BUFFERED)

    /** What the screen must do for the chat; collect it while the screen is shown. */
    val requests: Flow<ChatEvent> = events.receiveAsFlow()

    /** True while the newest turn is still being answered; nothing new is accepted until it's done. */
    val busy: Boolean get() = turns.lastOrNull()?.busy == true

    init {
        // The saved conversation comes back the first time the chat opens, and is saved as it goes.
        ConversationStore.start(graph.context, graph.scope)
        viewModelScope.launch {
            val person = graph.noteMemory.bestKnownPerson()
            starters = listOfNotNull(person?.let { "Who is $it?" }, "What do I need to do this week?", "Find my latest receipt",
                "How many calories have I had today?", "What time is it in Tokyo?", "Plan dinner with ${person ?: "a friend"} next Friday")
        }
    }

    // ------------------------------------------------------------------ messages

    /** Keep the answered exchange when the live lens closes. The camera frame stays in memory. */
    internal fun recordCameraReply(question: String, answer: String) {
        turns += Turn(question).apply {
            general = GeneralTurn(question).apply { reply = GeneralAgent.Reply.Text(answer, by = "camera") }
            busy = false
        }
    }

    /**
     * Answers a typed or spoken message, then saves the turn to memory and learns from it (see [remember]).
     *
     * The router hands the message to the right agent, so the chat can act: phone commands, reminders, health logging,
     * cards, answers from the notes.
     *
     * @param text What the user wrote, e.g. "Which hotel did my sister recommend?".
     * @param force Send it to this agent without asking the router, e.g. Intent.MEMORY for "Search my notes".
     * @param allowSave False after "I was asking": a statement is then answered, not kept as a note.
     * @return False if nothing was started: the text is blank, or the last turn is still busy.
     */
    fun ask(text: String, force: Intent? = null, allowSave: Boolean = true): Boolean {
        // "Hey Nodel, who is Priya?" is asked as "Who is Priya?": the name is how the user calls the app, not the request.
        val question = RouterRules.withoutWakeWord(text.trim())
        if (question.isBlank() || busy) return false
        // "That's wrong" or "That's right" right after an answer: the verdict on it, as the thumbs give (memory/AnswerMemory).
        AnswerVerdicts.verdict(question)?.let { v ->
            val last = turns.lastOrNull()
            if (force == null && last != null && rateable(last) && System.currentTimeMillis() - last.at < VERDICT_MS) {
                val turn = Turn(question).also { it.by = "verdict" }
                turns += turn
                launch(turn) {
                    if (last.feedback != v) feedback(last, v)
                    turn.pastReply = if (v == "down") AnswerVerdicts.SORRY else AnswerVerdicts.THANKS
                }
                return true
            }
        }
        // "Buy me a kettle under £40": the shopping agent (shop/Shopping) opens the shop and, with Nodel's screen helper on,
        // reads the results and offers the few that fit; it stops at the basket. Its rules take no other agent's messages
        // (ShopRulesTest sweeps Maya's sets), and a bare "buy milk" stays a to-do.
        if (force == null) app.nodel.shop.ShopRules.parse(question)?.let { req ->
            val turn = Turn(question).also { it.by = "shop" }
            turns += turn
            launch(turn) { turn.pastReply = app.nodel.shop.Shopping.start(graph.context, req) }
            return true
        }
        // "Search the web for …", "Google …", with web search on (web/WebSearch): the named words, searched in Chrome and
        // read on this phone. Off, these go on as before (the phone agent opens the results).
        if (force == null && app.nodel.web.WebSearch.enabled(graph.context)) app.nodel.web.WebRules.explicit(question)?.let { query ->
            val turn = Turn(question).also { it.by = "web" }
            turns += turn
            launch(turn) {
                turn.status = "Searching the web in Chrome"
                turn.pastReply = app.nodel.web.WebSearch.answer(graph, question, query).text
            }
            return true
        }
        // A short reply to the device agent's question finishes that request ("Set an alarm" → "What time?" → "6:30").
        val waiting = turns.lastOrNull()?.device?.takeIf { it.understanding is Understanding.Clarify && it.result == null }
        val answersDevice = force == null && waiting != null && question.split(Regex("\\s+")).size <= 8 && !question.endsWith("?") &&
            DeviceRules.parse(question) == null && !Agent.looksLikeAction(question) && !app.nodel.agent.Agenda.asks(question)
        // "Turn off." right after the torch went on: the torch, not whatever a model guesses (it took the next alarm).
        val followOn = if (force == null && !answersDevice) turns.lastOrNull()?.device?.let { d -> (d.understanding as? Understanding.Ready)?.plan?.tool }
            ?.let { DeviceRules.followOn(question, it) } else null
        val forced = force ?: Intent.DEVICE.takeIf { answersDevice || followOn != null }
        // A date or time right after a to-do preview that has none ("Set a reminder to visit the doctor" → "4 December")
        // dates that preview: the request is planned again with it, and the first preview is replaced.
        val untimed = turns.lastOrNull()?.takeIf { t -> t.done == null && (t.agent as? app.nodel.agent.tasks.AgentOutcome.Preview)
            ?.let { it.tool == app.nodel.agent.tasks.Tool.ADD_ACTION && it.args.dueAt == null } == true }
        val datesTodo = force == null && !answersDevice && untimed != null && question.split(Regex("\\s+")).size <= 6 &&
            !question.endsWith("?") && app.nodel.core.time.DateResolver.resolve(question) != null
        val request = when { answersDevice -> "${waiting!!.request} $question"; followOn != null -> followOn; else -> question }
        // "Search my notes" or "I was asking" under an earlier answer to the same words: that turn's route was wrong.
        val corrects = if (force != null || !allowSave) turns.lastOrNull { it.question == question }?.route else null
        val turn = Turn(question)
        // The question this reply answers: if the device agent asks it again, it stops asking (see device()).
        if (answersDevice) turn.answersQuestion = (waiting!!.understanding as? Understanding.Clarify)?.question
        turns += turn
        launch(turn) {
            turn.status = "Working out what you need, on this phone"
            val pin = focus
            // The user's verdict on an answer to a question like this one, looked up while it is answered (memory/AnswerMemory).
            // Memory's calls block their thread, so it runs on the IO threads, beside the answer.
            val earlier = async(Dispatchers.IO) { graph.answers.precedent(turn.question) }
            // Which step answered, for the thumbs and for an earlier verdict.
            suspend fun step(name: String, run: suspend () -> Boolean): Boolean = run().also { if (it) turn.by = name }
            if (datesTodo) {
                untimed!!.agent = null
                untimed.done = "Replaced below, with the date."
                nodelAction(turn, "${untimed.question} $question")
            } else {
                // Health, Finance and Personal answer only what may be about the user's own records (d1 checks a message
                // that names no one and isn't in the first person: "Is it rude to text after 10pm?" isn't Personal's).
                val records = forced == null && graph.router.mayBeAboutUser(turn.question)
                // A question about what the user asked Nodel to do is about them, whoever it names ("How long was the timer
                // for the eggs?" names no one, and went to the device agent, which opened the alarms).
                val aboutActions = forced == null && app.nodel.agent.RouterRules.isQuestion(turn.question) && graph.actionsAsk.asks(turn.question)
                // "Did I send Tom the Leeds deck?" first, from what check-ins asked and the user answered (a question about
                // paying waits for Finance, which answers it from its own records, and gets a turn after it).
                val handled = forced == null && (step("near-follow") { nearbyFollow(turn) } || step("plans-follow") { plansFollow(turn) } ||
                    step("kept") { keptRecords(turn, money = false) } || step("history") { historyRecords(turn) } || step("walk") { walkRecords(turn) } ||
                    step("nearby") { nearbyRecords(turn) } || aboutActions && step("actions") { actionsRecords(turn) } ||
                    records && (step("two-parts") { twoParts(turn, pin) } || step("actions") { actionsRecords(turn) } || step("health") { healthRecords(turn) } ||
                        step("finance") { financeRecords(turn) } || step("kept") { keptRecords(turn, money = true) } || step("personal") { personalRecords(turn) } ||
                        step("history") { historyRecords(turn, live = true) } || step("plans") { plansRecords(turn) }) ||
                    step("doc-fact") { docFact(turn) } || step("agenda") { agenda(turn) } || step("who-is") { whoIs(turn) } || step("form") { form(turn) } ||
                    step("text-task") { textTask(turn, pin) } || step("medicines") { medicines(turn) } || step("labs") { labs(turn) })
                // "Who is Priya?" about someone memory doesn't know yet still goes to memory, which searches the notes too
                // and says plainly when it finds nothing; the router's model sent it to the general agent.
                if (!handled) route(turn, request, forced ?: Intent.MEMORY.takeIf { app.nodel.memory.WhoIs.asks(request) != null }, allowSave, pin, corrects)
            }
            revisit(turn, withTimeoutOrNull(app.nodel.memory.AnswerMemory.LOOKUP_MS) { earlier.await() }, pin)
            // Every turn goes into memory; one that tells Nodel something is learned from, whichever agent answered.
            remember(turn)
        }
        return true
    }

    // Every turn goes into memory, whichever agent answered: saved now (with the reply as the saved chat writes it, see
    // ConversationStore.store), so the next message sees it. A turn that tells Nodel something is learned from after the
    // reply is shown, so the next message isn't held up; a question or a request is not: what a question takes for
    // granted isn't a fact ("How much was my Netflix subscription?" taught "user MEMBER_OF Netflix"). The memory agent
    // saves its own turns, and a told turn learns as it is answered.
    private suspend fun remember(turn: Turn) {
        val stored = ConversationStore.store(turn)
        val shown = stored.docs?.size ?: stored.cites.map { it.noteId }.distinct().size.takeIf { stored.found }
        val reply = stored.answer ?: stored.reply ?: NOT_FOUND_REPLY.takeIf { stored.notFound }
            ?: shown?.let { "(Showed $it matching note${if (it == 1) "" else "s"}.)" } ?: "(Showed a card.)".takeIf { turn.screen != null }
        val saved = runCatching { withContext(Dispatchers.IO) { graph.memoryAgent.record(turn.question, reply, turn.at, learned = turn.learnedFrom) } }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "couldn't save the chat turn to memory", it) }
            .getOrNull() ?: return
        turn.learnedFrom = true
        if (!learnsFrom(turn.question)) {
            Log.i(TAG, "chat turn in memory (${saved.messages.size} message(s)); a question, not learned from")
            return
        }
        Log.i(TAG, "chat turn in memory (${saved.messages.size} message(s)); learning from it")
        graph.scope.launch(Dispatchers.Main) {
            // During Live, learning waits until the conversation ends: next to it on the NPU, Live's voice stutters.
            app.nodel.live.LiveActivity.on.first { !it }
            val ids = runCatching { graph.memoryAgent.learnFrom(saved) }
                .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "couldn't learn from the chat turn", it) }
                .getOrNull().orEmpty()
            if (ids.isNotEmpty()) turn.learned = sentences(ids.toSet())
            askSame(turn)
        }
    }

    // relate-memory merges two entities only when the evidence is clear; when it is weak it flags them "maybe the same"
    // and the user decides. One question at a time, under the turn just learned; each pair once while the app runs
    // (an unanswered one comes back after a restart, since memory still has it waiting).
    private val askedSame = mutableSetOf<String>()

    private suspend fun askSame(turn: Turn) {
        val pair = runCatching { withContext(Dispatchers.IO) { graph.memoryAgent.duplicates() } }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "couldn't read the maybe-the-same pairs", it) }
            .getOrNull()?.firstOrNull { "${it.aId}|${it.bId}" !in askedSame } ?: return
        askedSame += "${pair.aId}|${pair.bId}"
        val types = graph.memory.ontology?.relationshipTypes().orEmpty().toSet()
        // Each fact already names its entity ("Tom Baker works at Acme"); one with none says so.
        fun line(name: String, facts: List<String>) = facts.joinToString("; ") { SameText.readable(it, types) }.ifEmpty { "$name: nothing else known yet" }
        turn.same = SameQuestion(pair, SameText.what(pair.type), listOf(line(pair.aName, pair.aFacts), line(pair.bName, pair.bFacts)),
            "Both are linked to " + pair.shared.joinToString(" and ") { SameText.readable(it, types) } + ".")
        Log.i(TAG, "asking: is ${pair.aName} the same as ${pair.bName}? (shared: ${pair.shared.joinToString()})")
    }

    /**
     * Saves the user's answer to a "maybe the same" question: memory merges the two, or keeps them apart for good.
     *
     * @param q The question, from the turn.
     * @param same True if they are one and the same.
     */
    fun answerSame(q: SameQuestion, same: Boolean) {
        if (q.working || q.result != null) return
        q.working = true
        launch {
            val r = runCatching { withContext(Dispatchers.IO) { graph.memoryAgent.settle(q.pair, same) } }
                .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "couldn't save the maybe-the-same answer", it) }
            q.working = false
            q.result = r.fold(
                { m -> when {
                    m == null -> "Memory had already settled these two."
                    m.action == "merged" -> "${m.other} is now part of ${m.kept}."
                    else -> "Nodel apart: ${q.pair.aName} and ${q.pair.bName} are different."
                } },
                { "Couldn't save that just now." })
            Log.i(TAG, "maybe the same: ${q.pair.aName} / ${q.pair.bName} → ${if (same) "same" else "different"}: ${q.result}")
        }
    }

    // What memory learned, as sentences ("You like apples"), from the facts' ids.
    private suspend fun sentences(ids: Set<String>): List<String> {
        if (ids.isEmpty()) return emptyList()
        val g = withContext(Dispatchers.IO) { graph.noteMemory.graph() } ?: return emptyList()
        return ids.mapNotNull { g.fact(it) }.mapNotNull { g.sentence(it) }.distinct()
    }

    // "Show my reminders", "upcoming medical reminder": what's coming up, from Nodel's own to-dos and documents, on the phone.
    private suspend fun agenda(turn: Turn): Boolean {
        if (!app.nodel.agent.Agenda.asks(turn.question)) return false
        Log.i(ROUTER, "\"${turn.question}\" → AGENDA (rules)")
        turn.status = "Looking at your to-dos and documents, on this phone"
        val now = java.time.LocalDateTime.now()
        val items = app.nodel.agent.Agenda.items(graph.db.actions().open(), graph.db.docs().stored(), now)
        // "When is my next appointment with Dr Okafor?": when nothing coming up names them, the notes may (a letter, a
        // past visit), so memory answers instead of an unrelated list.
        val named = app.nodel.agent.Agenda.namedIn(turn.question)
        if (named.isNotEmpty() && items.none { i -> named.any { it in i.what.lowercase() } }) return false
        val g = GeneralTurn(turn.question)
        turn.general = g
        // "What's on my to-do list?" says the to-dos first, or that there are none; it was answered with the appointments.
        g.reply = GeneralAgent.Reply.Text(app.nodel.agent.Agenda.answer(items, now, todosFirst = app.nodel.agent.Agenda.asksTodos(turn.question)), by = "agenda")
        return true
    }

    // "How much was the energy bill?", "When is my train?": one detail of a stored document, answered from its fields
    // on the phone (no model), with the document's card under the answer. Nothing found: the usual agents answer.
    private suspend fun docFact(turn: Turn): Boolean {
        val ask = app.nodel.retrieval.DocFacts.asks(turn.question) ?: return false
        val docs = runCatching { app.nodel.retrieval.DocFinder(graph.db).find(ask.query, emptyList(), limit = 1) }.getOrDefault(emptyList())
        // A detail is read only from a document of the type asked about: "When does my passport run out?" is not the
        // repeat slip's date because the slip says "before you run out".
        val d = docs.firstOrNull()?.takeIf { f -> ask.query.types.isEmpty() || ask.query.types.any { it.equals(f.type, ignoreCase = true) } } ?: return false
        // A past departure isn't kept as an appointment: read it again from the document, as of the day before it.
        val printed = runCatching { LocalDate.parse(d.date.take(10)) }.getOrNull()
        val time = d.appointmentAt ?: printed?.let { day ->
            graph.db.notes().get(d.noteId)?.text?.let { app.nodel.pipeline.DocReader.appointment(it, day, day.minusDays(1).atStartOfDay())?.at }
        }
        turn.pastReply = app.nodel.retrieval.DocFacts.answer(ask, d, time) ?: return false
        turn.pastFoot = "From the ${ask.query.label} on this phone. Nothing was sent."
        turn.outcome = AskOutcome.Documents(ask.query, docs, emptyList(), emptyMap())
        Log.i(ROUTER, "\"${turn.question}\" → DOC ${ask.detail}")
        return true
    }

    // "Who is Priya?": what memory knows about a person, straight from the graph on the phone (no model, nothing sent).
    private suspend fun whoIs(turn: Turn): Boolean {
        val name = app.nodel.memory.WhoIs.asks(turn.question) ?: return false
        turn.status = "Looking in your memory, on this phone"
        val found = graph.noteMemory.whoIs(name) ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → WHO_IS (graph, PersonCard)")
        // The graph's facts can be thin or vague; a sentence from the notes that name them says who they are.
        turn.status = "Looking in your notes, on this phone"
        val profile = found.copy(summary = app.nodel.memory.WhoIsModel.summary(graph.ai, graph.db, found.name))
        // The profile card, laid out on the phone from memory (A2UI); its text is what the saved conversation keeps.
        turn.pastReply = app.nodel.memory.WhoIs.text(profile)
        turn.pastFoot = "From your memory, on this phone. Nothing was sent."
        turn.screen = GenUiEngine.Screen(app.nodel.genui.PersonSurface.messages(profile))
        return true
    }

    // "Plan dinner with Priya on Friday", "log £12 for lunch", "make a note that…": an editable form in a card (R30),
    // laid out on the phone. Nothing happens until the user submits it. Reminders go through the agent first (nodelAction).
    private suspend fun form(turn: Turn): Boolean {
        val draft = app.nodel.genui.Drafts.of(turn.question, null, java.time.LocalDateTime.now()) ?: return false
        if ("reminder" in draft) return false
        turn.status = "Laying out the form on this phone"
        val (d, sig) = runCatching { withContext(Dispatchers.IO) { app.nodel.genui.Gatherer(graph).gather(turn.question) } }
            .onFailure { Log.w(TAG, "gather failed: ${it.javaClass.simpleName}") }.getOrNull() ?: return false
        val r = cardWriter.onPhone(d, sig) ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → FORM ${r.parts.joinToString { it.component }} (phone)")
        turn.screen = r.screen
        turn.pastFoot = "A form laid out on this phone. Nothing happens until you submit it."
        return true
    }

    // A reminder with a time: the agent's plan as an editable form (text, date, time); submitting it is the confirmation.
    private fun reminderForm(turn: Turn, p: AgentOutcome.Preview) =
        showForm(turn, "reminder", buildMap {
            put("text", p.args.text ?: p.summary); p.args.dueAt?.let { put("when", it) }; p.args.personName?.let { put("person", it) }
            p.args.actionId?.let { put("actionId", it.toString()) }
        })

    // Shows one form, filled with [fields] (strings), e.g. ("reminder", {"text": "Call Priya", "when": "2026-12-01T18:00"}).
    private fun showForm(turn: Turn, form: String, fields: Map<String, String>) {
        val component = mapOf("reminder" to "ReminderForm", "event" to "EventForm", "note" to "NoteForm", "expense" to "ExpenseForm").getValue(form)
        val d = app.nodel.genui.Dataset(buildJsonObject {
            put("draft", buildJsonObject {
                put(form, buildJsonObject {
                    put("kind", "draft.$form"); put("about", "a $form")
                    fields.forEach { (k, v) -> if (k == "actionId") v.toLongOrNull()?.let { put(k, it) } else put(k, v) }
                })
            })
        })
        turn.screen = GenUiEngine.Screen(GenUiEngine.compile(listOf(app.nodel.genui.Part("p0", component, "d.draft.$form", null)), d))
        turn.formSent = false
        turn.pastFoot = "A form laid out on this phone. Nothing happens until you submit it."
    }

    /**
     * The bell on an open to-do in a card: a reminder form for that same to-do, so setting it gives the to-do a time
     * instead of adding a second one.
     */
    fun remindExisting(actionId: Long, text: String) {
        val turn = Turn("Remind me about “$text”")
        turn.busy = false
        turns += turn
        showForm(turn, "reminder", mapOf("text" to text, "actionId" to actionId.toString(),
            "when" to java.time.LocalDateTime.now().plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0).toString()))
    }

    // Generative UI (R30): a card for what a memory question asks (a person, promises, money, what happened, why),
    // laid out on the phone.
    private fun designCard(turn: Turn) = launch {
        val (d, sig) = runCatching { withContext(Dispatchers.IO) { app.nodel.genui.Gatherer(graph).gather(turn.question) } }
            .onFailure { Log.w(TAG, "gather failed: ${it.javaClass.simpleName}") }.getOrNull() ?: return@launch
        if (!sig.any || d.records().isEmpty()) return@launch
        cardWriter.onPhone(d, sig)?.let { r ->
            if (turn.screen == null) turn.screen = r.screen
            Log.i(ROUTER, "\"${turn.question}\" → CARD ${r.parts.joinToString { it.component }} (phone)")
        }
    }

    private val cardWriter by lazy { app.nodel.genui.GenUiWriter(graph) }

    // Summarise / rewrite / translate / proofread: on the text itself, not on facts remembered about it.
    private suspend fun textTask(turn: Turn, pin: Focus?): Boolean {
        val task = TextTask.parse(turn.question) ?: return false
        val earlier = turns.takeWhile { it !== turn }
        val lastResult = earlier.lastOrNull { it.task?.result is TextTaskAgent.Result.Done }
            ?.let { (it.task!!.result as TextTaskAgent.Result.Done).text }
        // An adjustment ("make it more formal", "now in Japanese") works on what Nodel just wrote; a new piece
        // (a summary, "as an email to Tom") is made from the note.
        val justWrote = earlier.lastOrNull { it.marker == null }
            ?.let { (it.task?.result as? TextTaskAgent.Result.Done)?.text }
            ?.takeIf { TextTask.adjusts(task) }
        val pinned = pin?.noteIds?.mapNotNull { graph.db.notes().get(it)?.text?.takeIf(String::isNotBlank) }
            ?.joinToString("\n\n")?.takeIf(String::isNotBlank)
        val (source, of) = task.inline?.let { it to "your text" }
            ?: justWrote?.let { it to "the last result" }
            ?: pinned?.let { it to "this note" }
            ?: lastResult?.let { it to "the last result" }
            ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → TEXT_TASK ${task.kind} on $of")
        val tt = TaskTurn(task, source, of)
        turn.task = tt
        turn.status = "Writing it on this phone"
        tt.result = graph.textTask.onDevice(task, source)
        return true
    }

    // Medicines: from the user's prescriptions, read on the phone. The answer is the prescription's own words plus dates.
    // Lab results and medicines from Health's part of the memory graph (health/HealthAsk): d1 picks the graph function,
    // code fills it from the graph's own names and writes the answer from the rows. The card is Health's own.
    private suspend fun healthRecords(turn: Turn): Boolean {
        val a = runCatching { graph.healthAsk.answer(turn.question) }.onFailure { Log.w(TAG, "Health's graph couldn't answer", it) }.getOrNull()
            ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → HEALTH GRAPH ${a.fn}")
        // Health keeps its own reply: it already puts the answer first, and a rewording once misstated a medicine.
        turn.pastReply = a.text
        turn.pastFoot = "From Health's part of your memory graph, on this phone. Nothing was sent."
        val card = when (a.fn) {
            app.nodel.health.HealthAsk.Fn.RESULT, app.nodel.health.HealthAsk.Fn.HISTORY ->
                a.test?.let { t -> app.nodel.genui.LabSurface.testMessages(graph.labs.all(), app.nodel.health.LabParser.keyOf(t)) }
            app.nodel.health.HealthAsk.Fn.OUT_OF_RANGE, app.nodel.health.HealthAsk.Fn.REPORT, app.nodel.health.HealthAsk.Fn.REPORTS ->
                app.nodel.genui.LabSurface.reportMessages(graph.labs.all())
            else -> app.nodel.genui.MedSurface.messages(graph.medicines.current())
        }
        card?.let { turn.screen = GenUiEngine.Screen(it) }
        return true
    }

    // Money questions from Finance's part of the memory graph (finance/FinanceAsk): who owes whom, invoices, spending.
    private suspend fun financeRecords(turn: Turn): Boolean {
        val a = runCatching { graph.financeAsk.answer(turn.question) }.onFailure { Log.w(TAG, "Finance's graph couldn't answer", it) }.getOrNull()
            ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → FINANCE GRAPH ${a.fn}")
        turn.pastReply = written(turn, app.nodel.agent.AgentReplyModel.Agent.FINANCE, a.facts, a.text)
        turn.pastFoot = "From Finance's part of your memory graph, on this phone. Nothing was sent."
        return true
    }

    // Personal details from Personal's part of the memory graph (personal/PersonalAsk): ID numbers, codes, contact details.
    private suspend fun personalRecords(turn: Turn): Boolean {
        val a = runCatching { graph.personalAsk.answer(turn.question) }.onFailure { Log.w(TAG, "Personal's graph couldn't answer", it) }.getOrNull()
            ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → PERSONAL GRAPH ${a.kind}")
        turn.pastReply = written(turn, app.nodel.agent.AgentReplyModel.Agent.PERSONAL, a.facts, a.text)
        turn.pastFoot = "From Personal's part of your memory graph, on this phone. Nothing was sent."
        turn.sensitive = a.sensitive
        return true
    }

    // One part of a message that asks two things, and who answers it alone: "health", "finance", "personal" (with that
    // agent's reply and facts) or "notes".
    private class PartAnswer(val question: String, val by: String, val text: String? = null, val facts: String? = null, val sensitive: Boolean = false)

    // "What's Rosa's number, and how much did I pay her?": a message that asks two things (agent/Parts), each answered by
    // the agent that holds it, Health, Finance or Personal alone, or else the notes. Finance's and Personal's parts are
    // written as one reply (AgentReplyModel.writeTwo); Health's part keeps its own reply; a notes part is answered from
    // the notes under it. The message is answered whole, as before, when both parts go to the same agent, a part isn't
    // about the user's own life, or a note is pinned.
    private suspend fun twoParts(turn: Turn, pin: Focus?): Boolean {
        if (pin != null) return false
        val people = runCatching { graph.noteMemory.people() }.getOrDefault(emptyList())
        val parts = app.nodel.agent.Parts.of(turn.question, people) ?: return false
        val answers = parts.map { part ->
            runCatching { graph.healthAsk.answer(part) }.getOrNull()?.let { PartAnswer(part, "health", it.text) }
                ?: runCatching { graph.financeAsk.answer(part) }.getOrNull()?.let { PartAnswer(part, "finance", it.text, it.facts) }
                ?: runCatching { graph.personalAsk.answer(part) }.getOrNull()?.let { PartAnswer(part, "personal", it.text, it.facts, it.sensitive) }
                ?: runCatching { graph.plansAsk.answer(part) }.getOrNull()?.let { PartAnswer(part, "plans", it.text, it.facts) }
                ?: runCatching { graph.actionsAsk.answer(part) }.getOrNull()?.let { PartAnswer(part, "actions", it.text, it.facts) }
                ?: PartAnswer(part, "notes").takeIf { graph.router.route(part).intent == Intent.MEMORY }
                ?: return false
        }
        if (answers[0].by == answers[1].by) return false
        Log.i(ROUTER, "\"${turn.question}\" → TWO PARTS ${answers.joinToString(" + ") { "${it.by.uppercase()} \"${it.question}\"" }}")
        turn.status = "Writing the answer, on this phone"
        val agentOf = mapOf("finance" to app.nodel.agent.AgentReplyModel.Agent.FINANCE, "personal" to app.nodel.agent.AgentReplyModel.Agent.PERSONAL,
            "plans" to app.nodel.agent.AgentReplyModel.Agent.PLANS, "actions" to app.nodel.agent.AgentReplyModel.Agent.ACTIONS)
        val written = answers.filter { it.by in agentOf }
        val records = answers.filter { it.by != "notes" }
        val both = if (written.size == 2) graph.agentReply.writeTwo(turn.question,
            written.map { app.nodel.agent.AgentReplyModel.Piece(agentOf.getValue(it.by), it.question, it.facts!!, it.text!!) }, people).text else null
        // The part only the notes hold, answered as Ask answers it alone: a stored document's detail ("When's my next
        // check-up at the dentist?"), who someone is (the person card's sentence), or else the notes, under the rest.
        val notes = answers.firstOrNull { it.by == "notes" }?.let { n ->
            turn.status = "Looking in your notes, on this phone"
            Turn(n.question).also { sub ->
                if (!docFact(sub) && !whoIs(sub)) sub.outcome = try {
                    graph.ask.ask(n.question, history = history(turn), focus = null, onParsed = { turn.status = "Answering from your notes" })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "ask failed", e)
                    AskOutcome.Failed("", emptyList(), emptyMap())
                }
            }
        }
        // In the order asked; Health's part keeps its own reply.
        turn.pastReply = (both?.let { listOf(it) } ?: answers.mapNotNull { a ->
            when (a.by) {
                "health" -> a.text
                "notes" -> null
                else -> graph.agentReply.write(agentOf.getValue(a.by), a.question, a.facts!!, a.text!!).text
            }
        }).let { said ->
            // A document's detail or who someone is goes in its place; an answer from the notes comes under the rest.
            val note = notes?.pastReply?.substringBefore('\n')
            if (note == null) said else if (answers[0].by == "notes") listOf(note) + said else said + note
        }.joinToString(" ")
        turn.found = records.joinToString(" ") { it.text!! }
        turn.facts = written.joinToString("\n") { it.facts!! }.ifEmpty { null }
        turn.sensitive = answers.any { it.sensitive }
        turn.pastFoot = "From ${records.joinToString(" and ") { "${it.by.replaceFirstChar(Char::uppercase)}'s" }} part${if (records.size > 1) "s" else ""} " +
            "of your memory graph${if (notes != null) " and your notes" else ""}, on this phone. Nothing was sent."
        notes?.let { n -> turn.outcome = n.outcome; n.screen?.let { turn.screen = it } }
        return true
    }

    // What the user asked Nodel to do on the phone, from Actions' part of the memory graph (actions/ActionsAsk). First of
    // the graph agents: it answers only questions about what the user asked Nodel to do.
    private suspend fun actionsRecords(turn: Turn): Boolean {
        val a = runCatching { graph.actionsAsk.answer(turn.question) }.onFailure { Log.w(TAG, "Actions' graph couldn't answer", it) }.getOrNull()
            ?: return false
        // Nothing Nodel was asked to do, for what the user did ("Who did I message the morning after my seizure?"): they
        // may have done it themselves and written it down. Their own sentence answers when d1 is sure of one; never LFM3's
        // wording, which answered "What alarm did I set for the dentist?" with the Keppra alarms. Otherwise Actions says so.
        if (a.fn == "none" && a.mine) {
            val o = try { graph.ask.ask(turn.question, history = history(turn), quoteOnly = true) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            if (o is AskOutcome.Answer) {
                Log.i(ROUTER, "\"${turn.question}\" → ACTIONS none → NOTES quote")
                turn.outcome = o
                return true
            }
        }
        Log.i(ROUTER, "\"${turn.question}\" → ACTIONS GRAPH ${a.fn}")
        // Its own sentences, not LFM3's: rewritten, they said "You saved Rosa's number in your Contacts" and "two texts
        // in your messages", which Nodel can't know (it only opened those apps). Health keeps its own replies too.
        turn.found = a.text
        turn.facts = a.facts
        turn.pastReply = a.text
        turn.pastFoot = "From Actions' part of your memory graph (what you asked me to do), on this phone. Nothing was sent."
        return true
    }

    // Whether the user did what they said they'd do (agent/loop/KeptAsk), from Follow-ups' part of the memory graph: what
    // check-ins asked and the user answered, or the note that showed it done. Its own sentences; only questions about
    // one of those outcomes.
    private suspend fun keptRecords(turn: Turn, money: Boolean): Boolean {
        if (!app.nodel.agent.RouterRules.isQuestion(turn.question)) return false
        val a = runCatching { graph.keptAsk.answer(turn.question, money) }.onFailure { Log.w(TAG, "Outcomes' graph couldn't answer", it) }.getOrNull()
            ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → KEPT GRAPH ${a.fn}")
        turn.found = a.text
        turn.pastReply = a.text
        turn.pastFoot = "From your check-in answers, notes and to-dos, in your memory graph on this phone. Nothing was sent."
        return true
    }

    // Time questions about people and things (history/HistoryAsk): when someone first or last came up in the notes, who
    // was new in a month, a thing's story, from the dated notes the memory graph says name them. Its own sentences.
    private suspend fun historyRecords(turn: Turn, live: Boolean = false): Boolean {
        if (!app.nodel.agent.RouterRules.isQuestion(turn.question)) return false
        // Where the user lives comes after Personal, which answers address questions from its own records.
        val a = runCatching { graph.historyAsk.answer(turn.question, live) }.onFailure { Log.w(TAG, "History couldn't answer", it) }.getOrNull()
            ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → TIME ${a.fn}")
        turn.found = a.text
        turn.pastReply = a.text
        turn.pastFoot = "From your dated notes and who your memory graph says they name, on this phone. Nothing was sent."
        return true
    }

    // Walking questions ("How far is my dentist from home?", maps/WalkAsk): the walk along the user's own map's streets,
    // worked out on the phone. Its own sentences.
    private suspend fun walkRecords(turn: Turn): Boolean {
        if (!app.nodel.agent.RouterRules.isQuestion(turn.question)) return false
        val a = runCatching { graph.walkAsk.answer(turn.question) }.onFailure { Log.w(TAG, "Walk couldn't answer", it) }.getOrNull() ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → WALK")
        turn.found = a
        turn.pastReply = a
        turn.pastFoot = "From your places and your map's streets (© OpenStreetMap contributors), on this phone. Nothing was sent."
        return true
    }

    // "Near" questions and requests ("Restaurants near me", maps/NearbyAsk): the places on the user's own map near them, or
    // near a place Nodel knows, nearest walk first; worked out on the phone, with no internet. Its own sentences.
    private suspend fun nearbyRecords(turn: Turn): Boolean {
        val asked = System.currentTimeMillis()
        val a = runCatching { graph.nearbyAsk.answer(turn.question) }.onFailure { Log.w(TAG, "Nearby couldn't answer", it) }.getOrNull() ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → NEARBY")
        turn.found = a
        // With places found, a card shows them (a small map, each place with its walk) under a one-line reply, which is the
        // turn's saved reply; the places stay on the turn for follow-ups (nearbyFollow) while the app runs.
        val focus = graph.maps.focus?.takeIf { it.at >= asked && it.places.isNotEmpty() }
        turn.nearby = focus
        turn.places = focus?.let { f -> app.nodel.maps.NearbyRules.parse(turn.question)?.let { app.nodel.maps.PlacesContext(f, it) } }
        turn.pastReply = focus?.let { app.nodel.maps.NearbyRules.lead(it) } ?: a
        turn.pastFoot = NEARBY_FOOT
        return true
    }

    // A follow-up about the places just listed ("How far is the second one?", "Is that near home?", "Directions to the
    // first one", "What about pharmacies?"; maps/NearbyFollowRules), answered from that list and the user's map before any
    // other step reads it as a question of its own: the walk step didn't know "the second one", the phone agent sent "the
    // first one" to Maps as a place, and the general model answered "Is that near home?" without the list.
    private suspend fun nearbyFollow(turn: Turn): Boolean {
        val last = turns.getOrNull(turns.size - 2)?.places?.takeIf { System.currentTimeMillis() - it.focus.at < FollowChips.WINDOW_MS } ?: return false
        val f = runCatching { graph.nearbyAsk.follow(turn.question, last) }.onFailure { Log.w(TAG, "Nearby follow-up couldn't answer", it) }.getOrNull()
            ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → NEARBY FOLLOW-UP")
        turn.places = f.context
        f.directions?.let { p ->
            // Walking directions to the place's spot on the map, as the places card's Directions button opens them.
            val d = DeviceTurn(turn.question)
            turn.device = d
            show(d, Understanding.Ready(walkTo(p)))
            return true
        }
        turn.found = f.text
        if (f.listed) turn.nearby = f.context.focus
        turn.pastReply = if (f.listed) app.nodel.maps.NearbyRules.lead(f.context.focus) else f.text
        turn.pastFoot = NEARBY_FOOT
        return true
    }

    // A short follow-up to what Plans just answered ("And Tom?" after "When am I seeing Priya?", "What about Friday?" after
    // "What's on Thursday?"; plans/PlansFollow): the whole question, answered by Plans, if it can. Before, "When?" and
    // "And Tom?" went to the notes, which answered from the conversation with notes that didn't say it.
    private suspend fun plansFollow(turn: Turn): Boolean {
        val last = turns.getOrNull(turns.size - 2)?.plansAsked?.takeIf { System.currentTimeMillis() - it.at < FollowChips.WINDOW_MS } ?: return false
        val asked = app.nodel.plans.PlansFollow.rewrite(turn.question, last) { w ->
            app.nodel.plans.PlanText.dates(w.lowercase(), java.time.LocalDate.now()).isNotEmpty() } ?: return false
        val a = runCatching { graph.plansAsk.answer(asked) }.onFailure { Log.w(TAG, "Plans' graph couldn't answer", it) }.getOrNull() ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → PLANS FOLLOW-UP \"$asked\" ${a.fn}")
        turn.plansAsked = app.nodel.plans.PlansFollow.Asked(asked, a.names, a.fn)
        turn.pastReply = written(turn, app.nodel.agent.AgentReplyModel.Agent.PLANS, a.facts, a.text, asked)
        turn.pastFoot = if (a.fromCalendar) "From your calendar and Plans' part of your memory graph, on this phone. Nothing was sent."
            else "From Plans' part of your memory graph, on this phone. Nothing was sent."
        return true
    }

    private fun walkTo(p: app.nodel.maps.Maps.Near): app.nodel.agent.device.DevicePlan {
        val call = app.nodel.agent.device.DeviceCall(app.nodel.agent.device.DeviceTool.DIRECTIONS,
            mapOf("destination" to "${p.lat},${p.lon}", "mode" to "walking"), app.nodel.agent.device.Engine.RULES)
        val plan = (app.nodel.agent.device.DeviceValidator.validate(call) as Understanding.Ready).plan
        return plan.copy(summary = "Walking directions to ${p.name}", detail = "Walking, to its spot on your map",
            text = plan.text + ("label" to p.name))
    }

    // Plans and promises from Plans' part of the memory graph (plans/PlansAsk): when something is, who promised what.
    private suspend fun plansRecords(turn: Turn): Boolean {
        val a = runCatching { graph.plansAsk.answer(turn.question) }.onFailure { Log.w(TAG, "Plans' graph couldn't answer", it) }.getOrNull()
            ?: return false
        Log.i(ROUTER, "\"${turn.question}\" → PLANS GRAPH ${a.fn}")
        turn.plansAsked = app.nodel.plans.PlansFollow.Asked(turn.question, a.names, a.fn)
        turn.pastReply = written(turn, app.nodel.agent.AgentReplyModel.Agent.PLANS, a.facts, a.text)
        turn.pastFoot = if (a.fromCalendar) "From your calendar and Plans' part of your memory graph, on this phone. Nothing was sent."
            else "From Plans' part of your memory graph, on this phone. Nothing was sent."
        return true
    }

    // The agent writes its reply for the question from what its query found (agent/AgentReplyModel); its own output is
    // kept on the turn, and shown instead when the written reply fails a check.
    // [asked] is the question the facts answer: a follow-up's whole question ("When am I seeing Tom?" for "And Tom?").
    private suspend fun written(turn: Turn, agent: app.nodel.agent.AgentReplyModel.Agent, facts: String, found: String, asked: String = turn.question): String {
        turn.found = found
        turn.facts = facts
        turn.status = "Writing the answer, on this phone"
        val people = runCatching { graph.noteMemory.people() }.getOrDefault(emptyList())
        return graph.agentReply.write(agent, asked, facts, found, people).text
    }

    private suspend fun medicines(turn: Turn): Boolean {
        val meds = runCatching { graph.medicines.current() }.getOrDefault(emptyList())
        if (meds.isEmpty() || !MedRules.asks(turn.question, meds.map { it.med.name })) return false
        Log.i(ROUTER, "\"${turn.question}\" → MEDICINES")
        turn.pastReply = MedSurface.answer(meds, turn.question)
        turn.pastFoot = "Read from your prescriptions on this phone. Nothing was sent."
        MedSurface.messages(meds)?.let { turn.screen = GenUiEngine.Screen(it) }
        return true
    }

    // Blood tests: the user's own lab reports, read on the phone. A report, one test, or a plain-words explanation.
    private suspend fun labs(turn: Turn): Boolean {
        val q = turn.question
        val reports = runCatching { graph.labs.all() }.getOrDefault(emptyList())
        if (reports.isEmpty()) return false
        val tests = reports.flatMap { it.results }.distinctBy { it.key }.map { it.key to LabRules.names(it) }
        when (val ask = LabRules.parse(q, tests)) {
            null -> return false
            LabRules.Ask.Report -> {
                Log.i(ROUTER, "\"$q\" → LAB report")
                val latest = reports.last()
                val out = latest.results.count { it.status == LabParser.Status.HIGH || it.status == LabParser.Status.LOW }
                turn.pastReply = "Your blood test from ${latest.date.format(DAY_MONTH_YEAR)}: " +
                    if (out == 0) "every result is inside the lab's range."
                    else "$out of ${latest.results.size} results are outside the lab's range. Tap one to see it over time."
                turn.pastFoot = "Read from the report on this phone. Nothing was sent."
                LabSurface.reportMessages(reports)?.let { turn.screen = GenUiEngine.Screen(it) }
            }
            is LabRules.Ask.Test -> {
                Log.i(ROUTER, "\"$q\" → LAB test ${ask.key}")
                turn.pastReply = LabSurface.plainFacts(reports, ask.key)?.removeSuffix(" Ask your doctor what it means for you.")
                turn.pastFoot = "Read from your reports on this phone. Nothing was sent."
                LabSurface.testMessages(reports, ask.key)?.let { turn.screen = GenUiEngine.Screen(it) }
            }
            is LabRules.Ask.Explain -> {
                Log.i(ROUTER, "\"$q\" → LAB explain ${ask.key}")
                turn.status = "Explaining on this phone"
                // The facts in the prompt come from the report.
                val text = LabSurface.explainPrompt(reports, ask.key)?.let { prompt ->
                    runCatching { TextTask.clean(graph.ai.onDeviceText(prompt).value) }.getOrNull()?.takeIf { it.isNotBlank() }
                }
                turn.pastReply = text ?: LabSurface.plainFacts(reports, ask.key)
                turn.pastFoot = if (text != null) "Explained on this phone. Nothing was sent. Nodel doesn't diagnose."
                    else "The model on this phone wasn't available, so these are just the facts from your report."
            }
        }
        return true
    }

    // The router picks the agent. With a note pinned, a statement is kept only when the user says so ("remember…"),
    // and what would go to the general agent goes to memory, which has the pinned note.
    private suspend fun route(turn: Turn, request: String, forced: Intent?, allowSave: Boolean, pin: Focus?,
                              corrects: Triple<RouteMemory.Route, String, Double?>? = null) {
        val q = turn.question
        val decided = forced?.let { Router.Decision(it, "user") }
            ?: graph.router.route(q, allowSave && (pin == null || RouterRules.isSave(q)))
        val intent = if (pin != null && forced == null && decided.intent == Intent.GENERAL && !WorldClock.asks(q)) Intent.MEMORY
            else decided.intent
        // After "I was asking", or like a message the user said they were asking: answered, not kept.
        val asked = !allowSave || decided.asked
        Log.i(ROUTER, "\"$q\" → $intent (${decided.by}${decided.like?.let { ", like \"$it\" the user corrected" }.orEmpty()})")
        val route = RouteMemory.Route(intent, asked && intent == Intent.MEMORY)
        turn.route = Triple(route, decided.by, decided.confidence)
        // A correction of an earlier turn with the same words: both routes go into memory's graph (agent/RouteMemory).
        if (corrects != null && corrects.first != route) graph.scope.launch(Dispatchers.IO) {
            graph.routes.corrected(q, corrects.first, corrects.second, corrects.third, route)
        }
        turn.by = when (intent) {
            Intent.DEVICE -> "device"; Intent.HEALTH -> "health-log"; Intent.SAVE -> "save"; Intent.GENERAL -> "general"
            Intent.NODEL_ACTION -> "action"; Intent.MEMORY -> if (pin == null && !asked && RouterRules.tells(q)) "told" else "notes"
        }
        when (intent) {
            Intent.DEVICE -> device(turn, request)
            Intent.HEALTH -> health(turn)
            Intent.SAVE -> save(turn)
            Intent.GENERAL -> general(turn)
            Intent.NODEL_ACTION -> if (!nodelAction(turn)) { turn.by = "notes"; memory(turn, pin) }
            // Told, not asked ("My name is Pramod, I'm an engineer"): memory learns it; Nodel replies.
            Intent.MEMORY -> if (pin == null && !asked && RouterRules.tells(q)) told(turn) else memory(turn, pin)
        }
    }

    private suspend fun device(turn: Turn, request: String) {
        turn.status = "Understanding the request on this phone"
        val all = graph.device.understandAll(request)
        if (all.size == 1) {
            val d = DeviceTurn(request)
            turn.device = d
            var u = withLastAnswer(all[0].second, turn)
            // The reply didn't help ("4 December" to "What time?"): asking the same question again would trap every
            // later message in it. Say what's missing once, and let the next message start fresh.
            if (u is Understanding.Clarify && u.question == turn.answersQuestion)
                u = Understanding.NotUnderstood("I still couldn't tell from that. Say the whole request again with what's missing, " +
                    "for example \"remind me to see the doctor on 4 December at 9am\"")
            val lookup = runsAtOnce(u)?.takeIf { it.tool == app.nodel.agent.device.DeviceTool.LOOKUP_CONTACT }
            if (lookup == null) { show(d, u); return }
            // A number or address the contacts don't have may be in the notes ("Rosa's number is 07700 900123"): Ask looks
            // there, and shows the notes' answer instead. Found nowhere: "not in your contacts" stands.
            d.understanding = u
            runNow(d, lookup, fallback = false)
            if (d.result is DeviceResult.Failed) {
                turn.status = "Looking in your notes"
                val o = try { graph.ask.ask(turn.question, history = history(turn)) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (o is AskOutcome.Answer) { turn.device = null; turn.outcome = o }
            }
            return
        }
        // Several commands in one message: each gets its own card and runs in order. Harmless steps run at once; after
        // a step opens another app, the rest wait for a tap (Android blocks launches from the background).
        val steps = all.mapIndexed { i, (text, _) -> DeviceTurn(text).also { it.step = "Step ${i + 1} of ${all.size}" } }
        turn.device = steps.first()
        turn.moreDevices += steps.drop(1)
        turn.busy = false
        var leftNodel = false
        steps.zip(all).forEach { (d, step) ->
            val u = withLastAnswer(step.second, turn)
            d.understanding = u
            val plan = runsAtOnce(u)
            if (!leftNodel && plan != null) {
                runNow(d, plan, fallback = false)
                leftNodel = d.result is DeviceResult.Opened || d.result is DeviceResult.OpenCamera
            }
        }
    }

    private suspend fun health(turn: Turn) {
        val req = HealthRules.parse(turn.question) ?: HealthRequest.Ask(turn.question)
        if (req is HealthRequest.Open) {
            events.send(ChatEvent.OpenHealth)
            return
        }
        val h = HealthTurn(req)
        turn.health = h
        when (req) {
            is HealthRequest.Query -> {
                turn.status = "Adding up your logs on this phone"
                h.text = graph.health.answer(req, withCard = HealthSurface.componentFor(req) != null)
                // The matching health card under the answer, laid out on the phone.
                HealthSurface.messages(graph, req)?.let { turn.screen = GenUiEngine.Screen(it) }
            }
            is HealthRequest.Ask -> {
                turn.status = "Reading your health log on this phone"
                h.byModel = true
                h.text = graph.health.chat(turn.question, history(turn))
            }
            is HealthRequest.LogWeight -> {
                h.weightId = graph.health.logWeight(req.kg)
                h.text = "Logged ${HealthMath.fmt(req.kg)} kg for today."
                HealthSurface.messages(graph, req)?.let { turn.screen = GenUiEngine.Screen(it) }
            }
            is HealthRequest.LogFood -> {
                turn.status = "Working out the calories"
                h.day = graph.health.day()
                h.outcome = graph.health.analyzeText(req.food, req.meal)
            }
            else -> {}
        }
    }

    // Told, not asked: kept at once as a note (Undo on the card), organised on the phone like any other.
    private suspend fun save(turn: Turn) {
        val text = Agent.cleanSave(turn.question)
        if (text.isBlank()) {
            turn.agent = AgentOutcome.Clarify("What should I keep?")
            return
        }
        turn.status = "Keeping it on this phone"
        turn.saved = SavedTurn(graph.notes.addText(text, LocalDate.now()), text)
    }

    private suspend fun general(turn: Turn) {
        turn.status = "Thinking on this phone"
        val g = GeneralTurn(turn.question)
        turn.general = g
        // A live question ("Will it rain in Brighton today?") with web search on: the search opens in Chrome, the screen
        // helper reads the results and LFM3 answers from them on this phone (web/WebSearch). Off, the model says it can't see
        // live data, as before.
        if (app.nodel.web.WebSearch.enabled(graph.context) && app.nodel.agent.RouterRules.needsWeb(turn.question)) {
            turn.status = "Searching the web in Chrome"
            g.reply = GeneralAgent.Reply.Text(app.nodel.web.WebSearch.answer(graph, turn.question).text, by = "web")
            return
        }
        g.reply = graph.general.answer(turn.question, history(turn), h24 = DateFormat.is24HourFormat(graph.context))
        // "I don't have that information. I can look it up in your notes": the question was about the user's life after
        // all ("When is the Leeds deck due?"), so the notes answer it. Their answer replaces the refusal; none, it stays.
        val said = (g.reply as? GeneralAgent.Reply.Text)?.text ?: return
        if (!app.nodel.retrieval.AskEngine.declined(said) || app.nodel.agent.RouterRules.needsWeb(turn.question)) return
        turn.status = "Looking in your notes"
        val o = try { graph.ask.ask(turn.question, history = history(turn)) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        if (o is AskOutcome.Answer) { turn.general = null; turn.outcome = o; turn.by = "notes"; Log.i(ROUTER, "\"${turn.question}\" → GENERAL declined; answered from the notes") }
    }

    // A to-do or reminder: a preview to confirm. False when the agent says it is a question for memory after all.
    private suspend fun nodelAction(turn: Turn, request: String = turn.question): Boolean {
        turn.status = "Understanding the request on this phone"
        val a = try {
            graph.agent.plan(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "plan failed", e)
            AgentOutcome.Failed("something went wrong on this phone")
        }
        if (a is AgentOutcome.Navigate && a.tool == Tool.LIST_ACTIONS) {
            // In voice mode the list is said, not opened: leaving Ask ends the conversation out loud.
            if (app.nodel.live.LiveActivity.on.value) {
                turn.pastReply = TodoText.say(graph.db.actions().open().map { it.text })
                turn.pastFoot = "From your to-dos, on this phone. Nothing was sent."
                return true
            }
            events.send(ChatEvent.OpenActions)
            return true
        }
        if (a is AgentOutcome.Navigate) return false
        if (a is AgentOutcome.Preview && a.tool == Tool.ADD_ACTION && a.args.dueAt != null) { reminderForm(turn, a); return true }
        // The model couldn't plan it: a clear "remind me to … at …" still gets its form, read
        // by rules. The form is the confirmation, so nothing happens unless the user checks it and taps Set reminder.
        if (a is AgentOutcome.Failed) app.nodel.genui.Drafts.of(request, null, java.time.LocalDateTime.now())?.get("reminder")?.let { r ->
            fun f(k: String) = (r[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            val text = f("text")?.takeIf { it.isNotBlank() } ?: return@let
            Log.i(ROUTER, "\"$request\" → reminder form from rules (the agent couldn't plan it)")
            reminderForm(turn, AgentOutcome.Preview("rules", Tool.ADD_ACTION, app.nodel.agent.tasks.PlanArgs(text = text, dueAt = f("when")), "Remind me to $text", null, "rules"))
            return true
        }
        turn.agent = a
        return true
    }

    /**
     * Something the user told Nodel in the chat ("My sister Anna lives in Melbourne"): Nodel replies, and memory learns from
     * that chat message itself, so each fact links to the message that stated it. What was learned shows under the
     * reply ("Added to your memory"), read back from the graph.
     */
    private suspend fun told(turn: Turn) {
        val q = turn.question.trim()
        Log.i(ROUTER, "\"$q\" → TOLD (memory learns from the chat)")
        turn.status = "Answering and adding this to your memory"
        turn.learnedFrom = true
        val reply = runCatching { graph.memoryAgent.tell(q) }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "reply to a told message failed: ${it.javaClass.simpleName}") }.getOrNull()
        turn.outcome = AskOutcome.Answer(reply?.text?.takeIf { it.isNotBlank() && !app.nodel.retrieval.AskEngine.declined(it) } ?: "Got it.",
            app.nodel.core.ai.Source.ON_DEVICE,
            emptyList(), emptySet(), emptyMap(), traceId = reply?.traceId, calls = reply?.calls.orEmpty(), seconds = reply?.seconds)
        val ids = reply?.learned.orEmpty().toSet()
        turn.learned = sentences(ids)
        if (turn.learned.isEmpty()) turn.learning = if (reply == null) "Nodel couldn't take this in just now." else "Nothing new for your memory in this."
        Log.i(TAG, "told: ${ids.size} fact(s) learned from the chat message")
    }

    private suspend fun memory(turn: Turn, pin: Focus?) {
        if (pin == null) designCard(turn)
        turn.outcome = try {
            graph.ask.ask(turn.question, history = history(turn), focus = pin, onParsed = { turn.status = "Answering from your notes" })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "ask failed", e)
            AskOutcome.Failed("", emptyList(), emptyMap())
        }
    }

    // The last two exchanges before [before], for follow-ups ("and what about her?").
    private fun history(before: Turn): List<Pair<String, String>> =
        turns.takeWhile { it !== before }.filter { it.marker == null }.takeLast(2).mapNotNull { tr ->
            val reply = (tr.general?.reply as? GeneralAgent.Reply.Text)?.text
                ?: (tr.outcome as? AskOutcome.Answer)?.text
                ?: tr.health?.text
                ?: (tr.task?.result as? TextTaskAgent.Result.Done)?.text
                ?: tr.pastReply
            reply?.takeIf { tr.question.isNotBlank() }?.let { tr.question to it }
        }

    // ------------------------------------------------------------------ photos and documents

    /** Sorts a photo on the phone: a meal goes to the health log; anything else is kept as a note. */
    fun askPhoto(file: File) {
        val turn = Turn("", photo = file.absolutePath)
        turns += turn
        launch(turn) {
            turn.status = "Looking at your photo on this phone"
            when (PhotoSort.kind(graph.context, file)) {
                PhotoSort.Kind.MEAL -> mealFromPhoto(turn, file)
                null -> turn.choice = PhotoChoice(file)
                else -> keepPhoto(turn, file, "Sorted on this phone. Nothing left it.")
            }
        }
    }

    /** The user said what a photo is, after the phone couldn't tell. */
    fun pickedPhoto(turn: Turn, choice: PhotoChoice, meal: Boolean) {
        turn.busy = true
        launch(turn) {
            if (meal) mealFromPhoto(turn, choice.file) else keepPhoto(turn, choice.file, "Nodel on this phone. Nothing left it.")
        }
    }

    /** Keeps a shared or picked file: an image is sorted like a photo; anything else is kept as a document note. */
    fun askDoc(uri: Uri, mime: String?) {
        if (mime?.startsWith("image/") == true) {
            launch {
                val file = File(photosDir(), "photo-${System.currentTimeMillis()}.jpg")
                val copied = withContext(Dispatchers.IO) {
                    runCatching { graph.context.contentResolver.openInputStream(uri)!!.use { i -> file.outputStream().use { i.copyTo(it) } } }.isSuccess
                }
                if (copied) askPhoto(file)
            }
            return
        }
        val turn = Turn("Added a document")
        turns += turn
        launch(turn) {
            turn.status = "Keeping it on this phone"
            turn.saved = SavedTurn(graph.notes.addFile(uri, mime, LocalDate.now()), "", reading = true)
        }
    }

    private suspend fun keepPhoto(turn: Turn, file: File, sortedBy: String) {
        turn.saved = SavedTurn(graph.notes.addPhotoFile(file, LocalDate.now()), "", file.absolutePath, sortedBy)
    }

    private suspend fun mealFromPhoto(turn: Turn, file: File) {
        val food = PhotoSort.moveTo(file, graph.health.newPhotoFile())
        turn.photo = food.absolutePath
        turn.status = "Working out the calories"
        val h = HealthTurn(HealthRequest.LogFood("photo", null))
        h.day = graph.health.day()
        val outcome = graph.health.analyzePhoto(food)
        if (outcome is Health.Outcome.NotFood) {
            // The model says it isn't food after all: keep it as a photo instead.
            val back = PhotoSort.moveTo(food, File(photosDir(), food.name.replace("meal-", "photo-")))
            turn.photo = back.absolutePath
            keepPhoto(turn, back, "Not food, so Nodel kept it as a photo.")
        } else {
            h.outcome = outcome
            turn.health = h
        }
    }

    private fun photosDir() = File(graph.context.filesDir, "photos").apply { mkdirs() }

    // ------------------------------------------------------------------ Home suggestions and found documents

    /** "Remind me" from a suggestion: the to-do preview, filled in on the phone (no model call). [at] is ISO local. */
    fun remind(text: String, at: String, briefKey: String? = null) {
        val due = runCatching { LocalDateTime.parse(at) }.getOrNull() ?: return
        val task = text.trim().trimEnd('.').replaceFirstChar { it.uppercase() }
        val turn = Turn("Remind me to ${task.replaceFirstChar { it.lowercase() }}")
        turn.busy = false
        turn.briefKey = briefKey
        turns += turn
        turn.agent = AgentOutcome.Preview(UUID.randomUUID().toString(), Tool.ADD_ACTION, PlanArgs(text = task, dueAt = due.toString()),
            "Add to-do: $task", "Reminder " + due.format(REMINDER_AT), "brief")
    }

    /** "Add to calendar": the device agent's calendar event, filled in from a suggestion or a document. [at] is ISO local. */
    fun addEvent(title: String, at: String, briefKey: String? = null) {
        val turn = Turn("Add “$title” to my calendar")
        turn.busy = false
        turn.briefKey = briefKey
        turns += turn
        val d = DeviceTurn(turn.question)
        turn.device = d
        show(d, DeviceValidator.validate(DeviceCall(DeviceTool.CREATE_EVENT, mapOf("title" to title, "datetime" to at), Engine.RULES)))
    }

    /**
     * A phone action asked for on the Nodel device and tapped in its notification (`link/LinkService`): its card, checked
     * on this phone and confirmed here like any other (T0 runs at once, T1 waits for a tap, T2 opens the app on a tap).
     *
     * @param said What the user said to the device, e.g. "Call Mum"; the turn's words.
     * @param toolId The action, e.g. "call" (a [DeviceTool] id); an unknown one is ignored.
     * @param args Its details as said, e.g. mapOf("person" to "Mum").
     */
    fun fromDevice(said: String, toolId: String, args: Map<String, String>) {
        val tool = DeviceTool.entries.firstOrNull { it.id == toolId } ?: return
        val turn = Turn(said)
        turn.busy = false
        turns += turn
        val d = DeviceTurn(turn.question)
        turn.device = d
        show(d, DeviceValidator.validate(DeviceCall(tool, args, Engine.LINKED)))
    }

    /** "Add to calendar" on a found document with an appointment in it. */
    fun addToCalendar(doc: FoundDoc) {
        val at = doc.appointmentAt ?: return
        addEvent(listOfNotNull(doc.appointmentWhat, doc.merchant?.let { "at $it" }).joinToString(" ").ifBlank { doc.title }, at.toString())
    }

    // ------------------------------------------------------------------ actions on a turn

    /** Runs a phone action the user tapped (or a harmless one at once). [fallback]: open the app instead. */
    fun runDevice(d: DeviceTurn, plan: DevicePlan, fallback: Boolean) {
        launch { runNow(d, plan, fallback) }
    }

    /**
     * Runs a phone action once the user answered the permission prompt. Without calendar access, reading the
     * calendar can't work at all; other actions fall back to opening the app.
     */
    fun afterPermission(d: DeviceTurn, plan: DevicePlan, granted: Boolean) {
        if (granted || plan.tool !in CALENDAR_READS) runDevice(d, plan, fallback = !granted)
        else d.result = DeviceResult.Failed("Nodel can't read your calendar without calendar access.")
    }

    /** Undoes a phone action, by its audit id. */
    fun undoDevice(d: DeviceTurn, auditId: Long) {
        launch { graph.agent.undo(auditId).let { ok -> d.undone = ok; d.undoFailed = !ok } }
    }

    /** Runs a to-do or reminder the user confirmed. Asks for the notification permission first if it has a reminder. */
    fun confirm(turn: Turn, preview: AgentOutcome.Preview) {
        launch {
            val needsNotifications = preview.args.dueAt != null &&
                ContextCompat.checkSelfPermission(graph.context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            if (needsNotifications) events.send(ChatEvent.AskNotificationPermission)
            turn.auditId = graph.agent.execute(preview)
            if (turn.auditId != null) briefDone(turn)
        }
    }

    /**
     * Acts on a form in a card (A2UI): the user reviewed the fields and tapped its button, so this is their
     * confirmation. The fields are checked here, on the phone; nothing in the card runs anything itself.
     *
     * A reminder is set like a confirmed one; an event opens the calendar app filled in, to save there; a note is
     * saved; an expense is saved as a note ("Spent £12.50 on lunch."). What happened is shown under the card.
     */
    fun submitForm(turn: Turn, f: Map<String, Any?>) {
        // Once per form: a second tap (after scrolling the card away and back) must not add it again.
        if (turn.formSent) return
        turn.formSent = true
        launch {
            turn.done = runCatching { formAction(turn, f).also { briefDone(turn) } }
                .onFailure { e ->
                    Log.w(ROUTER, "form submit failed: ${e.javaClass.simpleName}")
                    // The form comes back with what the user entered, so they can fix it and submit again.
                    (f["form"] as? String)?.let { form -> showForm(turn, form, f.filterKeys { it != "form" }.mapNotNull { (k, v) -> v?.let { k to it.toString() } }.toMap()) }
                }
                .getOrElse { e -> (e as? FormProblem)?.message ?: "I couldn't do that. Check the fields and try again." }
        }
    }

    /** A form the user can fix: the message says what to change. */
    private class FormProblem(message: String) : Exception(message)

    // What a submitted form does; the text shown under it, or null when a card already says it (a reminder's Done card).
    private suspend fun formAction(turn: Turn, f: Map<String, Any?>): String? {
        fun v(k: String) = f[k]?.toString()?.trim().orEmpty()
        val fmt = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", java.util.Locale.UK)
        return when (v("form")) {
            "reminder" -> {
                require(v("text").isNotBlank()) { "empty reminder" }
                val at = java.time.LocalDateTime.parse(v("when"))
                // As the agent's own check: a reminder in the past would never ring.
                if (!at.isAfter(java.time.LocalDateTime.now())) throw FormProblem("That time has already passed. Pick a later time and tap Set reminder again.")
                v("actionId").toLongOrNull()?.let { id ->
                    val p = AgentOutcome.Preview(java.util.UUID.randomUUID().toString(), Tool.SET_DUE_DATE,
                        app.nodel.agent.tasks.PlanArgs(actionId = id, dueAt = at.toString()), "Remind me about “${v("text")}”, ${at.format(fmt)}", null, "genui")
                    turn.auditId = graph.agent.execute(p)
                    turn.agent = p
                    return null
                }
                if (ContextCompat.checkSelfPermission(graph.context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    events.send(ChatEvent.AskNotificationPermission)
                val p = AgentOutcome.Preview(java.util.UUID.randomUUID().toString(), app.nodel.agent.tasks.Tool.ADD_ACTION,
                    app.nodel.agent.tasks.PlanArgs(text = v("text"), dueAt = at.toString()),
                    "Remind me to ${v("text").let { t -> if (t.getOrNull(1)?.isUpperCase() == true) t else t.replaceFirstChar { it.lowercase() } }}, ${at.format(fmt)}", null, "genui")
                // The usual Done card, with Undo and See to-dos.
                turn.auditId = graph.agent.execute(p)
                turn.agent = p
                null
            }
            "event" -> {
                require(v("title").isNotBlank()) { "empty event" }
                val at = java.time.LocalDateTime.parse(v("when")).atZone(java.time.ZoneId.systemDefault())
                val i = android.content.Intent(android.content.Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                    .putExtra(android.provider.CalendarContract.Events.TITLE, v("title"))
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, at.toInstant().toEpochMilli())
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, at.plusHours(1).toInstant().toEpochMilli())
                    .putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, v("place"))
                    .putExtra(android.provider.CalendarContract.Events.DESCRIPTION, if (v("with").isNotBlank()) "With ${v("with")}" else "")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                graph.context.startActivity(i)
                "Opened in your calendar to save: ${v("title")}, ${at.toLocalDateTime().format(fmt)}."
            }
            "note" -> { require(v("text").isNotBlank()) { "empty note" }; graph.notes.addText(v("text"), java.time.LocalDate.now()); "Saved to your notes." }
            "expense" -> {
                val amt = v("amount").removePrefix("£").toDouble()
                require(amt > 0 && v("what").isNotBlank()) { "bad expense" }
                // "Lunch" reads "lunch" inside a sentence; a name or a shop in capitals ("ARGOS", "Fernhill Books") stays.
                val what = v("what").let { w -> if (w.getOrNull(1)?.isUpperCase() == true || ' ' in w && w.split(' ').drop(1).any { it.firstOrNull()?.isUpperCase() == true }) w else w.replaceFirstChar { it.lowercase() } }
                graph.notes.addText("Spent £%.2f on %s.".format(java.util.Locale.UK, amt, what), java.time.LocalDate.parse(v("date")))
                "Logged £%.2f for %s.".format(java.util.Locale.UK, amt, what)
            }
            else -> error("unknown form")
        }
    }

    /** The user cancelled a to-do or reminder: nothing changes. */
    fun cancel(turn: Turn) {
        turn.agent = null
        turn.done = "Cancelled. Nothing was changed."
    }

    /** Undoes a to-do or reminder, by its audit id. */
    fun undo(turn: Turn, auditId: Long) {
        launch { turn.undone = graph.agent.undo(auditId) }
    }

    /**
     * Records the user's thumbs up or down on an answer; tapping the same one again clears it. After a thumbs-down
     * the stored facts the answer relied on are listed on the turn.
     *
     * @param verdict "up" or "down".
     */
    fun feedback(turn: Turn, verdict: String) {
        val next = if (turn.feedback == verdict) null else verdict
        turn.feedback = next
        if (next != "down") turn.factsUsed = null
        val told = (turn.outcome as? AskOutcome.Answer)?.traceId
        launch {
            if (told != null) {
                // A reply of memory's own agent (something the user told Nodel): its trace, and the facts it relied on.
                val used = runCatching { graph.memoryAgent.feedback(told, next) }.onFailure { Log.w(TAG, "feedback failed", it) }.getOrNull()
                if (next == "down" && turn.feedback == "down") turn.factsUsed = used.orEmpty()
                return@launch
            }
            // Any other answer: a trace of its own, written on the first verdict and changed after (memory/AnswerMemory).
            val id = turn.answerTrace
            if (id != null) graph.answers.change(id, next)
            else if (next != null) answerText(turn)?.let { a -> turn.answerTrace = graph.answers.record(turn.question, a, turn.by ?: "notes", chunksOf(turn), next) }
        }
    }

    /**
     * Whether [turn] is an answer the user can give a verdict on: a reply of memory's own agent, or an answer from the notes,
     * a graph agent or the general model; not a phone command, a saved note or a to-do.
     */
    fun rateable(turn: Turn): Boolean {
        if (turn.busy || turn.tour || AnswerVerdicts.social(turn.question)) return false
        if ((turn.outcome as? AskOutcome.Answer)?.traceId != null) return true
        val by = turn.by
        // A turn from a save made before steps were named: only a notes answer can be told apart.
        if (by == null) return turn.outcome is AskOutcome.Answer || turn.outcome is AskOutcome.NotFound
        return by !in AnswerVerdicts.NOT_ANSWERS && answerText(turn) != null
    }

    // The answer as one text, as the saved chat and voice mode say it; null when the turn isn't an answer.
    private fun answerText(turn: Turn): String? {
        (turn.general?.reply as? app.nodel.agent.general.GeneralAgent.Reply.Text)?.let { return it.text }
        return when (val o = turn.outcome) {
            is AskOutcome.Answer -> listOfNotNull(turn.pastReply, o.text).joinToString(" ")
            is AskOutcome.NotFound -> turn.pastReply ?: NOT_FOUND_REPLY
            else -> turn.pastReply
        }?.takeIf { it.isNotBlank() }
    }

    // The note pieces a notes answer was written from (its cited sources); empty for any other answer.
    private fun chunksOf(turn: Turn): Set<Long> = (turn.outcome as? AskOutcome.Answer)?.let { a ->
        a.citations.filter { it.n in a.cited }.map { it.result.ref.id }.toSet()
    }.orEmpty()

    /**
     * What Nodel does with the user's earlier verdict on a question like this one, once it has answered: an answer they
     * said was wrong isn't given again as it was (the notes are asked again, leaving out the pieces and the words it came
     * from), and an answer they confirmed says so. Phone commands, saves and to-dos are left alone.
     */
    private suspend fun revisit(turn: Turn, past: AnswerVerdicts.Past?, pin: Focus?) {
        val by = turn.by ?: return
        if (past == null || by in AnswerVerdicts.NOT_ANSWERS) return
        val now = answerText(turn) ?: return
        val same = AnswerVerdicts.same(now, past.answer) || (by == past.by && past.chunks.isNotEmpty() && past.chunks == chunksOf(turn))
        Log.i(ROUTER, "\"${turn.question}\" is like \"${past.question}\", answered ${past.verdict} before (${if (same) "same" else "a different"} answer now)")
        if (past.verdict == "up" || !same) { turn.verdictNote = AnswerVerdicts.note(past, same); return }
        turn.status = "Looking again: you said my earlier answer to this was wrong"
        val again = try {
            graph.ask.ask(turn.question, history = history(turn), focus = pin, avoid = past.chunks + chunksOf(turn), avoidText = past.answer)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "looking again failed", e); null }
        val better = (again as? AskOutcome.Answer)?.takeIf { !AnswerVerdicts.same(it.text, past.answer) && !AnswerVerdicts.same(it.text, now) }
        if (better == null) { turn.verdictNote = AnswerVerdicts.note(past, sameAnswer = true); return }
        // The new answer replaces the one the user said was wrong.
        turn.pastReply = null; turn.pastFoot = null; turn.general = null; turn.screen = null; turn.nearby = null
        turn.outcome = better
        turn.by = "notes"
        turn.verdictNote = AnswerVerdicts.note(past, sameAnswer = false, lookedAgain = true)
    }

    // ------------------------------------------------------------------ the conversation

    /** Pins a note: questions are answered from it first, and a marker shows where that started. */
    fun pin(f: Focus) {
        focus = f
        turns += Turn("").apply { busy = false; marker = "Asking about this note: " + f.label }
    }

    /** Stops answering from the pinned note. */
    fun unpin() {
        focus = null
    }

    /**
     * Clears the conversation, here and on the phone.
     *
     * @return The turns removed, so they can be brought back with [restore]; null if a turn is still busy.
     */
    fun clear(): List<Turn>? {
        if (busy) return null
        val past = turns.toList()
        ConversationStore.clear(graph.context)
        // A new conversation for memory too: the cleared turns stay in memory (and what was learned from them), but the
        // agent no longer reads them as what was just said.
        val session = app.nodel.memory.MemoryPrefs.newChatSession(graph.context)
        Log.i(TAG, "chat cleared: memory session is now $session")
        focus = null
        return past
    }

    /** Brings back turns removed by [clear]. */
    fun restore(past: List<Turn>) {
        turns.addAll(0, past)
    }

    // The conversation is app-wide, so its work runs on the app's scope: a question asked just before the user leaves
    // still gets its answer, and a half-done save or to-do is not cancelled with the screen.
    private fun launch(block: suspend CoroutineScope.() -> Unit) = graph.scope.launch(Dispatchers.Main, block = block)

    // The same, for work that fills in [turn]: the turn stops being busy however the work ends, so the next message
    // is never refused.
    private fun launch(turn: Turn, block: suspend CoroutineScope.() -> Unit) = launch {
        try {
            block()
        } finally {
            if (!turn.restored && turn.took == null) turn.took = System.currentTimeMillis() - turn.at
            turn.busy = false
        }
    }

    private fun show(d: DeviceTurn, u: Understanding) {
        d.understanding = u
        // Harmless, reversible, read-only steps (T0) run at once; T1 waits for a tap; T2 opens the app on a tap.
        runsAtOnce(u)?.let { runDevice(d, it, fallback = false) }
    }

    // "Share that", "copy that": the text is Nodel's last answer before this turn.
    private fun withLastAnswer(u: Understanding, turn: Turn): Understanding {
        val plan = (u as? Understanding.Ready)?.plan?.takeIf { it.text["text"] == DeviceValidator.LAST } ?: return u
        val last = history(turn).lastOrNull()?.second?.replace(Regex("\\s?\\[\\d+]"), "")?.trim() ?: return u
        return Understanding.Ready(plan.copy(text = plan.text + ("text" to last), detail = "“${last.take(80)}${if (last.length > 80) "…" else ""}”"))
    }

    private fun runsAtOnce(u: Understanding?): DevicePlan? =
        (u as? Understanding.Ready)?.plan?.takeIf { it.tier == Tier.T0 && !it.asReminder }

    private suspend fun runNow(d: DeviceTurn, plan: DevicePlan, fallback: Boolean) {
        d.working = true
        val (result, audit) = runCatching { graph.device.run(plan, fallback) }.getOrElse {
            Log.w(TAG, "device action failed", it)
            DeviceResult.Failed("I couldn't do that just now. Try again in a moment.") to null
        }
        d.working = false
        d.result = result
        d.auditId = audit
        if (result is DeviceResult.Done || result is DeviceResult.Opened) turns.firstOrNull { it.device === d }?.let(::briefDone)
        if (result is DeviceResult.OpenCamera) events.send(ChatEvent.OpenCamera)
    }

    // A Home suggestion acted on here is done once the user confirms it (not when they tapped it on Home).
    private fun briefDone(turn: Turn) {
        turn.briefKey?.let { Brief(graph, graph.context).mark(it, "done") }
        turn.briefKey = null
    }

    private companion object {
        /** How long after an answer "That's wrong" or "That's right" is taken as the verdict on it. */
        const val VERDICT_MS = 10 * 60_000L
        const val TAG = "Nodel"
        const val ROUTER = "NodelRouter"
        const val NEARBY_FOOT = "From your map (© OpenStreetMap contributors) and where you are, read on this phone. Nothing was sent."
        val CALENDAR_READS = setOf(DeviceTool.READ_CALENDAR, DeviceTool.FREE_TIME)
        val DAY_MONTH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)
        val REMINDER_AT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM 'at' HH:mm", Locale.UK)
    }
}

/**
 * Whether memory learns from a chat turn whose message is [message]: only when it tells Nodel something ("Priya's
 * birthday is 3 May", "I hate coriander"), never a question or a request, whose assumptions aren't facts.
 */
internal fun learnsFrom(message: String): Boolean = app.nodel.agent.RouterRules.tells(message)
