package app.nodel.chat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.nodel.AppGraph
import app.nodel.R
import app.nodel.agent.tasks.AgentOutcome
import app.nodel.core.ai.Source
import app.nodel.core.ui.HighlightedWords
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.ReplyIndent
import app.nodel.health.HealthAnswers.n
import app.nodel.health.ui.HealthCard
import app.nodel.memory.FactWords
import app.nodel.notes.PhotoView
import app.nodel.notes.dayLabel
import app.nodel.retrieval.AskOutcome
import app.nodel.retrieval.Citation
import app.nodel.retrieval.Fusion
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Nodel's side of one turn: the card of whichever agent handled it, then the reply, what it looked at, and the
 * thumbs. Every action goes back to [chat].
 */
@Composable
internal fun TurnAnswer(chat: ChatViewModel, graph: AppGraph, turn: Turn, onCite: (Citation) -> Unit, onOpenNote: (Long) -> Unit,
                        onOpenActions: () -> Unit, onOpenHealth: () -> Unit, onLedger: () -> Unit,
                        onAllow: (DeviceTurn, app.nodel.agent.device.DevicePlan, List<String>) -> Unit, onOpenMap: () -> Unit = {}) {
    val ctx = LocalContext.current
    NodelName(turn)
    turn.pastReply?.let { r -> Box(Modifier.padding(top = 4.dp)) { PastReply(r, turn.pastFoot) } }
    turn.nearby?.let { f -> Box(Modifier.padding(top = 10.dp, start = ReplyIndent)) { app.nodel.maps.NearbyCard(f, graph, onOpenMap) } }
    (listOfNotNull(turn.device) + turn.moreDevices).forEach { d ->
        Box(Modifier.padding(top = 8.dp)) {
            DeviceCard(d,
                onRun = { p, fallback -> chat.runDevice(d, p, fallback) }, onAllow = { p, perms -> onAllow(d, p, perms) },
                onUndo = { id -> chat.undoDevice(d, id) },
                onSearchNotes = { chat.ask(turn.question, app.nodel.agent.Intent.MEMORY) },
                onOpenClock = { timer -> runCatching { ctx.startActivity(android.content.Intent(
                    if (timer) android.provider.AlarmClock.ACTION_SHOW_TIMERS else android.provider.AlarmClock.ACTION_SHOW_ALARMS)) } })
        }
    }
    turn.general?.let { g ->
        Box(Modifier.padding(top = 8.dp)) {
            GeneralCard(g, onSearchNotes = { chat.ask(turn.question, app.nodel.agent.Intent.MEMORY) })
        }
    }
    turn.health?.let { h -> Box(Modifier.padding(top = 8.dp)) { HealthCard(h, graph, onOpenHealth) } }
    turn.task?.let { tt -> Box(Modifier.padding(top = 8.dp)) { TaskCard(tt) } }
    turn.saved?.let { sv -> Box(Modifier.padding(top = 8.dp)) {
        val askInstead = turn.question.isNotBlank() && sv.photoPath == null && !sv.reading
        SavedCard(sv, graph, onOpenNote, onAskInstead = if (askInstead) ({ chat.ask(turn.question, allowSave = false) }) else null, onAsk = { chat.ask(it) })
    } }
    turn.choice?.let { c -> Box(Modifier.padding(top = 8.dp)) { PhotoChoiceCard(c, onMeal = { chat.pickedPhoto(turn, c, true) }, onKeep = { chat.pickedPhoto(turn, c, false) }) } }
    NodelSide(chat, graph, turn, onCite, onOpenNote, onOpenActions)
}

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)

/**
 * Nodel's name over its answer, once a turn: its head on the logo's disc, "Nodel", and what it is doing or how long the
 * answer took on the phone. Everything Nodel says sits under it at the full width of the page, so the conversation has
 * one left edge, not a column of avatars.
 */
@Composable
internal fun NodelName(turn: Turn) {
    val t = LocalTokens.current
    Row(Modifier.padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        app.nodel.home.MascotHead(22.dp)
        Spacer(Modifier.width(8.dp))
        Text("Nodel", style = MaterialTheme.typography.labelLarge, color = t.text)
        Spacer(Modifier.width(8.dp))
        val took = turn.took
        Text(when { turn.busy -> turn.status; took != null -> "answered on this phone in ${seconds(took)}"; else -> "on this phone" },
            style = MaterialTheme.typography.labelMedium, color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// "0.8 s", "1.2 s", "12 s", "1 min 4 s".
internal fun seconds(ms: Long): String = when {
    ms < 10_000 -> "%.1f s".format(Locale.UK, ms / 1000.0)
    ms < 60_000 -> "${ms / 1000} s"
    else -> "${ms / 60_000} min ${ms % 60_000 / 1000} s"
}

/** What Nodel says sits straight on the page under its name, with no bubble behind it: only things to act on are cards. */
internal fun Modifier.said() = this.padding(top = 2.dp, end = 4.dp)

@Composable
internal fun Marker(text: String) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.Center) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(t.violet.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.PushPin, null, tint = t.violet, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = t.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * A text task's result: what it is ("Summary", "In Spanish"), the text, where it was written, and Copy. When the
 * phone's model can't do it, the card says why.
 */
@Composable
private fun TaskCard(tt: TaskTurn) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f).said(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${tt.request.label}, from ${tt.of}", style = MaterialTheme.typography.labelMedium, color = t.muted)
            when (val r = tt.result) {
                is app.nodel.agent.tasks.TextTaskAgent.Result.Done -> {
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(r.text, style = MaterialTheme.typography.bodyLarge) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Written on this phone. Nothing was sent.", style = MaterialTheme.typography.bodySmall, color = t.faint, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text("Copy", style = MaterialTheme.typography.labelMedium, color = t.text, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill)
                            .clickable(role = Role.Button) {
                                (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                                    .setPrimaryClip(android.content.ClipData.newPlainText(tt.request.label, r.text))
                            }.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
                is app.nodel.agent.tasks.TextTaskAgent.Result.Failed -> Text("${r.why}.", style = MaterialTheme.typography.bodyLarge, color = t.danger)
                null -> Text("Writing…", style = MaterialTheme.typography.bodyLarge, color = t.muted)
            }
        }
    }
}

/** A saved turn's record of something that can't come back live (a phone command, a health answer, a reminder offered). */
@Composable
private fun PastReply(text: String, foot: String?) {
    val t = LocalTokens.current
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f).said(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            foot?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = t.faint) }
        }
    }
}

@Composable
internal fun Mine(turn: Turn) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.End) {
        turn.photo?.let { p -> Box(Modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(28.dp))) { PhotoView(p, maxHeight = 220.dp, maxSide = 640) } }
        if (turn.question.isNotBlank()) Text(turn.question, style = MaterialTheme.typography.bodyLarge, color = t.inkLabel, modifier = Modifier.widthIn(max = 300.dp)
            .clip(RoundedCornerShape(22.dp)).background(t.ink).padding(horizontal = 18.dp, vertical = 12.dp))
        Text(Instant.ofEpochMilli(turn.at).atZone(ZoneId.systemDefault()).format(TIME).lowercase(), style = MaterialTheme.typography.labelSmall,
            color = t.faint, modifier = Modifier.padding(top = 3.dp, end = 8.dp))
    }
}

/** Nodel's side of a turn: what it's doing, the screen it designed, its cited reply, and what it looked at. */
@Composable
private fun NodelSide(chat: ChatViewModel, graph: AppGraph, turn: Turn, onCite: (Citation) -> Unit, onOpenNote: (Long) -> Unit, onOpenActions: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        turn.agent?.let { a -> Box(Modifier.padding(start = ReplyIndent)) { ActionCard(a, turn.auditId, turn.undone,
            onConfirm = { p -> chat.confirm(turn, p) }, onCancel = { chat.cancel(turn) }, onUndo = { id -> chat.undo(turn, id) }, onOpenActions = onOpenActions) } }

        turn.screen?.let { sc ->
            androidx.compose.runtime.key(sc.messages) {
                app.nodel.genui.NodelSurfaceHost(sc.messages, modifier = Modifier.padding(start = ReplyIndent), onEvent = { e ->
                    val c = e.context
                    when (e.type) {
                        "open_note" -> (c["noteId"] as? Number)?.toLong()?.let(onOpenNote)
                        "lab_test" -> (c["name"] as? String)?.let { chat.ask("Show my $it result") }
                        "med_remind" -> (c["name"] as? String)?.let { n -> chat.ask("Remind me to order my $n repeat on ${c["on"]}") }
                        "lab_explain" -> (c["name"] as? String)?.let { chat.ask("Explain my $it result") }
                        // A form the user reviewed and submitted: the phone checks the fields and acts.
                        "submit" -> chat.submitForm(turn, c)
                        // The bell on an open to-do: a time for that to-do, not a second one.
                        "remind" -> (c["text"] as? String)?.let { text ->
                            (c["actionId"] as? Number)?.toLong()?.let { chat.remindExisting(it, text) } ?: chat.ask("Remind me to ${text.trimEnd('.')}")
                        }
                        // A person on a card: their profile card (memory knows people by name).
                        "open_entity" -> (c["entityId"] as? String)?.takeIf { it.isNotBlank() }?.let { chat.ask("Who is $it?") }
                    }
                })
            }
        }

        turn.outcome?.takeUnless { it is AskOutcome.NotFound && turn.screen != null }?.let { o -> Reply(o, onCite) }
        // What memory learned from something the user told Nodel (ChatViewModel.told), read back from its graph.
        if (turn.learned.isNotEmpty()) Learned(turn.learned)
        // Memory's question: two entities it thinks may be one, kept apart until the user says.
        turn.same?.let { q -> SameCard(q, onAnswer = { same -> chat.answerSame(q, same) }) }
        turn.learning?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(start = ReplyIndent + 4.dp, end = 12.dp)) }
        (turn.outcome as? AskOutcome.Documents)?.docs?.takeIf { it.isNotEmpty() }?.let { docs ->
            Box(Modifier.padding(start = ReplyIndent)) { DocResultsCard(docs, onOpen = { onOpenNote(it.noteId) }, onAddToCalendar = { chat.addToCalendar(it) }) }
        }
        if (turn.busy) Dots()
        turn.done?.let { d ->
            Text(d, style = MaterialTheme.typography.bodyLarge, color = t.ok,
                modifier = Modifier.padding(start = ReplyIndent).clip(RoundedCornerShape(28.dp)).background(t.ok.copy(alpha = 0.08f)).padding(horizontal = 16.dp, vertical = 10.dp))
        }

        // What it looked at: the cited notes, as links .
        val o = turn.outcome
        if (o != null && o.citations.isNotEmpty() && o !is AskOutcome.NotFound) {
            val shown = (if (o is AskOutcome.Answer && o.cited.isNotEmpty()) o.citations.filter { it.n in o.cited } else o.citations.take(4)).take(5)
            Row(Modifier.padding(start = ReplyIndent + 4.dp, end = 12.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Search, null, tint = t.muted, modifier = Modifier.size(15.dp).padding(top = 1.dp)); Spacer(Modifier.width(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Looked at", style = MaterialTheme.typography.bodySmall, color = t.muted)
                    shown.forEach { c ->
                        Text("[${c.n}] ${c.result.date?.toString()?.let(::dayLabel) ?: "note"}", style = MaterialTheme.typography.bodySmall, color = t.link,
                            modifier = Modifier.clickable(role = Role.Button) { if (o is AskOutcome.Found) onOpenNote(c.result.noteId) else onCite(c) })
                    }
                }
            }
            if (o is AskOutcome.Found) shown.forEach { c -> Box(Modifier.padding(start = ReplyIndent)) { NotePhoto(graph, c.result.noteId) } }
        }
        val meta = buildList {
            turn.screen?.let { add("Laid out on this phone") }
            (o as? AskOutcome.Answer)?.let { a ->
                val by = when {
                    a.seconds != null -> "Answered from memory on this phone"
                    else -> "Answered on this phone"
                }
                add(by + (a.seconds?.let { s -> ", in %.1f s".format(s) } ?: ""))
            }
        }
        if (meta.isNotEmpty() && !turn.busy) Text(meta.joinToString(". ") + ".", style = MaterialTheme.typography.bodySmall, color = t.faint,
            modifier = Modifier.padding(start = ReplyIndent + 4.dp, end = 12.dp))
        (o as? AskOutcome.Answer)?.calls?.takeIf { it.isNotEmpty() && !turn.busy }?.let { HowAnswered(it) }
        turn.verdictNote?.takeIf { !turn.busy }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted,
            modifier = Modifier.padding(start = ReplyIndent + 4.dp, end = 12.dp)) }
        if (chat.rateable(turn)) AnswerFeedback(turn) { verdict -> chat.feedback(turn, verdict) }
    }
}

/**
 * "How this was answered": the memory tools the agent called, round by round, each with the start of what it found.
 * Closed until tapped.
 */
@Composable
private fun HowAnswered(calls: List<app.nodel.retrieval.ToolUse>) {
    val t = LocalTokens.current
    var open by remember { mutableStateOf(false) }
    val rounds = calls.maxOf { it.round }
    Column(Modifier.padding(start = ReplyIndent + 4.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClickLabel = if (open) "Hide the tool calls" else "Show the tool calls") { open = !open }
            .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, tint = t.link, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(8.dp))
            Text("How this was answered: ${calls.size} tool call${if (calls.size > 1) "s" else ""} in $rounds round${if (rounds > 1) "s" else ""}",
                style = MaterialTheme.typography.bodySmall, color = t.link)
            Spacer(Modifier.width(4.dp))
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = t.link, modifier = Modifier.size(16.dp))
        }
        if (open) calls.forEach { c ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.fill).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Round ${c.round} · ${c.tool}(${toolArguments(c.arguments)})", style = MaterialTheme.typography.labelMedium, color = t.text)
                Text(if (c.found) c.result.lines().filter { it.isNotBlank() }.take(4).joinToString("\n").take(320) else "Found nothing.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// A tool call's arguments as the user would read them: {"name":"Tokyo"} → name: Tokyo.
private fun toolArguments(json: String): String = runCatching {
    kotlinx.serialization.json.Json.parseToJsonElement(json).let { it as kotlinx.serialization.json.JsonObject }.entries
        .joinToString(", ") { (k, v) -> "$k: " + ((v as? kotlinx.serialization.json.JsonPrimitive)?.content ?: v.toString()) }
}.getOrDefault(json)

/**
 * Thumbs up and down under an answer. The verdict goes to memory (memory/AnswerMemory), which uses it when a question
 * like it comes up: an answer marked wrong isn't given again as it was. Under a reply of memory's own agent, a thumbs-down
 * lists the stored facts the reply relied on, so the user can see which one was wrong.
 */
@Composable
private fun AnswerFeedback(turn: Turn, onVerdict: (String) -> Unit) {
    val t = LocalTokens.current
    fun send(verdict: String) = onVerdict(verdict)
    @Composable fun Thumb(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (on) tint.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (on) tint else t.muted, modifier = Modifier.size(18.dp))
        }
    }
    Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumb(Icons.Outlined.ThumbUp, "Right answer", turn.feedback == "up", t.ok) { send("up") }
            Thumb(Icons.Outlined.ThumbDown, "Wrong answer", turn.feedback == "down", t.danger) { send("down") }
        }
        if (turn.factsUsed == null) turn.feedback?.let { v ->
            Text(if (v == "down") "Thanks. Next time I'll look again instead of giving this answer." else "Thanks. I'll remember this was right.",
                style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(start = 10.dp))
        }
        turn.factsUsed?.let { used ->
            Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (used.isEmpty()) "Thanks. This answer came from your notes, not from a stored fact." else "Thanks. This answer relied on these stored facts:",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
                used.forEach { (fact, current) ->
                    Text("• " + FactWords.plain(fact) + if (current) "" else " (no longer current)", style = MaterialTheme.typography.bodySmall, color = t.text)
                }
            }
        }
    }
}

/** What Nodel says when neither memory nor the notes had an answer; also saved to memory as that turn's reply. */
internal const val NOT_FOUND_REPLY = "I couldn't find that in your notes. I only answer from what you've written or said."

/** Nodel's reply, straight on the page; [n] citations are tappable. */
@Composable
private fun Reply(o: AskOutcome, onCite: (Citation) -> Unit) {
    val t = LocalTokens.current
    val (text, bad) = when (o) {
        is AskOutcome.Answer -> o.text to false
        is AskOutcome.NotFound -> NOT_FOUND_REPLY to false
        is AskOutcome.Failed -> ("I couldn't answer just now" + (if (o.message.isBlank()) "" else " (${o.message})") + "." +
            (if (o.citations.isEmpty()) " Try again in a moment." else " The notes I found are below.")) to true
        is AskOutcome.Found -> "Here's what I found on this phone, best match first." to false
        is AskOutcome.Documents -> {
            val about = o.query.about.takeIf { it.isNotEmpty() }?.joinToString(" ") { "“$it”" }?.let { " that mentions $it" } ?: ""
            if (o.docs.isEmpty()) "I couldn't find a ${o.query.label}$about on this phone." to false
            else (if (o.docs.size == 1) "Here's the ${o.query.label}$about." else if (o.query.newest) "Here's your latest ${o.query.label}, then the ones before." else "Here's what I found, best match first.") to false
        }
    }
    val link = TextLinkStyles(SpanStyle(color = t.link, fontWeight = FontWeight.SemiBold))
    val annotated = buildAnnotatedString {
        var last = 0
        // Markdown the model wrote ("* **Rice**") is shown styled, not as raw marks.
        val text = app.nodel.core.ui.Markdown.blocks(app.nodel.memory.FactText.answer(text.replace(Regex("(\\[\\d{1,2}])(?:\\s*\\1)+"), "$1")))
        Regex("\\[(\\d{1,2})]").findAll(text).forEach { m ->
            with(app.nodel.core.ui.Markdown) { appendMarkdown(text.substring(last, m.range.first)) }
            val n = m.groupValues[1].toInt()
            val c = o.citations.firstOrNull { it.n == n }
            if (c != null) withLink(LinkAnnotation.Clickable("cite-$n", link) { onCite(c) }) { append(m.value) } else append(m.value)
            last = m.range.last + 1
        }
        with(app.nodel.core.ui.Markdown) { appendMarkdown(text.substring(last)) }
    }
    Row(verticalAlignment = Alignment.Top) {
    Column(Modifier.weight(1f).said(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    Row(Modifier.padding(start = ReplyIndent, top = 10.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(3) { i ->
            val y by tr.animateFloat(0f, -5f, infiniteRepeatable(tween(650, delayMillis = i * 160), RepeatMode.Reverse), label = "d$i")
            Box(Modifier.offset(y = if (reduce) 0.dp else y.dp).size(7.dp).clip(CircleShape).background(t.faint))
        }
    }
}

@Composable
internal fun TraceSheet(c: Citation, onShowGraph: () -> Unit, onOpenNote: () -> Unit) {
    val t = LocalTokens.current
    val r = c.result
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Source [${c.n}]", style = MaterialTheme.typography.headlineSmall)
        val chat = r.noteId == app.nodel.retrieval.AskEngine.CHAT_SOURCE
        Text(listOfNotNull(r.date?.toString()?.let(::dayLabel), if (chat) "what you told Nodel in Ask" else "note").joinToString(", ").replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.bodySmall, color = t.muted)
        HighlightedWords(r.chunk.text.take(400), listOf(0..r.chunk.text.take(400).length),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.fill).padding(16.dp))
        Text("Why it was found", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            r.trace.ranks.forEach { (sig, rank) ->
                val label = when (sig) {
                    Fusion.VECTOR -> "Similar meaning (#$rank)"
                    Fusion.LEXICAL -> "Same words (#$rank)"
                    app.nodel.retrieval.AskEngine.CHAT -> "Said in the chat"
                    else -> "$sig (#$rank)"
                }
                Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill)
                    .padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!chat) Pill("Open the note", solid = true, modifier = Modifier.weight(1f), onClick = onOpenNote)
            Pill("Show on the graph", solid = false, modifier = Modifier.weight(1f), onClick = onShowGraph)
        }
    }
}

@Composable
private fun Pill(label: String, solid: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(50)).background(if (solid) t.ink else t.fill).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (solid) t.inkLabel else t.text)
    }
}

/** An action Nodel will take: exactly what changes, then Confirm / Cancel; after it runs, Undo. */
@Composable
private fun ActionCard(a: AgentOutcome, doneAuditId: Long?, undone: Boolean, onConfirm: (AgentOutcome.Preview) -> Unit,
                       onCancel: () -> Unit, onUndo: (Long) -> Unit, onOpenActions: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(t.theirs).padding(18.dp),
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
    val note by androidx.compose.runtime.produceState<app.nodel.core.data.Note?>(null, noteId) { value = graph.db.notes().get(noteId) }
    val n = note ?: return
    if (n.kind == app.nodel.core.data.Note.Kind.PHOTO && n.mediaPath != null) PhotoView(n.mediaPath, maxHeight = 180.dp, maxSide = 640)
}

/** "Added to your memory": the facts memory learned from what the user told Nodel, one per line. */
/** Memory asks whether two entities are one: what it knows about each, why it asks, and Same / Different. */
@Composable
private fun SameCard(q: SameQuestion, onAnswer: (Boolean) -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.padding(start = ReplyIndent).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(t.fill)
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Same ${q.what}?", style = MaterialTheme.typography.titleSmall, color = t.text)
        Text("Your memory has ${q.pair.aName} and ${q.pair.bName}. They may be one ${q.what}.", style = MaterialTheme.typography.bodyMedium, color = t.text)
        q.facts.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = t.muted) }
        Text(q.why, style = MaterialTheme.typography.bodySmall, color = t.muted)
        val result = q.result
        if (result != null) Text(result, style = MaterialTheme.typography.bodyMedium, color = t.ok)
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(if (q.working) "Saving…" else "Same", solid = true) { if (!q.working) onAnswer(true) }
            Pill("Different", solid = false) { if (!q.working) onAnswer(false) }
        }
    }
}

@Composable
private fun Learned(facts: List<String>) {
    val t = LocalTokens.current
    Column(Modifier.padding(start = ReplyIndent).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(t.ok.copy(alpha = 0.08f))
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Added to your memory", style = MaterialTheme.typography.titleSmall, color = t.ok)
        facts.take(8).forEach { f -> Text("• " + f.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium, color = t.text) }
    }
}
