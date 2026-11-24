package app.brain2.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.brain2.AppGraph
import app.brain2.agent.Agent
import app.brain2.agent.AgentOutcome
import app.brain2.agent.Tool
import app.brain2.ai.Source
import app.brain2.retrieval.AskOutcome
import app.brain2.retrieval.Citation
import app.brain2.retrieval.Fusion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One exchange in the conversation. Brain2's side fills in as the work finishes. */
class Turn(val question: String, val at: Long = System.currentTimeMillis()) {
    var busy by mutableStateOf(true)
    var status by mutableStateOf("Searching your notes on this phone")
    var outcome by mutableStateOf<AskOutcome?>(null)
    var screen by mutableStateOf<app.brain2.genui.GenUiEngine.Screen?>(null)
    var agent by mutableStateOf<AgentOutcome?>(null)
    var auditId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    var done by mutableStateOf<String?>(null)
    /** Set when the router sent this turn to the device agent or the general agent. */
    var device by mutableStateOf<DeviceTurn?>(null)
    var general by mutableStateOf<GeneralTurn?>(null)
}

/** The conversation lives for the app's lifetime, so switching tabs never loses it. */
object Conversation { val turns = mutableStateListOf<Turn>() }

/**
 * The assistant: a conversation with Brain2 (the mascot). Your questions on the right in ink bubbles; Brain2's answers
 * on the left as white cards: a screen designed for the question, a cited reply, and the notes it looked at.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(graph: AppGraph, initial: String? = null, onBack: () -> Unit, onOpenNote: (Long) -> Unit, onOpenActions: () -> Unit = {},
              onShowGraph: (Set<Long>) -> Unit = {}, onCapture: () -> Unit = {}, onSpeak: () -> Unit = {}) {
    val t = LocalTokens.current
    val turns = Conversation.turns
    var draft by remember { mutableStateOf("") }
    var trace by remember { mutableStateOf<Pair<Turn, Citation>?>(null) }
    var starters by remember { mutableStateOf(emptyList<String>()) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val ctx = LocalContext.current
    val list = rememberLazyListState()
    var voiceError by remember { mutableStateOf<String?>(null) }
    lateinit var sendVoice: (String) -> Unit
    val voice = remember { VoiceInput(ctx, onPartial = { draft = it }, onFinal = { sendVoice(it) }, onError = { voiceError = it }) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { voice.release() } }

    LaunchedEffect(Unit) {
        val people = graph.db.retrieval().recentPeople(2)
        starters = people.map { "Who is $it?" } + listOf("What do I need to do this week?", "What did I spend money on recently?",
            "Plan dinner with ${people.firstOrNull() ?: "a friend"} next Friday")
    }

    // ---- device agent: run a plan, ask for permissions just in time, undo
    var pendingPermission by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        pendingPermission?.invoke(res.values.all { it }); pendingPermission = null
    }
    fun runDevice(d: DeviceTurn, plan: app.brain2.agent.device.DevicePlan, fallback: Boolean) {
        graph.scope.launch(Dispatchers.Main) {
            d.working = true
            val (r, audit) = runCatching { graph.device.run(plan, fallback) }
                .getOrElse { app.brain2.agent.device.DeviceResult.Failed("Couldn't do that: ${it.message}") to null }
            d.working = false; d.result = r; d.auditId = audit
            if (r is app.brain2.agent.device.DeviceResult.OpenCamera) onCapture()
        }
    }
    fun allowAndRun(d: DeviceTurn, plan: app.brain2.agent.device.DevicePlan, perms: List<String>) {
        pendingPermission = { granted ->
            if (granted || plan.tool !in setOf(app.brain2.agent.device.DeviceTool.READ_CALENDAR, app.brain2.agent.device.DeviceTool.FREE_TIME)) runDevice(d, plan, fallback = !granted)
            else d.result = app.brain2.agent.device.DeviceResult.Failed("Brain2 can't read your calendar without calendar access.")
        }
        permissions.launch(perms.toTypedArray())
    }
    fun showDevice(d: DeviceTurn, u: app.brain2.agent.device.Understanding) {
        d.understanding = u
        // T0 (harmless, reversible, read-only) runs at once; T1 waits for a tap; T2 opens the app on a tap.
        if (u is app.brain2.agent.device.Understanding.Ready && u.plan.tier == app.brain2.agent.device.Tier.T0 && !u.plan.asReminder) runDevice(d, u.plan, false)
    }
    /** "Add to calendar" on a found document: the device agent's calendar event, filled in from the document (one tap). */
    fun addToCalendar(d: app.brain2.retrieval.FoundDoc) {
        val at = d.appointmentAt ?: return
        val title = listOfNotNull(d.appointmentWhat, d.merchant?.let { "at $it" }).joinToString(" ").ifBlank { d.title }
        val turn = Turn("Add “$title” to my calendar"); turn.busy = false; turns += turn
        val dt = DeviceTurn(turn.question); turn.device = dt
        showDevice(dt, app.brain2.agent.device.DeviceValidator.validate(app.brain2.agent.device.DeviceCall(app.brain2.agent.device.DeviceTool.CREATE_EVENT,
            mapOf("title" to title, "datetime" to at.toString()), app.brain2.agent.device.Engine.RULES)))
    }
    fun history(before: Turn) = turns.takeWhile { it !== before }.takeLast(2).mapNotNull { tr ->
        ((tr.general?.reply as? app.brain2.agent.GeneralAgent.Reply.Text)?.text ?: (tr.outcome as? AskOutcome.Answer)?.text)?.let { tr.question to it }
    }

    fun ask(q: String, force: app.brain2.agent.Intent? = null) {
        val question = q.trim()
        if (question.isBlank() || turns.lastOrNull()?.busy == true) return
        // A short reply to the device agent's question finishes that request ("Set an alarm" → "What time?" → "6:30").
        val waiting = turns.lastOrNull()?.device?.takeIf { it.understanding is app.brain2.agent.device.Understanding.Clarify && it.result == null }
        var forced = force
        if (forced == null && waiting != null && question.split(Regex("\\s+")).size <= 8 && !question.endsWith("?") &&
            app.brain2.agent.device.DeviceRules.parse(question) == null && !Agent.looksLikeAction(question)) {
            forced = app.brain2.agent.Intent.DEVICE
        }
        val request = if (forced == app.brain2.agent.Intent.DEVICE && waiting != null && force == null) "${waiting.request} $question" else question
        val turn = Turn(question); turns += turn; draft = ""
        val genui = app.brain2.genui.GenUiEngine(graph)
        graph.scope.launch(Dispatchers.Main) { app.brain2.trace.Tracing.span("turn", input = mapOf("question" to question, "forced" to forced, "request" to request)) { span ->
            val traced = app.brain2.trace.Tracing.context()   // so the screens launched below nest under this turn
            turn.status = "Working out what you need, on this phone"
            val route = forced?.let { app.brain2.agent.Router.Decision(it, "user") } ?: graph.router.route(question)
            android.util.Log.i("Brain2Router", "\"$question\" → ${route.intent} (${route.by})")
            span.output("intent" to route.intent, "by" to route.by)
            when (route.intent) {
                app.brain2.agent.Intent.DEVICE -> {
                    turn.status = "Understanding the request on this phone"
                    val d = DeviceTurn(request); turn.device = d
                    showDevice(d, graph.device.understand(request))
                    turn.busy = false; return@span
                }
                app.brain2.agent.Intent.GENERAL -> {
                    turn.status = "Thinking on this phone"
                    val g = GeneralTurn(question); turn.general = g
                    g.reply = graph.general.answer(question, history(turn))
                    turn.busy = false; return@span
                }
                else -> {}
            }
            if (route.intent == app.brain2.agent.Intent.BRAIN2_ACTION) {
                turn.status = "Understanding the request on this phone"
                val a = try { graph.agent.plan(question) } catch (e: Exception) { AgentOutcome.Failed(e.message ?: "error") }
                if (a is AgentOutcome.Navigate && a.tool == Tool.LIST_ACTIONS) { turn.busy = false; onOpenActions(); return@span }
                val p = a as? AgentOutcome.Preview
                turn.status = "Designing the form"
                val s = runCatching { genui.screen(app.brain2.retrieval.Query(question, entities = listOfNotNull(p?.args?.personName)), p) }.getOrNull()
                if (s != null && s.hasForm) { turn.screen = s; turn.busy = false; return@span }
                if (a !is AgentOutcome.Navigate) { turn.agent = a; turn.busy = false; return@span }
            }
            turn.outcome = try {
                graph.ask.ask(question, onParsed = { pq ->
                    turn.status = "Designing the answer"
                    // Progressive: the on-device screen at once; the cloud-written one replaces it when it arrives.
                    graph.scope.launch(Dispatchers.Main + traced) { runCatching { app.brain2.trace.Tracing.span("genui", input = mapOf("cloud" to false)) { genui.screen(pq, useCloud = false) } }.getOrNull()?.let { if (turn.screen == null) turn.screen = it } }
                    graph.scope.launch(Dispatchers.Main + traced) { runCatching { app.brain2.trace.Tracing.span("genui", input = mapOf("cloud" to true)) { genui.screen(pq) } }.getOrNull()?.takeIf { it.source == "cloud" }?.let { turn.screen = it } }
                })
            } catch (e: Exception) { AskOutcome.Failed(e.message ?: "error", emptyList(), emptyMap()) }
            turn.busy = false
        } }
    }
    sendVoice = { text -> ask(text) }
    LaunchedEffect(voiceError) { voiceError?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_SHORT).show(); voiceError = null } }
    LaunchedEffect(initial) { if (!initial.isNullOrBlank() && turns.lastOrNull()?.question != initial) ask(initial) }
    // Each turn is several list items (day header, question, answer): scroll to the last item, not to the turn's number.
    LaunchedEffect(turns.size) { if (turns.isNotEmpty()) { kotlinx.coroutines.delay(50); list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) } }

    Box(Modifier.fillMaxSize().background(t.canvas)) {
    // A soft pastel glow behind the conversation.
    Box(Modifier.fillMaxWidth().height(420.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(
        listOf(androidx.compose.ui.graphics.Color(0xFFE8E4FF), androidx.compose.ui.graphics.Color(0xFFFDE8F1), t.canvas))))
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding()) {
        val busy = turns.lastOrNull()?.takeIf { it.busy }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(50)).background(t.card).padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(t.fill), contentAlignment = Alignment.Center) { Mascot(34.dp, glow = false, thinking = busy != null) }
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Brain2", style = MaterialTheme.typography.titleSmall)
                    Text(busy?.status ?: "Private, on this phone", style = MaterialTheme.typography.labelSmall, color = if (busy != null) t.link else t.muted, maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            RoundButton(Icons.Outlined.Refresh, "New conversation") { if (turns.lastOrNull()?.busy != true) turns.clear() }
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            if (turns.isEmpty()) item { Welcome(starters) { ask(it) } }
            var day: String? = null
            turns.forEach { turn ->
                val d = Instant.ofEpochMilli(turn.at).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                if (d != day) { day = d; item { Text(dayLabel(d), style = MaterialTheme.typography.bodySmall, color = t.faint,
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
                item(key = "q-${turn.at}") { Mine(turn) }
                item(key = "a-${turn.at}") {
                    turn.device?.let { d ->
                        Box(Modifier.padding(top = 8.dp)) {
                            DeviceCard(d, graph.device.canUseCloud,
                                onRun = { p, fb -> runDevice(d, p, fb) }, onAllow = { p, perms -> allowAndRun(d, p, perms) },
                                onUndo = { id -> graph.scope.launch(Dispatchers.Main) { d.undone = graph.agent.undo(id) } },
                                onCloud = { graph.scope.launch(Dispatchers.Main) { d.understanding = null; turn.busy = true; turn.status = "Asking the cloud model, names hidden"
                                    showDevice(d, graph.device.understandInCloud(d.request)); turn.busy = false } },
                                onSearchNotes = { ask(turn.question, app.brain2.agent.Intent.MEMORY) },
                                onOpenClock = { runCatching { ctx.startActivity(android.content.Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) } })
                        }
                    }
                    turn.general?.let { g ->
                        Box(Modifier.padding(top = 8.dp)) {
                            GeneralCard(g, graph.device.canUseCloud,
                                onCloud = { graph.scope.launch(Dispatchers.Main) { g.cloudBusy = true; g.cloud = graph.general.answerInCloud(g.message, history(turn)); g.cloudBusy = false } },
                                onSearchNotes = { ask(turn.question, app.brain2.agent.Intent.MEMORY) })
                        }
                    }
                    Brain2Side(graph, turn, onCite = { c -> trace = turn to c }, onOpenNote = onOpenNote, onOpenActions = onOpenActions,
                        onAsk = { ask(it) }, notif = { notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        onCalendar = { d -> addToCalendar(d) })
                }
            }
        }

        // The composer: a white card, your words on top, tools and an ink send button below.
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth().softCard(t).padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 10.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(min = 28.dp)) {
                if (draft.isEmpty()) Text(if (voice.listening) "Listening…" else "Ask or tell Brain2 anything…", style = MaterialTheme.typography.bodyLarge,
                    color = if (voice.listening) t.link else t.faint)
                BasicTextField(draft, { draft = it }, Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text),
                    cursorBrush = SolidColor(t.link), maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { ask(draft) }))
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolDisc(Icons.Outlined.PhotoCamera, "Add a photo") { onCapture() }
                Spacer(Modifier.width(8.dp))
                // The mic talks to Brain2 (on-device speech recognition); "Speak a note" on Home records a voice note.
                Box(Modifier.size(40.dp).clip(CircleShape).background(if (voice.listening) t.link else t.fill)
                    .clickable(onClickLabel = if (voice.listening) "Stop listening" else "Speak to Brain2") {
                        when {
                            voice.listening -> voice.stop()
                            ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> voice.start()
                            else -> { pendingPermission = { ok -> if (ok) voice.start() }; permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
                        }
                    }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Mic, null, tint = if (voice.listening) t.inkLabel else t.text, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.weight(1f))
                val can = draft.isNotBlank() && turns.lastOrNull()?.busy != true
                Box(Modifier.size(44.dp).clip(CircleShape).background(if (can) t.ink else t.fill).clickable(enabled = can) { ask(draft) },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.ArrowUpward, "Send", tint = if (can) t.inkLabel else t.faint, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
    }

    trace?.let { (turn, c) ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        ModalBottomSheet(onDismissRequest = { trace = null }, containerColor = t.card) {
            TraceSheet(c, onShowGraph = {
                val o = turn.outcome
                val factIds = (o?.citations ?: listOf(c)).filter { o !is AskOutcome.Answer || it.n in o.cited }.mapNotNull { it.result.fact?.id }
                scope.launch { trace = null; onShowGraph(graph.db.retrieval().entitiesForFacts(factIds).map { it.entityId }.toSet()) }
            }) { trace = null; onOpenNote(c.result.noteId) }
        }
    }
}

@Composable
private fun Welcome(starters: List<String>, onPick: (String) -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Mascot(170.dp, Modifier.align(Alignment.CenterHorizontally))
        Text("Hi there,", style = MaterialTheme.typography.titleMedium, color = t.muted, modifier = Modifier.padding(top = 4.dp))
        Text(androidx.compose.ui.text.buildAnnotatedString {
            append("What should we ")
            withStyle(SpanStyle(color = t.faint)) { append("remember ") }
            append("today?")
        }, style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 2.dp, bottom = 18.dp))
        starters.forEachIndexed { i, s ->
            Row(Modifier.padding(start = if (i % 2 == 1) 36.dp else 0.dp, bottom = 10.dp).softCard(t).clickable { onPick(s) }
                .padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val (ic, tn) = when {
                    s.startsWith("Who") -> Icons.Outlined.Person to t.violet
                    "spend" in s || "money" in s -> Icons.Outlined.Payments to t.mint
                    s.startsWith("Plan") || "week" in s -> Icons.Outlined.CalendarMonth to t.amber
                    else -> Icons.Outlined.TaskAlt to t.link
                }
                IconDisc(ic, tn, 36.dp); Spacer(Modifier.width(10.dp))
                Text(s, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)

@Composable
private fun Mine(turn: Turn) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.End) {
        Text(turn.question, style = MaterialTheme.typography.bodyLarge, color = t.inkLabel, modifier = Modifier.widthIn(max = 300.dp)
            .clip(RoundedCornerShape(24.dp)).background(t.mine).padding(horizontal = 18.dp, vertical = 12.dp))
        Text(Instant.ofEpochMilli(turn.at).atZone(ZoneId.systemDefault()).format(TIME).lowercase(), style = MaterialTheme.typography.labelSmall,
            color = t.faint, modifier = Modifier.padding(top = 3.dp, end = 8.dp))
    }
}

/** Brain2's side of a turn: what it's doing, the screen it designed, its cited reply, and what it looked at. */
@Composable
private fun Brain2Side(graph: AppGraph, turn: Turn, onCite: (Citation) -> Unit, onOpenNote: (Long) -> Unit, onOpenActions: () -> Unit,
                     onAsk: (String) -> Unit, notif: () -> Unit, onCalendar: (app.brain2.retrieval.FoundDoc) -> Unit = {}) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        turn.agent?.let { a -> ActionCard(a, turn.auditId, turn.undone,
            onConfirm = { p -> scope.launch {
                if (p.args.dueAt != null && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) notif()
                turn.auditId = graph.agent.execute(p)
            } },
            onCancel = { turn.agent = null; turn.done = "Cancelled. Nothing was changed." },
            onUndo = { id -> scope.launch { turn.undone = graph.agent.undo(id) } }, onOpenActions = onOpenActions) }

        turn.screen?.let { sc ->
            androidx.compose.runtime.key(sc.messages) {
                app.brain2.ui.a2ui.Brain2SurfaceHost(sc.messages, onEvent = { e ->
                    val c = e.context
                    when (e.type) {
                        "submit" -> scope.launch { turn.done = runCatching { submitForm(graph, c, ctx, notif) }.getOrElse { "Couldn't do that: ${it.message}" } }
                        "prepare" -> scope.launch { (c["entityId"] as? Number)?.toLong()?.let { graph.db.memory().entity(it) }?.let { onAsk("Prepare me for ${it.canonicalName}") } }
                        "remind" -> (c["text"] as? String)?.let { onAsk("Remind me to ${it.trimEnd('.')}") }
                        "open_note" -> (c["noteId"] as? Number)?.toLong()?.let(onOpenNote)
                        "open_entity" -> scope.launch { (c["entityId"] as? Number)?.toLong()?.let { graph.db.memory().entity(it) }?.let { onAsk("Who is ${it.canonicalName}?") } }
                    }
                })
            }
        }

        turn.outcome?.takeUnless { it is AskOutcome.NotFound && turn.screen != null }?.let { o -> Reply(o, onCite) }
        (turn.outcome as? AskOutcome.Documents)?.docs?.forEach { d ->
            DocResultCard(d, onOpen = { onOpenNote(d.noteId) }, onAddToCalendar = { onCalendar(d) })
        }
        if (turn.busy) Dots()
        turn.done?.let { d ->
            Text(d, style = MaterialTheme.typography.bodyLarge, color = t.ok,
                modifier = Modifier.clip(RoundedCornerShape(22.dp)).background(t.ok.copy(alpha = 0.08f)).padding(horizontal = 16.dp, vertical = 10.dp))
        }

        // What it looked at: the cited notes, as links .
        val o = turn.outcome
        if (o != null && o.citations.isNotEmpty() && o !is AskOutcome.NotFound) {
            val shown = (if (o is AskOutcome.Answer && o.cited.isNotEmpty()) o.citations.filter { it.n in o.cited } else o.citations.take(4)).take(5)
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Search, null, tint = t.muted, modifier = Modifier.size(15.dp).padding(top = 1.dp)); Spacer(Modifier.width(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Looked at", style = MaterialTheme.typography.bodySmall, color = t.muted)
                    shown.forEach { c ->
                        Text("[${c.n}] ${c.result.date?.toString()?.let(::dayLabel) ?: "note"}", style = MaterialTheme.typography.bodySmall, color = t.link,
                            modifier = Modifier.clickable { if (o is AskOutcome.Found) onOpenNote(c.result.noteId) else onCite(c) })
                    }
                }
            }
            if (o is AskOutcome.Found) shown.forEach { c -> NotePhoto(graph, c.result.noteId) }
        }
        val meta = buildList {
            turn.screen?.let { add(if (it.source == "cloud") "Screen designed in the cloud from the shape of your data" else "Screen built on this phone") }
            (o as? AskOutcome.Answer)?.let { add(if (it.source == Source.IN_CLOUD) "Answered in the cloud with names hidden" else "Answered on this phone") }
        }
        if (meta.isNotEmpty() && !turn.busy) Text(meta.joinToString(". ") + ".", style = MaterialTheme.typography.labelSmall, color = t.faint,
            modifier = Modifier.padding(horizontal = 12.dp))
    }
}

/** Brain2's reply bubble; [n] citations are tappable. */
@Composable
private fun Reply(o: AskOutcome, onCite: (Citation) -> Unit) {
    val t = LocalTokens.current
    val (text, bad) = when (o) {
        is AskOutcome.Answer -> o.text to false
        is AskOutcome.NotFound -> "I couldn't find that in your notes. I only answer from what you've written or said." to false
        is AskOutcome.Blocked -> "I stopped this to protect your privacy: ${o.reasons.joinToString("; ")}." to true
        is AskOutcome.Failed -> "I couldn't answer just now (${o.message}). The notes I found are below." to true
        is AskOutcome.Found -> "Here's what I found on this phone, best match first." to false
        is AskOutcome.Documents -> {
            val about = o.query.about.takeIf { it.isNotEmpty() }?.joinToString(" ") { "“$it”" }?.let { " that mentions $it" } ?: ""
            if (o.docs.isEmpty()) "I couldn't find a ${o.query.label}$about on this phone." to false
            else (if (o.docs.size == 1) "Here's the ${o.query.label}$about." else "Here's what I found, best match first.") to false
        }
    }
    val link = TextLinkStyles(SpanStyle(color = t.link, fontWeight = FontWeight.SemiBold))
    val annotated = buildAnnotatedString {
        var last = 0
        Regex("\\[(\\d{1,2})]").findAll(text).forEach { m ->
            append(text.substring(last, m.range.first))
            val n = m.groupValues[1].toInt()
            val c = o.citations.firstOrNull { it.n == n }
            if (c != null) withLink(LinkAnnotation.Clickable("cite-$n", link) { onCite(c) }) { append(m.value) } else append(m.value)
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
    Row(verticalAlignment = Alignment.Top) {
    Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
    Spacer(Modifier.width(8.dp))
    Column(Modifier.widthIn(max = 330.dp).softCard(t).let { if (bad) it.background(t.dangerBg) else it }
        .padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(annotated, style = MaterialTheme.typography.bodyLarge, color = if (bad) t.danger else t.text)
        if (o is AskOutcome.Answer && o.unverified.isNotEmpty())
            Text("I couldn't check ${o.unverified.joinToString()} against the notes I cited. Look at the sources.", style = MaterialTheme.typography.bodySmall, color = t.danger)
    }
    }
}

/** Typing dots; still when the system asks for reduced motion. */
@Composable
private fun Dots() {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    // Respect "Remove animations": the dots stay still when the system animation scale is off.
    val reduce = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val tr = rememberInfiniteTransition(label = "dots")
    Row(Modifier.padding(start = 38.dp).softCard(t).padding(horizontal = 18.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { i ->
            val y by tr.animateFloat(0f, -5f, infiniteRepeatable(tween(650, delayMillis = i * 160), RepeatMode.Reverse), label = "d$i")
            Box(Modifier.offset(y = if (reduce) 0.dp else y.dp).size(7.dp).clip(CircleShape).background(t.faint))
        }
    }
}

@Composable
private fun TraceSheet(c: Citation, onShowGraph: () -> Unit, onOpenNote: () -> Unit) {
    val t = LocalTokens.current
    val r = c.result
    val f = r.fact
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Source [${c.n}]", style = MaterialTheme.typography.headlineSmall)
        Text(listOfNotNull(r.date?.toString()?.let(::dayLabel), f?.type?.lowercase()).joinToString(", ").replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.bodySmall, color = t.muted)
        HighlightedWords(f?.quote ?: r.chunk?.text?.take(400).orEmpty(), listOf(0..(f?.quote ?: r.chunk?.text?.take(400).orEmpty()).length),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.fill).padding(16.dp))
        if (r.trace.entityPath.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Hub, null, Modifier.size(16.dp), tint = t.muted); Spacer(Modifier.width(8.dp))
            Text(r.trace.entityPath.joinToString(" → "), style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Text("Why it was found", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            r.trace.ranks.forEach { (sig, rank) ->
                val label = when (sig) {
                    Fusion.VECTOR -> "Similar meaning (#$rank)"
                    Fusion.LEXICAL -> "Same words (#$rank)"
                    Fusion.GRAPH -> if ((r.trace.graphDepth ?: 0) == 0) "Linked in your memory" else "Linked through ${r.trace.graphDepth} steps"
                    else -> "$sig (#$rank)"
                }
                Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill)
                    .padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Open the note", solid = true, modifier = Modifier.weight(1f), onClick = onOpenNote)
            Pill("Show on the graph", solid = false, modifier = Modifier.weight(1f), onClick = onShowGraph)
        }
    }
}

@Composable
private fun ToolDisc(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.size(40.dp).clip(CircleShape).background(t.fill).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = t.text, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Pill(label: String, solid: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(50)).background(if (solid) t.ink else t.fill).clickable(onClick = onClick)
        .padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (solid) t.inkLabel else t.text)
    }
}

/** An action Brain2 will take: exactly what changes, then Confirm / Cancel; after it runs, Undo. */
@Composable
private fun ActionCard(a: AgentOutcome, doneAuditId: Long?, undone: Boolean, onConfirm: (AgentOutcome.Preview) -> Unit,
                       onCancel: () -> Unit, onUndo: (Long) -> Unit, onOpenActions: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(t.theirs).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (a) {
            is AgentOutcome.Preview -> {
                Text(if (doneAuditId == null) "Check this before I do it" else if (undone) "Undone" else "Done", style = MaterialTheme.typography.bodySmall, color = t.muted)
                Text(a.summary, style = MaterialTheme.typography.titleMedium)
                a.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = t.muted) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        doneAuditId == null -> { Pill("Confirm", true, Modifier.weight(1f)) { onConfirm(a) }; Pill("Cancel", false, Modifier.weight(1f), onCancel) }
                        !undone -> { Pill("Undo", false, Modifier.weight(1f)) { onUndo(doneAuditId) }; Pill("See to-dos", false, Modifier.weight(1f), onOpenActions) }
                    }
                }
            }
            is AgentOutcome.Clarify -> Text(a.question, style = MaterialTheme.typography.bodyLarge)
            is AgentOutcome.Failed -> Text("I couldn't do that: ${a.reason}", style = MaterialTheme.typography.bodyLarge)
            is AgentOutcome.Navigate -> {}
        }
    }
}

/** Thumbnail for photo notes in search results (R13.5: "find the desk-lamp receipt" returns the photo). */
@Composable
private fun NotePhoto(graph: AppGraph, noteId: Long) {
    val note by androidx.compose.runtime.produceState<app.brain2.data.Note?>(null, noteId) { value = graph.db.notes().get(noteId) }
    val n = note ?: return
    if (n.kind == app.brain2.data.Note.Kind.PHOTO && n.mediaPath != null) PhotoView(n.mediaPath, maxHeight = 180.dp, maxSide = 640)
}

/** A GenUI form was submitted: validate on-device and act (the user already reviewed and confirmed the fields). */
private suspend fun submitForm(graph: AppGraph, f: Map<String, Any?>, ctx: android.content.Context, askNotif: () -> Unit): String {
    fun v(k: String) = f[k]?.toString()?.trim().orEmpty()
    val fmt = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.UK)
    return when (v("form")) {
        "reminder" -> {
            val at = java.time.LocalDateTime.parse(v("when"))
            require(v("text").isNotBlank()) { "empty reminder" }
            if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotif()
            graph.agent.execute(AgentOutcome.Preview(java.util.UUID.randomUUID().toString(), Tool.ADD_ACTION,
                app.brain2.agent.PlanArgs(text = v("text"), dueAt = at.toString()), "Remind me to ${v("text")}", null, "genui"))
            "Reminder set: ${v("text")}, ${at.format(fmt)}."
        }
        "event" -> {
            val at = java.time.LocalDateTime.parse(v("when")).atZone(ZoneId.systemDefault())
            val i = android.content.Intent(android.content.Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                .putExtra(android.provider.CalendarContract.Events.TITLE, v("title"))
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, at.toInstant().toEpochMilli())
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, at.plusHours(1).toInstant().toEpochMilli())
                .putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, v("place"))
                .putExtra(android.provider.CalendarContract.Events.DESCRIPTION, if (v("with").isNotBlank()) "With ${v("with")}" else "")
            ctx.startActivity(i)
            "Opened in your calendar: ${v("title")}, ${at.toLocalDateTime().format(fmt)}."
        }
        "note" -> { graph.notes.addText(v("text"), java.time.LocalDate.now()); "Saved to your notes." }
        "expense" -> {
            val amt = v("amount").toDouble()
            graph.notes.addText("Spent £%.2f on %s.".format(amt, v("what")), java.time.LocalDate.parse(v("date")))
            "Logged £%.2f for %s.".format(amt, v("what"))
        }
        else -> error("unknown form")
    }
}
