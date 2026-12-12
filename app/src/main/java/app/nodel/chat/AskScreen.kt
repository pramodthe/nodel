package app.nodel.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nodel.AppGraph
import app.nodel.core.ui.IconDisc
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.pageWash
import app.nodel.core.ui.RoundButton
import app.nodel.core.ui.UndoBar
import app.nodel.core.ui.softCard
import app.nodel.core.ui.softShadow
import app.nodel.home.AttachButton
import app.nodel.live.VoiceScreen
import app.nodel.home.PhotoTaker
import app.nodel.home.rememberPhotoTaker
import app.nodel.notes.dayLabel
import app.nodel.retrieval.Citation
import java.time.Instant
import java.time.ZoneId

/**
 * The assistant: a conversation with Nodel. The user's messages on the right in ink bubbles; Nodel's answers at the full
 * width under its name, straight on the page. Voice mode replaces the screen while it is on ([VoiceScreen]). The conversation
 * itself lives in [ChatViewModel]; this screen lays it out and does what needs an Activity (permissions, the camera, the
 * microphone, other pages).
 *
 * @param initial A question to ask on opening, e.g. from the Home box; null for none.
 * @param attach Something added from elsewhere (a photo, a suggestion, a pinned note); [onConsumed] is called once taken.
 * @param listen Open voice mode (Home's microphone, the Quick Settings tile, the assist gesture). [type]: open the keyboard on opening.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(graph: AppGraph, initial: String? = null, onBack: () -> Unit, onOpenNote: (Long) -> Unit, onOpenActions: () -> Unit = {},
              onShowGraph: (Set<Long>) -> Unit = {}, onOpenHealth: () -> Unit = {}, onLedger: () -> Unit = {},
              attach: Attach? = null, listen: Boolean = false, type: Boolean = false, onConsumed: () -> Unit = {}, onOpenMap: () -> Unit = {}) {
    val chat = viewModel { ChatViewModel(graph) }
    val t = LocalTokens.current
    val ctx = LocalContext.current
    var liveSince by remember { mutableStateOf<Long?>(null) }
    val live = liveSince != null
    BackHandler(enabled = live) { liveSince = null }
    val turns = chat.turns
    var draft by remember { mutableStateOf("") }
    var cleared by remember { mutableStateOf<List<Turn>?>(null) }
    LaunchedEffect(cleared) { if (cleared != null) { kotlinx.coroutines.delay(7000); cleared = null } }
    var trace by remember { mutableStateOf<Citation?>(null) }
    val list = rememberLazyListState()
    val itemCount by remember { androidx.compose.runtime.derivedStateOf { list.layoutInfo.totalItemsCount } }
    fun send(text: String) { if (chat.ask(text)) draft = "" }

    // What needs the Activity: permissions, the camera, the microphone, other pages.
    var pendingPermission by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        pendingPermission?.invoke(res.values.all { it }); pendingPermission = null
    }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val photos = rememberPhotoTaker(onPhoto = { chat.askPhoto(it) }, onFile = { u, m -> chat.askDoc(u, m) })
    var voiceError by remember { mutableStateOf<String?>(null) }
    val voice = remember { VoiceInput(ctx, onFinal = { send(it) }, onError = { voiceError = it }) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { voice.release() } }
    fun listenNow() {
        when {
            voice.listening -> voice.stop()
            ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> voice.start()
            else -> { pendingPermission = { ok -> if (ok && liveSince == null) voice.start() }; permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
        }
    }
    fun allow(d: DeviceTurn, plan: app.nodel.agent.device.DevicePlan, perms: List<String>) {
        pendingPermission = { granted -> chat.afterPermission(d, plan, granted) }
        permissions.launch(perms.toTypedArray())
    }
    val openHealth by rememberUpdatedState(onOpenHealth)
    val openActions by rememberUpdatedState(onOpenActions)
    LaunchedEffect(chat) {
        chat.requests.collect { e ->
            when (e) {
                ChatEvent.OpenHealth -> openHealth()
                ChatEvent.OpenActions -> openActions()
                ChatEvent.OpenCamera -> photos.camera()
                ChatEvent.AskNotificationPermission -> notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Requests from other screens.
    LaunchedEffect(attach) {
        if (attach != null) liveSince = null
        when (val a = attach) {
            is Attach.Photo -> { onConsumed(); chat.askPhoto(java.io.File(a.path)) }
            is Attach.Doc -> { onConsumed(); chat.askDoc(a.uri, a.mime) }
            is Attach.Say -> { onConsumed(); chat.ask(a.text) }
            is Attach.Remind -> { onConsumed(); chat.remind(a.text, a.at, a.briefKey) }
            is Attach.Event -> { onConsumed(); chat.addEvent(a.title, a.at, a.briefKey) }
            is Attach.Device -> { onConsumed(); chat.fromDevice(a.said, a.tool, a.args) }
            // A new subject: marked in the conversation, which carries on (nothing earlier is lost).
            is Attach.About -> { onConsumed(); chat.pin(a.focus) }
            null -> {}
        }
    }
    // Home's microphone, the Quick Settings tile and the assist gesture: voice mode.
    LaunchedEffect(listen) {
        if (listen) { onConsumed(); voice.release(); liveSince = System.currentTimeMillis() }
    }
    val inputFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // Focus first, then mark it handled: clearing the request changes this effect's key and would cancel the delay.
    var typeAfterVoice by remember { mutableStateOf(false) }
    LaunchedEffect(type, live, typeAfterVoice) {
        if (type || typeAfterVoice) {
            if (live) liveSince = null else {
                kotlinx.coroutines.delay(250)
                runCatching { inputFocus.requestFocus(); keyboard?.show() }
                if (type) onConsumed()
                typeAfterVoice = false
            }
        }
    }
    LaunchedEffect(voiceError) { voiceError?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_SHORT).show(); voiceError = null } }
    LaunchedEffect(initial) { if (!initial.isNullOrBlank() && turns.lastOrNull()?.question != initial) chat.ask(initial) }
    // Each turn is several list items (day header, question, answer): scroll to the last item, not to the turn's number.
    LaunchedEffect(turns.size, live) { if (!live && turns.isNotEmpty()) { kotlinx.coroutines.delay(80); list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) } }
    // And again when the newest answer lands, so it isn't left below the fold.
    val last = turns.lastOrNull()
    LaunchedEffect(live, last, last?.busy, last?.agent != null, last?.screen != null, last?.saved != null, last?.factsUsed != null) {
        if (!live && last != null && !last.busy) { kotlinx.coroutines.delay(120); list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }
    }

    // Voice mode is a screen of its own (live/LiveScreen.VoiceScreen); what is said there lands in this conversation.
    if (live) {
        VoiceScreen(graph, chat, onEnd = { liveSince = null }, onKeyboard = { liveSince = null; typeAfterVoice = true })
        return
    }
    fun startVoice() {
        voice.release()
        focusManager.clearFocus()
        keyboard?.hide()
        liveSince = System.currentTimeMillis()
    }
    Box(Modifier.fillMaxSize().pageWash(t)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding()) {
            ChatHeader(status = last?.takeIf { it.busy }?.let { "Thinking" } ?: "On this phone", canClear = turns.isNotEmpty(),
                onBack = onBack, onClear = { chat.clear()?.let { cleared = it } })
            LazyColumn(Modifier.weight(1f).fillMaxWidth().fadeTopEdge(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) {
                if (turns.isEmpty()) item { Welcome(chat.starters) { send(it) } }
                var day: String? = null
                turns.forEach { turn ->
                    val d = Instant.ofEpochMilli(turn.at).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    if (d != day) { day = d; item { DayLabel(dayLabel(d)) } }
                    if (turn.marker != null) { item(key = "m-${turn.at}") { Marker(turn.marker!!) }; return@forEach }
                    item(key = "q-${turn.at}") { Mine(turn) }
                    item(key = "a-${turn.at}") {
                        TurnAnswer(chat, graph, turn, onCite = { c -> if (!turn.restored) trace = c else if (c.result.noteId > 0) onOpenNote(c.result.noteId) },
                            onOpenNote = onOpenNote, onOpenActions = onOpenActions, onOpenHealth = onOpenHealth, onLedger = onLedger, onAllow = ::allow,
                            onOpenMap = onOpenMap)
                    }
                }
            }
            // Just cleared: the whole conversation can come back for a few seconds.
            cleared?.let { past -> UndoBar("Conversation cleared", Modifier) { chat.restore(past); cleared = null } }
            chat.focus?.let { f -> PinnedNote(f.label, onClear = chat::unpin) }
            // What can be asked next about the last answer, so the follow-ups can be found.
            val chips = last?.takeIf { !it.busy }?.let { FollowChips.after(it.places, it.plansAsked) }.orEmpty()
            if (chips.isNotEmpty() && draft.isBlank()) Chips(chips) { send(it) }
            Composer(draft, onDraft = { draft = it }, hint = when { voice.listening -> "Listening…"; voice.writing -> "Writing down what you said…"; chat.focus != null -> "Ask about it…"; else -> "Ask Nodel anything…" },
                listening = voice.listening, canSend = draft.isNotBlank() && !chat.busy, photos = photos, inputFocus = inputFocus,
                onSend = { send(draft) }, onMic = ::listenNow, onVoice = ::startVoice)
        }
    }

    trace?.let { c ->
        ModalBottomSheet(onDismissRequest = { trace = null }, containerColor = t.card) {
            TraceSheet(c, onShowGraph = { trace = null; onShowGraph(emptySet()) }) { trace = null; onOpenNote(c.result.noteId) }
        }
    }
}

/** Ask's header: Back, Nodel's name with what it's doing, and a menu (Clear conversation): one button each side. */
@Composable
internal fun ChatHeader(status: String, canClear: Boolean, onBack: () -> Unit, onClear: () -> Unit) {
    val t = LocalTokens.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Back", onBack)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Nodel", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (status == "Thinking") t.link else t.ok)); Spacer(Modifier.width(6.dp))
                Text(status, style = MaterialTheme.typography.labelMedium, color = t.muted)
            }
        }
        Box {
            RoundButton(Icons.Outlined.MoreHoriz, "More") { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Clear conversation") }, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) }, enabled = canClear,
                    onClick = { menu = false; onClear() })
            }
        }
    }
}

/** The date over a day's turns. */
@Composable
private fun DayLabel(text: String) {
    val t = LocalTokens.current
    Box(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = t.muted,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(t.card).padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

/** Follow-up questions over the box, in a row that scrolls sideways; a tap asks one. */
@Composable
private fun Chips(questions: List<String>, onAsk: (String) -> Unit) {
    val t = LocalTokens.current
    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        items(questions.size) { i ->
            Text(questions[i], style = MaterialTheme.typography.labelLarge, color = t.text,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(t.card).border(1.dp, t.line, RoundedCornerShape(50))
                    .clickable(role = Role.Button) { onAsk(questions[i]) }.padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}

/** The note the conversation is pinned to, above the composer; one tap stops it. */
@Composable
private fun PinnedNote(label: String, onClear: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .background(Brush.linearGradient(listOf(t.violet.copy(alpha = 0.14f), t.link.copy(alpha = 0.10f)))).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Outlined.Notes, null, tint = t.violet, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("Asking about this note", style = MaterialTheme.typography.labelSmall, color = t.muted)
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onClear) { Icon(Icons.Outlined.Close, "Stop asking about this", tint = t.muted, modifier = Modifier.size(18.dp)) }
    }
}

/**
 * The box: one white row, as light as the page. A plus (photo or file), the words, the microphone (speech written into
 * the box, on the phone), and one ink button on the right: voice mode while the box is empty, Send once there are words.
 */
@Composable
internal fun Composer(draft: String, onDraft: (String) -> Unit, hint: String, listening: Boolean, canSend: Boolean, photos: PhotoTaker,
                     inputFocus: androidx.compose.ui.focus.FocusRequester, onSend: () -> Unit, onMic: () -> Unit, onVoice: () -> Unit) {
    val t = LocalTokens.current
    val shape = RoundedCornerShape(28.dp)
    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth()
        .softShadow(shape).clip(shape).background(t.card)
        .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        AttachButton(photos, size = 40.dp, icon = Icons.Outlined.Add)
        Box(Modifier.weight(1f).padding(horizontal = 8.dp).heightIn(min = 24.dp), contentAlignment = Alignment.CenterStart) {
            if (draft.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = if (listening) t.text else t.faint, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            BasicTextField(draft, onDraft, Modifier.fillMaxWidth().focusRequester(inputFocus), textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text),
                cursorBrush = SolidColor(t.text), maxLines = 5,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { onSend() }))
        }
        // The microphone writes speech into the box; voice mode (the ink button) is a conversation out loud.
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (listening) t.ink else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = if (listening) "Stop listening" else "Speak into the box", onClick = onMic), contentAlignment = Alignment.Center) {
            Icon(if (listening) Icons.Outlined.Stop else Icons.Outlined.Mic, null, tint = if (listening) t.inkLabel else t.muted, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(4.dp))
        val send = draft.isNotBlank()
        Box(Modifier.size(44.dp).clip(CircleShape).background(if (send && !canSend) t.fill2 else t.ink)
            .clickable(role = Role.Button, enabled = !send || canSend, onClickLabel = if (send) "Send" else "Talk to Nodel",
                onClick = if (send) onSend else onVoice), contentAlignment = Alignment.Center) {
            Icon(if (send) Icons.Outlined.ArrowUpward else Icons.Outlined.GraphicEq, null, tint = if (send && !canSend) t.faint else t.inkLabel,
                modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
internal fun Welcome(starters: List<String>, onPick: (String) -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Text("What's on your mind?", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 2.dp).semantics { heading() })
        Text("Ask about your notes, keep something, or have the phone do it.", style = MaterialTheme.typography.bodyMedium, color = t.muted,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        starters.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).softCard(t).clickable(role = Role.Button) { onPick(s) }
                .padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val (ic, tn) = when {
                    s.startsWith("Who") -> Icons.Outlined.Person to t.violet
                    "receipt" in s -> Icons.Outlined.Description to t.danger
                    "calories" in s -> Icons.Outlined.Restaurant to t.mint
                    "timer" in s || "time is it" in s -> Icons.Outlined.Schedule to t.link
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

/** Fades the top [height] of a scrolling list into the page, so text slides under the header instead of being cut. */
fun Modifier.fadeTopEdge(height: Dp = 24.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val stop = (height.toPx() / size.height).coerceIn(0f, 1f)
        drawRect(Brush.verticalGradient(0f to Color.Transparent, stop to Color.Black), blendMode = BlendMode.DstIn)
    }
