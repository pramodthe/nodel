package app.brain2.chat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import app.brain2.AppGraph
import app.brain2.agent.tasks.AgentOutcome
import app.brain2.core.ai.Source
import app.brain2.core.ui.HighlightedWords
import app.brain2.core.ui.InkPill
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.ReplyIndent
import app.brain2.core.ui.softCard
import app.brain2.health.HealthAnswers.n
import app.brain2.health.ui.HealthCard
import app.brain2.home.Mascot
import app.brain2.memory.FactWords
import app.brain2.notes.PhotoView
import app.brain2.notes.dayLabel
import app.brain2.retrieval.AskOutcome
import app.brain2.retrieval.Citation
import app.brain2.retrieval.Fusion
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Brain2's side of one turn: the card of whichever agent handled it, then the reply, what it looked at, and the
 * thumbs. Every action goes back to [chat].
 */
@Composable
internal fun TurnAnswer(chat: ChatViewModel, graph: AppGraph, turn: Turn, onCite: (Citation) -> Unit, onOpenNote: (Long) -> Unit,
                        onOpenActions: () -> Unit, onOpenHealth: () -> Unit, onLedger: () -> Unit,
                        onAllow: (DeviceTurn, app.brain2.agent.device.DevicePlan, List<String>) -> Unit) {
    val ctx = LocalContext.current
    turn.pastReply?.let { r -> Box(Modifier.padding(top = 8.dp)) { PastReply(r, turn.pastFoot) } }
    (listOfNotNull(turn.device) + turn.moreDevices).forEach { d ->
        Box(Modifier.padding(top = 8.dp)) {
            DeviceCard(d, chat.canUseCloud,
                onRun = { p, fallback -> chat.runDevice(d, p, fallback) }, onAllow = { p, perms -> onAllow(d, p, perms) },
                onUndo = { id -> chat.undoDevice(d, id) }, onCloud = { chat.understandInCloud(turn, d) },
                onSearchNotes = { chat.ask(turn.question, app.brain2.agent.Intent.MEMORY) },
                onOpenClock = { timer -> runCatching { ctx.startActivity(android.content.Intent(
                    if (timer) android.provider.AlarmClock.ACTION_SHOW_TIMERS else android.provider.AlarmClock.ACTION_SHOW_ALARMS)) } })
        }
    }
    turn.general?.let { g ->
        Box(Modifier.padding(top = 8.dp)) {
            val needsPlan = g.reply is app.brain2.agent.general.GeneralAgent.Reply.NeedsWeb || g.webOpen
            val plan by androidx.compose.runtime.produceState<app.brain2.agent.general.GeneralAgent.WebPlan?>(null, needsPlan, g.include) {
                value = if (needsPlan) runCatching { chat.webPlan(turn, g) }.getOrNull() else null
            }
            GeneralCard(g, chat.canUseCloud, plan, onSearch = { p -> chat.searchWeb(g, p) },
                onSearchNotes = { chat.ask(turn.question, app.brain2.agent.Intent.MEMORY) })
        }
    }
    turn.health?.let { h -> Box(Modifier.padding(top = 8.dp)) { HealthCard(h, graph, onOpenHealth, onLedger) } }
    turn.task?.let { tt -> Box(Modifier.padding(top = 8.dp)) { TaskCard(tt, chat.canUseCloud, onCloud = { chat.taskInCloud(tt) }, onLedger = onLedger) } }
    turn.saved?.let { sv -> Box(Modifier.padding(top = 8.dp)) {
        val askInstead = turn.question.isNotBlank() && sv.photoPath == null && !sv.reading
        SavedCard(sv, graph, onOpenNote, onAskInstead = if (askInstead) ({ chat.ask(turn.question, allowSave = false) }) else null, onAsk = { chat.ask(it) })
    } }
    turn.choice?.let { c -> Box(Modifier.padding(top = 8.dp)) { PhotoChoiceCard(c, onMeal = { chat.pickedPhoto(turn, c, true) }, onKeep = { chat.pickedPhoto(turn, c, false) }) } }
    Brain2Side(chat, graph, turn, onCite, onOpenNote, onOpenActions)
}

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)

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
 * phone's model can't do it, the card says why and offers the cloud model with names hidden (nothing goes until tapped).
 */
@Composable
private fun TaskCard(tt: TaskTurn, canUseCloud: Boolean, onCloud: () -> Unit, onLedger: () -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${tt.request.label}, from ${tt.of}", style = MaterialTheme.typography.labelMedium, color = t.muted)
            when (val r = tt.result) {
                is app.brain2.agent.tasks.TextTaskAgent.Result.Done -> {
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(r.text, style = MaterialTheme.typography.bodyLarge) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (r.cloud) "Written by the cloud model. Names were hidden before it went and put back on this phone." else "Written on this phone. Nothing was sent.",
                            style = MaterialTheme.typography.bodySmall, color = t.faint, modifier = Modifier.weight(1f).let { if (r.cloud) it.clickable(role = Role.Button, onClick = onLedger) else it })
                        Spacer(Modifier.width(8.dp))
                        Text("Copy", style = MaterialTheme.typography.labelMedium, color = t.text, modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill)
                            .clickable(role = Role.Button) {
                                (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                                    .setPrimaryClip(android.content.ClipData.newPlainText(tt.request.label, r.text))
                            }.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
                is app.brain2.agent.tasks.TextTaskAgent.Result.NeedsCloud -> {
                    Text(r.why, style = MaterialTheme.typography.bodyLarge)
                    if (canUseCloud) {
                        Text("The cloud model can do it. Names from your notes are hidden before it goes and put back here, and it's listed in What left this phone.",
                            style = MaterialTheme.typography.bodySmall, color = t.muted)
                        if (tt.working) Text("Asking the cloud model…", style = MaterialTheme.typography.bodySmall, color = t.link)
                        else InkPill("Use the cloud model, names hidden", onClick = onCloud)
                    }
                }
                is app.brain2.agent.tasks.TextTaskAgent.Result.Failed -> Text("${r.why}.", style = MaterialTheme.typography.bodyLarge, color = t.danger)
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
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            foot?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = t.faint) }
        }
    }
}

@Composable
internal fun Mine(turn: Turn) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.End) {
        turn.photo?.let { p -> Box(Modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(24.dp))) { PhotoView(p, maxHeight = 220.dp, maxSide = 640) } }
        if (turn.question.isNotBlank()) Text(turn.question, style = MaterialTheme.typography.bodyLarge, color = t.inkLabel, modifier = Modifier.widthIn(max = 300.dp)
            .clip(RoundedCornerShape(24.dp)).background(t.mine).padding(horizontal = 18.dp, vertical = 12.dp))
        Text(Instant.ofEpochMilli(turn.at).atZone(ZoneId.systemDefault()).format(TIME).lowercase(), style = MaterialTheme.typography.labelSmall,
            color = t.faint, modifier = Modifier.padding(top = 3.dp, end = 8.dp))
    }
}

/** Brain2's side of a turn: what it's doing, the screen it designed, its cited reply, and what it looked at. */
@Composable
private fun Brain2Side(chat: ChatViewModel, graph: AppGraph, turn: Turn, onCite: (Citation) -> Unit, onOpenNote: (Long) -> Unit, onOpenActions: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        turn.agent?.let { a -> Box(Modifier.padding(start = ReplyIndent)) { ActionCard(a, turn.auditId, turn.undone,
            onConfirm = { p -> chat.confirm(turn, p) }, onCancel = { chat.cancel(turn) }, onUndo = { id -> chat.undo(turn, id) }, onOpenActions = onOpenActions) } }

        turn.screen?.let { sc ->
            androidx.compose.runtime.key(sc.messages) {
                app.brain2.genui.Brain2SurfaceHost(sc.messages, modifier = Modifier.padding(start = ReplyIndent), onEvent = { e ->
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
        // What memory learned from something the user told Brain2 (ChatViewModel.told), read back from its graph.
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
                modifier = Modifier.padding(start = ReplyIndent).clip(RoundedCornerShape(22.dp)).background(t.ok.copy(alpha = 0.08f)).padding(horizontal = 16.dp, vertical = 10.dp))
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
            turn.screen?.let { add(if (it.by == "cloud") "Laid out by the cloud model from your data's shape, names hidden" else "Laid out on this phone") }
            (o as? AskOutcome.Answer)?.let { a ->
                val by = when {
                    a.source == Source.IN_CLOUD && a.seconds != null -> "Answered from memory by the cloud model, names hidden"
                    a.source == Source.IN_CLOUD -> "Answered by the cloud model with names hidden"
                    a.seconds != null -> "Answered from memory on this phone"
                    else -> "Answered on this phone"
                }
                add(by + (a.seconds?.let { s -> ", in %.1f s".format(s) } ?: ""))
            }
        }
        if (meta.isNotEmpty() && !turn.busy) Text(meta.joinToString(". ") + ".", style = MaterialTheme.typography.bodySmall, color = t.faint,
            modifier = Modifier.padding(start = ReplyIndent + 4.dp, end = 12.dp))
        (o as? AskOutcome.Answer)?.calls?.takeIf { it.isNotEmpty() && !turn.busy }?.let { HowAnswered(it) }
        (o as? AskOutcome.Answer)?.traceId?.takeIf { !turn.busy }?.let { AnswerFeedback(turn) { verdict -> chat.feedback(turn, it, verdict) } }
    }
}

/**
 * "How this was answered": the memory tools the agent called, round by round, each with the start of what it found.
 * Closed until tapped.
 */
@Composable
private fun HowAnswered(calls: List<app.brain2.retrieval.ToolUse>) {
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
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.fill).padding(horizontal = 12.dp, vertical = 8.dp),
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
 * Thumbs up and down under an answer. The verdict goes to memory, which uses it when a similar question comes up; after a
 * thumbs-down the stored facts the answer relied on are listed, so the user can see which one was wrong.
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
    Column(Modifier.padding(start = ReplyIndent - 6.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumb(Icons.Outlined.ThumbUp, "Right answer", turn.feedback == "up", t.ok) { send("up") }
            Thumb(Icons.Outlined.ThumbDown, "Wrong answer", turn.feedback == "down", t.danger) { send("down") }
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

/** What Brain2 says when neither memory nor the notes had an answer; also saved to memory as that turn's reply. */
internal const val NOT_FOUND_REPLY = "I couldn't find that in your notes. I only answer from what you've written or said."

/** Brain2's reply bubble; [n] citations are tappable. */
@Composable
private fun Reply(o: AskOutcome, onCite: (Citation) -> Unit) {
    val t = LocalTokens.current
    val (text, bad) = when (o) {
        is AskOutcome.Answer -> o.text to false
        is AskOutcome.NotFound -> NOT_FOUND_REPLY to false
        is AskOutcome.Blocked -> "I stopped this to protect your privacy: ${o.reasons.joinToString("; ")}." to true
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
        val text = app.brain2.core.ui.Markdown.blocks(app.brain2.memory.FactText.answer(text.replace(Regex("(\\[\\d{1,2}])(?:\\s*\\1)+"), "$1")))
        Regex("\\[(\\d{1,2})]").findAll(text).forEach { m ->
            with(app.brain2.core.ui.Markdown) { appendMarkdown(text.substring(last, m.range.first)) }
            val n = m.groupValues[1].toInt()
            val c = o.citations.firstOrNull { it.n == n }
            if (c != null) withLink(LinkAnnotation.Clickable("cite-$n", link) { onCite(c) }) { append(m.value) } else append(m.value)
            last = m.range.last + 1
        }
        with(app.brain2.core.ui.Markdown) { appendMarkdown(text.substring(last)) }
    }
    Row(verticalAlignment = Alignment.Top) {
    Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
    Spacer(Modifier.width(8.dp))
    Column(Modifier.weight(1f, fill = false).softCard(t).let { if (bad) it.background(t.dangerBg) else it }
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
    Row(Modifier.padding(start = ReplyIndent).softCard(t).padding(horizontal = 18.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
        Text(listOfNotNull(r.date?.toString()?.let(::dayLabel), "note").joinToString(", ").replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.bodySmall, color = t.muted)
        HighlightedWords(r.chunk.text.take(400), listOf(0..r.chunk.text.take(400).length),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.fill).padding(16.dp))
        Text("Why it was found", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            r.trace.ranks.forEach { (sig, rank) ->
                val label = when (sig) {
                    Fusion.VECTOR -> "Similar meaning (#$rank)"
                    Fusion.LEXICAL -> "Same words (#$rank)"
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
private fun Pill(label: String, solid: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(50)).background(if (solid) t.ink else t.fill).clickable(role = Role.Button, onClick = onClick)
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
    val note by androidx.compose.runtime.produceState<app.brain2.core.data.Note?>(null, noteId) { value = graph.db.notes().get(noteId) }
    val n = note ?: return
    if (n.kind == app.brain2.core.data.Note.Kind.PHOTO && n.mediaPath != null) PhotoView(n.mediaPath, maxHeight = 180.dp, maxSide = 640)
}

/** "Added to your memory": the facts memory learned from what the user told Brain2, one per line. */
/** Memory asks whether two entities are one: what it knows about each, why it asks, and Same / Different. */
@Composable
private fun SameCard(q: SameQuestion, onAnswer: (Boolean) -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.padding(start = ReplyIndent).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(t.fill)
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
    Column(Modifier.padding(start = ReplyIndent).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(t.ok.copy(alpha = 0.08f))
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Added to your memory", style = MaterialTheme.typography.titleSmall, color = t.ok)
        facts.take(8).forEach { f -> Text("• " + f.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium, color = t.text) }
    }
}
