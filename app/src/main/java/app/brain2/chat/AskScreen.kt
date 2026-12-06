package app.brain2.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Schedule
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.brain2.AppGraph
import app.brain2.core.ui.IconDisc
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.RoundButton
import app.brain2.core.ui.UndoBar
import app.brain2.core.ui.softCard
import app.brain2.home.AttachButton
import app.brain2.live.ChatWithVisor
import app.brain2.live.LiveMessage
import app.brain2.live.LiveState
import app.brain2.home.PhotoTaker
import app.brain2.home.rememberPhotoTaker
import app.brain2.notes.dayLabel
import app.brain2.retrieval.Citation
import java.time.Instant
import java.time.ZoneId

/**
 * The assistant: a conversation with Brain2 (the mascot). The user's messages on the right in ink bubbles; Brain2's
 * answers on the left as cards. The conversation itself lives in [ChatViewModel]; this screen lays it out and does
 * what needs an Activity (permissions, the camera, the microphone, other pages).
 *
 * @param initial A question to ask on opening, e.g. from the Home box; null for none.
 * @param attach Something added from elsewhere (a photo, a suggestion, a pinned note); [onConsumed] is called once taken.
 * @param listen Start the microphone on opening. [type]: open the keyboard on opening.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(graph: AppGraph, initial: String? = null, onBack: () -> Unit, onOpenNote: (Long) -> Unit, onOpenActions: () -> Unit = {},
              onShowGraph: (Set<Long>) -> Unit = {}, onOpenHealth: () -> Unit = {}, onLedger: () -> Unit = {},
              attach: Attach? = null, listen: Boolean = false, type: Boolean = false, onConsumed: () -> Unit = {}) {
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
    fun allow(d: DeviceTurn, plan: app.brain2.agent.device.DevicePlan, perms: List<String>) {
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
            // A new subject: marked in the conversation, which carries on (nothing earlier is lost).
            is Attach.About -> { onConsumed(); chat.pin(a.focus) }
            null -> {}
        }
    }
    LaunchedEffect(listen, live) {
        if (listen) {
            if (live) liveSince = null else { onConsumed(); listenNow() }
        }
    }
    val inputFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // Focus first, then mark it handled: clearing the request changes this effect's key and would cancel the delay.
    LaunchedEffect(type, live) {
        if (type) {
            if (live) liveSince = null else {
                kotlinx.coroutines.delay(250)
                runCatching { inputFocus.requestFocus(); keyboard?.show() }
                onConsumed()
            }
        }
    }
    LaunchedEffect(voiceError) { voiceError?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_SHORT).show(); voiceError = null } }
    LaunchedEffect(initial) { if (!initial.isNullOrBlank() && turns.lastOrNull()?.question != initial) chat.ask(initial) }
    // Each turn is several list items (day header, question, answer): scroll to the last item, not to the turn's number.
    LaunchedEffect(turns.size, live) { if (!live && turns.isNotEmpty()) { kotlinx.coroutines.delay(50); list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) } }
    // And again when the newest answer lands, so it isn't left below the fold.
    val last = turns.lastOrNull()
    LaunchedEffect(live, last, last?.busy, last?.agent != null, last?.screen != null, last?.saved != null, last?.factsUsed != null) {
        if (!live && last != null && !last.busy) { kotlinx.coroutines.delay(120); list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }
    }

    Box(Modifier.fillMaxSize().background(t.canvas)) {
        // A soft pastel glow behind the conversation.
        Box(Modifier.fillMaxWidth().height(420.dp).background(Brush.verticalGradient(
            listOf(androidx.compose.ui.graphics.Color(0xFFE8E4FF), androidx.compose.ui.graphics.Color(0xFFFDE8F1), t.canvas))))
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding()) {
            ChatHeader(status = if (live) "Live on this phone" else last?.takeIf { it.busy }?.status,
                canClear = !live && turns.isNotEmpty(), onBack = { if (live) liveSince = null else onBack() },
                onClear = { chat.clear()?.let { cleared = it } })
            ChatWithVisor(graph, chat, live, onStart = {
                voice.release()
                focusManager.clearFocus()
                keyboard?.hide()
                liveSince = System.currentTimeMillis()
            }, onEnd = { liveSince = null }) { session ->
                val since = liveSince
                val priorTurns = if (since == null) turns else turns.filter { it.at < since }
                LaunchedEffect(session, session?.lines?.size, itemCount) {
                    if (session != null && session.lines.isNotEmpty() && itemCount > 0)
                        list.animateScrollToItem(itemCount - 1)
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                    if (turns.isEmpty() && session == null) item { Welcome(chat.starters) { send(it) } }
                    if (priorTurns.isEmpty() && session != null && session.lines.isEmpty() && session.state == LiveState.LISTENING) item {
                        Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                            Text(if (session.cameraOn) "What would you like to look at?" else "What's on your mind?",
                                style = MaterialTheme.typography.headlineSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                    var day: String? = null
                    priorTurns.forEach { turn ->
                        val d = Instant.ofEpochMilli(turn.at).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                        if (d != day) { day = d; item { Text(dayLabel(d), style = MaterialTheme.typography.bodySmall, color = t.faint,
                            modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
                        if (turn.marker != null) { item(key = "m-${turn.at}") { Marker(turn.marker!!) }; return@forEach }
                        item(key = "q-${turn.at}") { Mine(turn) }
                        item(key = "a-${turn.at}") {
                            TurnAnswer(chat, graph, turn, onCite = { c -> if (turn.restored) onOpenNote(c.result.noteId) else trace = c },
                                onOpenNote = onOpenNote, onOpenActions = onOpenActions, onOpenHealth = onOpenHealth, onLedger = onLedger, onAllow = ::allow)
                        }
                    }
                    if (session != null) items(session.lines.size, key = { "live-$it" }) { i -> LiveMessage(session.lines[i]) }
                }
                if (session == null) {
                    // Just cleared: the whole conversation can come back for a few seconds.
                    cleared?.let { past -> UndoBar("Conversation cleared", Modifier) { chat.restore(past); cleared = null } }
                    chat.focus?.let { f -> PinnedNote(f.label, onClear = chat::unpin) }
                    Composer(draft, onDraft = { draft = it }, hint = when { voice.listening -> "Listening…"; voice.writing -> "Writing down what you said…"; chat.focus != null -> "Ask about it…"; else -> "Ask or tell Nodel anything…" },
                        listening = voice.listening, canSend = draft.isNotBlank() && !chat.busy, photos = photos, inputFocus = inputFocus,
                        onSend = { send(draft) }, onMic = ::listenNow)
                }
            }
        }
    }

    trace?.let { c ->
        ModalBottomSheet(onDismissRequest = { trace = null }, containerColor = t.card) {
            TraceSheet(c, onShowGraph = { trace = null; onShowGraph(emptySet()) }) { trace = null; onOpenNote(c.result.noteId) }
        }
    }
}

@Composable
internal fun ChatHeader(status: String?, canClear: Boolean, onBack: () -> Unit, onClear: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Nodel", style = MaterialTheme.typography.titleMedium)
            Text(status ?: "On this phone", style = MaterialTheme.typography.labelSmall, color = if (status != null) t.link else t.muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (canClear) RoundButton(Icons.Outlined.DeleteOutline, "Clear conversation", onClear) else Spacer(Modifier.size(48.dp))
    }
}

/** The note the conversation is pinned to, above the composer; one tap stops it. */
@Composable
private fun PinnedNote(label: String, onClear: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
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

/** The composer: a white card, the user's words on top, attach and mic on the left, an ink send button on the right. */
@Composable
internal fun Composer(draft: String, onDraft: (String) -> Unit, hint: String, listening: Boolean, canSend: Boolean, photos: PhotoTaker,
                     inputFocus: androidx.compose.ui.focus.FocusRequester, onSend: () -> Unit, onMic: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth().softCard(t).padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 10.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 28.dp)) {
            if (draft.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = if (listening) t.link else t.faint)
            BasicTextField(draft, onDraft, Modifier.fillMaxWidth().focusRequester(inputFocus), textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.text),
                cursorBrush = SolidColor(t.link), maxLines = 5,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { onSend() }))
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            AttachButton(photos)
            Spacer(Modifier.width(8.dp))
            // The mic talks to Brain2 (on-device speech recognition); "Speak a note" on Home records a voice note.
            val micLabel = if (listening) "Stop listening" else "Speak to Nodel"
            Box(Modifier.size(40.dp).clip(CircleShape).background(if (listening) t.link else t.fill)
                .clickable(role = Role.Button, onClickLabel = micLabel, onClick = onMic), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Mic, micLabel, tint = if (listening) t.inkLabel else t.text, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(44.dp).clip(CircleShape).background(if (canSend) t.ink else t.fill).clickable(role = Role.Button, enabled = canSend, onClick = onSend),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.ArrowUpward, "Send", tint = if (canSend) t.inkLabel else t.faint, modifier = Modifier.size(22.dp))
            }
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
