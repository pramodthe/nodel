package app.brain2.chat

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ContactPhone
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.brain2.agent.device.DevicePlan
import app.brain2.agent.device.DeviceResult
import app.brain2.agent.device.DeviceTool
import app.brain2.agent.device.Tier
import app.brain2.agent.device.Understanding
import app.brain2.agent.general.GeneralAgent
import app.brain2.core.ui.IconDisc
import app.brain2.core.ui.Brain2Tokens
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.softCard
import app.brain2.home.Mascot
import app.brain2.notes.DocNames
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A stored item found for a request: thumbnail, what it is and why it was chosen, the matching words, and actions. */
/**
 * Documents found for a request, as one compact list: the paper's top, who + what ("Argos receipt", "1.7L kettle"),
 * the amount and date, the words that matched; an appointment in it can go straight to the calendar. Tap a row to open.
 */
@Composable
fun DocResultsCard(docs: List<app.brain2.retrieval.FoundDoc>, onOpen: (app.brain2.retrieval.FoundDoc) -> Unit, onAddToCalendar: (app.brain2.retrieval.FoundDoc) -> Unit) {
    val t = LocalTokens.current
    Row(verticalAlignment = Alignment.Top) {
        Spacer(Modifier.width(38.dp))
        Column(Modifier.fillMaxWidth().softCard(t).padding(vertical = 6.dp)) {
            docs.forEachIndexed { i, d ->
                val name = DocNames.of(d.type, d.title, d.merchant)
                val day = runCatching { java.time.LocalDate.parse(d.date).format(DateTimeFormatter.ofPattern("d MMM", Locale.UK)) }.getOrDefault(d.date)
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open ${name.title}") { onOpen(d) }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top) {
                    DocThumb(d, if (i == 0) 56.dp else 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(name.what.takeIf { it.isNotBlank() }, d.total?.takeIf { it.isNotBlank() && !it.equals("null", true) }, day).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (d.matched.isNotEmpty() && d.snippet.isNotBlank()) Text(highlightWords(d.snippet.replace('\n', ' '), d.matched, t.highlight),
                            style = MaterialTheme.typography.bodySmall, color = t.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        d.appointmentAt?.takeIf { it.isAfter(java.time.LocalDateTime.now()) }?.let { at ->
                            Row(Modifier.padding(top = 4.dp).clip(RoundedCornerShape(50)).background(t.link.copy(alpha = 0.10f))
                                .clickable(role = Role.Button, onClickLabel = "Add to calendar") { onAddToCalendar(d) }.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.CalendarMonth, null, tint = t.link, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(5.dp))
                                Text("Add ${d.appointmentWhat?.lowercase() ?: "it"} to calendar · ${at.format(DateTimeFormatter.ofPattern("d MMM", Locale.UK))}, ${at.format(TIME).lowercase()}",
                                    style = MaterialTheme.typography.labelMedium, color = t.link)
                            }
                        }
                    }
                }
                if (i < docs.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 76.dp).height(1.dp).background(t.line))
            }
        }
    }
}

@Composable
private fun DocThumb(d: app.brain2.retrieval.FoundDoc, size: androidx.compose.ui.unit.Dp = 64.dp) {
    val t = LocalTokens.current
    val bmp by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, d.mediaPath) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            d.mediaPath?.let { p -> runCatching {
                if (d.kind == app.brain2.core.data.Note.Kind.DOCUMENT) app.brain2.capture.PdfPages.render(java.io.File(p), 0, 320)
                else app.brain2.pipeline.OcrWorker.loadBitmap(java.io.File(p), 320)
            }.getOrNull() }
        }
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(t.fill).border(1.dp, t.line, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) androidx.compose.foundation.Image(b.asImageBitmap(), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            alignment = if (d.type == app.brain2.core.data.NoteDoc.Type.PHOTO) Alignment.Center else Alignment.TopCenter, modifier = Modifier.size(size - 8.dp).clip(RoundedCornerShape(8.dp)))
        else Icon(if (d.kind == app.brain2.core.data.Note.Kind.VOICE) Icons.Outlined.MusicNote else Icons.Outlined.Description, null, tint = t.muted)
    }
}

private fun highlightWords(text: String, words: List<String>, mark: Color) = androidx.compose.ui.text.buildAnnotatedString {
    append(text)
    words.forEach { w ->
        val s = w.removeSuffix("'s").let { if (it.length > 4 && it.endsWith("s")) it.dropLast(1) else it }
        Regex("(?i)\\b${Regex.escape(s)}\\w*").findAll(text).forEach { m ->
            addStyle(androidx.compose.ui.text.SpanStyle(background = mark, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), m.range.first, m.range.last + 1)
        }
    }
}

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)

fun toolIcon(t: DeviceTool): ImageVector = when (t) {
    DeviceTool.FLASHLIGHT_ON -> Icons.Outlined.FlashlightOn; DeviceTool.FLASHLIGHT_OFF -> Icons.Outlined.FlashlightOff
    DeviceTool.SET_TIMER -> Icons.Outlined.Timer; DeviceTool.SET_ALARM, DeviceTool.SHOW_ALARMS -> Icons.Outlined.Alarm
    DeviceTool.CREATE_EVENT, DeviceTool.READ_CALENDAR -> Icons.Outlined.CalendarMonth; DeviceTool.FREE_TIME -> Icons.Outlined.EventAvailable
    DeviceTool.CREATE_CONTACT -> Icons.Outlined.PersonAdd; DeviceTool.CALL -> Icons.Outlined.Call; DeviceTool.SEND_MESSAGE -> Icons.Outlined.Sms
    DeviceTool.SEND_EMAIL -> Icons.Outlined.Email; DeviceTool.SHOW_MAP -> Icons.Outlined.Map; DeviceTool.DIRECTIONS -> Icons.Outlined.Directions
    DeviceTool.OPEN_WIFI -> Icons.Outlined.Wifi; DeviceTool.OPEN_SETTINGS -> Icons.Outlined.Settings; DeviceTool.MEDIA -> Icons.Outlined.MusicNote
    DeviceTool.VOLUME -> Icons.Outlined.VolumeUp; DeviceTool.OPEN_APP -> Icons.Outlined.Apps; DeviceTool.TAKE_PHOTO -> Icons.Outlined.PhotoCamera
    DeviceTool.OPEN_WEBSITE -> Icons.Outlined.Language; DeviceTool.SEARCH_APP -> Icons.Outlined.Search
    DeviceTool.VIBRATE -> Icons.Outlined.Vibration; DeviceTool.RING -> Icons.Outlined.NotificationsActive
    DeviceTool.RINGER_MODE -> Icons.Outlined.VolumeOff; DeviceTool.BATTERY -> Icons.Outlined.BatteryStd
    DeviceTool.DISMISS_ALARM -> Icons.Outlined.AlarmOff; DeviceTool.SNOOZE_ALARM -> Icons.Outlined.Snooze
    DeviceTool.RECORD_VIDEO -> Icons.Outlined.Videocam; DeviceTool.PLAY_MUSIC -> Icons.Outlined.LibraryMusic
    DeviceTool.SHARE_TEXT -> Icons.Outlined.Share; DeviceTool.COPY_TEXT -> Icons.Outlined.ContentCopy
    DeviceTool.LOOKUP_CONTACT -> Icons.Outlined.ContactPhone; DeviceTool.FLASHLIGHT_LEVEL -> Icons.Outlined.FlashlightOn
    DeviceTool.DO_NOT_DISTURB -> Icons.Outlined.DoNotDisturbOn; DeviceTool.BRIGHTNESS -> Icons.Outlined.BrightnessMedium
    DeviceTool.AUTO_ROTATE -> Icons.Outlined.ScreenRotation; DeviceTool.MOVE_EVENT -> Icons.Outlined.EditCalendar
    DeviceTool.DELETE_EVENT -> Icons.Outlined.EventBusy; DeviceTool.SHARE_LOCATION -> Icons.Outlined.LocationOn
}

private fun toolTint(t: DeviceTool, k: Brain2Tokens): Color = when (t.tier) {
    Tier.T0 -> k.link; Tier.T1 -> k.amber; Tier.T2 -> k.violet
}

/** The confirm button's words: the action itself, not "OK" (T1), or the app that will open (T2). */
private fun actionLabel(p: DevicePlan) = when (p.tool) {
    DeviceTool.SET_ALARM -> if (p.asReminder) "Set reminder" else "Set alarm"
    DeviceTool.CREATE_EVENT -> "Add to calendar"
    DeviceTool.CREATE_CONTACT -> "Open Contacts"
    DeviceTool.CALL -> "Open the dialler"
    DeviceTool.SEND_MESSAGE -> "Open Messages"
    DeviceTool.SEND_EMAIL -> "Open email"
    DeviceTool.DISMISS_ALARM -> "Turn it off"
    DeviceTool.MOVE_EVENT -> "Move it"
    DeviceTool.DELETE_EVENT -> "Delete it"
    DeviceTool.SHARE_TEXT -> "Share"
    DeviceTool.SHARE_LOCATION -> "Open Messages"
    else -> "Do it"
}

@Composable
fun DeviceCard(
    d: DeviceTurn, canUseCloud: Boolean,
    onRun: (DevicePlan, Boolean) -> Unit, onAllow: (DevicePlan, List<String>) -> Unit, onUndo: (Long) -> Unit,
    onCloud: () -> Unit, onSearchNotes: () -> Unit, onOpenClock: (timer: Boolean) -> Unit,
) {
    val t = LocalTokens.current
    val u = d.understanding ?: return
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            d.step?.let { Meta(it) }
            when (u) {
                is Understanding.Clarify -> {
                    Text(u.question, style = MaterialTheme.typography.bodyLarge)
                    Text("Reply below and I'll finish it.", style = MaterialTheme.typography.bodySmall, color = t.muted)
                    Meta(u.engine.label)
                }
                is Understanding.NotUnderstood -> {
                    Text("I couldn't turn that into something to do on this phone.", style = MaterialTheme.typography.bodyLarge)
                    Text(u.reason + ".", style = MaterialTheme.typography.bodySmall, color = t.muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canUseCloud) Chip(Icons.Outlined.Cloud, "Try with the cloud model", onCloud)
                        Chip(Icons.Outlined.Search, "Search my notes instead", onSearchNotes)
                    }
                    if (canUseCloud) Text("The cloud gets this request with names hidden, and it's listed in What left this phone.",
                        style = MaterialTheme.typography.bodySmall, color = t.faint)
                }
                is Understanding.Ready -> PlanBody(u.plan, d, onRun, onAllow, onUndo, onOpenClock)
            }
        }
    }
}

@Composable
private fun PlanBody(p: DevicePlan, d: DeviceTurn, onRun: (DevicePlan, Boolean) -> Unit, onAllow: (DevicePlan, List<String>) -> Unit,
                     onUndo: (Long) -> Unit, onOpenClock: (timer: Boolean) -> Unit) {
    val t = LocalTokens.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconDisc(toolIcon(p.tool), toolTint(p.tool, t), 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.summary, style = MaterialTheme.typography.titleMedium)
            p.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted) }
        }
    }
    val r = d.result
    when {
        d.cancelled -> Text("Cancelled. Nothing was changed.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
        d.working -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
            Text("Working on it", style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        r == null -> {
            if (p.tier == Tier.T2) Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Lock, null, tint = t.faint, modifier = Modifier.padding(top = 2.dp).size(14.dp)); Spacer(Modifier.width(6.dp))
                Text("Brain2 opens the app with this filled in. You send it; Brain2 never sends for you.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(actionLabel(p), primary = true) { onRun(p, false) }
                Pill("Cancel") { d.cancelled = true }
            }
        }
        r is DeviceResult.Done -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Check, null, tint = t.ok, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(if (d.undone) "Undone" else r.message, style = MaterialTheme.typography.bodyLarge, color = if (d.undone) t.muted else t.ok)
            }
            if (d.undoFailed) Text("Couldn't undo this: Android didn't allow it. Change it in your phone's settings.",
                style = MaterialTheme.typography.bodyMedium, color = t.danger)
            r.events?.forEach { e ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.fill).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (e.allDay) "All day" else e.start.format(TIME).lowercase(), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = MaterialTheme.typography.bodyLarge)
                        e.place?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted) }
                    }
                }
            }
            r.free?.forEach { (a, b) ->
                Text("${a.format(TIME).lowercase()} – ${b.format(TIME).lowercase()}", style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.ok.copy(alpha = 0.08f)).padding(12.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val id = d.auditId
                if (id != null && r.undo != null && !d.undone) Pill(if (r.undo.kind == "ring") "Stop" else "Undo") { onUndo(id) }
                if (r.clock) Pill(if (r.timer) "Stop it in Clock" else "Change it in Clock") { onOpenClock(r.timer) }
            }
        }
        r is DeviceResult.Opened -> Text(r.message, style = MaterialTheme.typography.bodyMedium, color = t.text)
        r is DeviceResult.NeedsPermission -> {
            Text(r.why, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Allow", primary = true) { onAllow(p, r.permissions) }
                Pill(r.skipLabel) { onRun(p, true) }
            }
        }
        r is DeviceResult.NeedsAccess -> {
            // A switch Android keeps in system settings: open the right page, then try again.
            val ctx = androidx.compose.ui.platform.LocalContext.current
            Text(r.why, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Open settings", primary = true) {
                    val i = Intent(r.settingsAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (r.forPackage) i.data = android.net.Uri.parse("package:" + ctx.packageName)
                    runCatching { ctx.startActivity(i) }
                }
                Pill("Try again") { onRun(p, false) }
            }
        }
        r is DeviceResult.Failed -> Text(r.reason, style = MaterialTheme.typography.bodyMedium, color = t.danger)
        r is DeviceResult.OpenCamera -> Text("Opening the camera. The photo becomes a note.", style = MaterialTheme.typography.bodyMedium)
    }
    Meta(p.engine.label + when (p.tier) { Tier.T0 -> ""; Tier.T1 -> " · asks first"; Tier.T2 -> " · you send" })
}

/**
 * The general agent's answer. The clock and Qwen answer on the phone. Anything that needs today's information
 * gets a web search: the card shows exactly what will be searched (names from the notes hidden unless the user
 * includes them), the user taps Search, and the grounded answer comes back with its numbered sources and Google's
 * Search suggestions, as Google requires.
 */
@Composable
fun GeneralCard(g: GeneralTurn, canUseCloud: Boolean, plan: GeneralAgent.WebPlan?, onSearch: (GeneralAgent.WebPlan) -> Unit, onSearchNotes: () -> Unit) {
    val t = LocalTokens.current
    val r = g.reply ?: return
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (r) {
                is GeneralAgent.Reply.Text -> {
                    Text(r.text, style = MaterialTheme.typography.bodyLarge)
                    Meta(when (r.by) {
                        "clock" -> "From this phone's clock · nothing sent"
                        "agenda" -> "From your to-dos and documents · on this phone"
                        "memory" -> "From your memory, word for word · on this phone"
                        "lookahead" -> "Looked up on the web · names of people hidden"
                        "thinkahead" -> "Thought ahead by the cloud model with your memory · names hidden · in What left this phone"
                        else -> "Answered on this phone · not from your notes"
                    })
                }
                GeneralAgent.Reply.NeedsWeb -> if (g.web == null) Text("That needs today's information from the web.", style = MaterialTheme.typography.bodyLarge)
                is GeneralAgent.Reply.Web -> {}
                is GeneralAgent.Reply.Failed -> Text("I couldn't answer that on this phone. ${r.reason}.", style = MaterialTheme.typography.bodyLarge)
            }
            g.web?.let { w ->
                if (r !is GeneralAgent.Reply.NeedsWeb) Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).height(1.dp).background(t.line))
                when (w) {
                    is GeneralAgent.Reply.Web -> WebAnswer(w)
                    is GeneralAgent.Reply.Failed -> {
                        Text(w.reason + ".", style = MaterialTheme.typography.bodyMedium, color = t.danger)
                        // Still one tap away: the same question in Google, in the phone's browser (the user's own search).
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        Chip(Icons.Outlined.Language, "Search Google in your browser") {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.google.com/search?q=" +
                                android.net.Uri.encode(g.message))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    }
                    else -> {}
                }
            }
            val panel = canUseCloud && app.brain2.agent.general.WEB_SEARCH_AVAILABLE && g.web == null && (r is GeneralAgent.Reply.NeedsWeb || g.webOpen)
            if (panel) WebPanel(g, plan, onSearch)
            if (r !is GeneralAgent.Reply.NeedsWeb && !panel) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The web only for the model's general answers: not the clock, nor answers from the user's own to-dos and memory.
                if (canUseCloud && app.brain2.agent.general.WEB_SEARCH_AVAILABLE && g.web == null && r is GeneralAgent.Reply.Text && r.by !in setOf("clock", "agenda", "memory", "thinkahead", "lookahead"))
                    Chip(Icons.Outlined.Language, "Search the web") { g.webOpen = true }
                if (r !is GeneralAgent.Reply.Text || r.by != "clock") Chip(Icons.Outlined.Search, "Search my notes", onSearchNotes)
            }
        }
    }
}

/** What will be searched, before anything is sent; names from the notes are hidden unless the user includes them. */
@Composable
private fun WebPanel(g: GeneralTurn, plan: GeneralAgent.WebPlan?, onSearch: (GeneralAgent.WebPlan) -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(t.fill).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Brain2 will search the web for", style = MaterialTheme.typography.labelMedium, color = t.muted)
        Text(plan?.let { tokensLinked(it.question, t) } ?: buildAnnotatedString { append("…") }, style = MaterialTheme.typography.bodyLarge)
        plan?.hidden?.takeIf { it.isNotEmpty() }?.let { hidden ->
            Text("${hidden.joinToString { it.second }} ${if (hidden.size == 1) "is" else "are"} in your notes, so Brain2 hides ${if (hidden.size == 1) "it" else "them"}. " +
                "The search may need ${if (hidden.size == 1) "it" else "them"}.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                hidden.forEach { (id, name) -> Chip(Icons.Outlined.Check, "Include $name") { g.include = g.include + id } }
            }
        }
        if (g.webBusy) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
            Text("Searching the web…", style = MaterialTheme.typography.bodySmall, color = t.muted)
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.clip(RoundedCornerShape(50)).background(if (plan != null) t.ink else t.fill2).clickable(role = Role.Button, enabled = plan != null) { plan?.let(onSearch) }
                .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Language, null, tint = t.inkLabel, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text("Search the web", style = MaterialTheme.typography.labelLarge, color = t.inkLabel)
            }
        }
        Text("Sends only this question, today's date and your time zone. Nothing from your notes.", style = MaterialTheme.typography.labelSmall, color = t.faint)
    }
}

/** The grounded answer: numbers link to the sources, then the sources, then Google's Search suggestions. */
@Composable
private fun WebAnswer(w: GeneralAgent.Reply.Web) {
    val t = LocalTokens.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun open(uri: String?) { uri?.let { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }
    val text = buildAnnotatedString {
        var i = 0
        Regex("\\[(\\d+)]").findAll(w.text).forEach { m ->
            append(w.text.substring(i, m.range.first))
            val src = w.sources.getOrNull(m.groupValues[1].toInt() - 1)
            val style = androidx.compose.ui.text.TextLinkStyles(SpanStyle(color = t.link, fontWeight = FontWeight.SemiBold))
            if (src?.uri != null) withLink(androidx.compose.ui.text.LinkAnnotation.Url(src.uri, style)) { append(m.value) }
            else withStyle(SpanStyle(color = t.link)) { append(m.value) }
            i = m.range.last + 1
        }
        append(w.text.substring(i))
    }
    Text(text, style = MaterialTheme.typography.bodyLarge)
    if (w.sources.isNotEmpty()) {
        Text("Sources", style = MaterialTheme.typography.labelMedium, color = t.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            w.sources.take(6).forEachIndexed { i, s ->
                Text("${i + 1}  ${s.domain ?: s.title}", style = MaterialTheme.typography.labelMedium, color = t.text, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill).clickable(role = Role.Button) { open(s.uri) }.padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }
    }
    w.widget?.let { SearchSuggestions(it) }
    Meta("Searched the web in the cloud · names hidden · listed in What left this phone")
}

/** Google's Search suggestions (required with grounded answers), shown as Google renders them; taps open the browser. */
@Composable
private fun SearchSuggestions(html: String) {
    androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxWidth(), factory = { c ->
        android.webkit.WebView(c).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
            settings.javaScriptEnabled = false
            webViewClient = object : android.webkit.WebViewClient() {
                override fun shouldOverrideUrlLoading(v: android.webkit.WebView, req: android.webkit.WebResourceRequest): Boolean {
                    runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, req.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; return true
                }
            }
            loadDataWithBaseURL("https://www.google.com", html, "text/html", "utf-8", null)
        }
    })
}

private val NAME_TOKEN = Regex("\\[(?:PERSON|PLACE|ORG|PROJECT|HEALTH|THING|NAME|EMAIL|URL|CARD|PHONE|POSTCODE|ADDRESS|NUMBER)_\\d+]")

/** The question as it will leave the phone, with hidden names marked. */
private fun tokensLinked(s: String, t: Brain2Tokens) = buildAnnotatedString {
    var i = 0
    NAME_TOKEN.findAll(s).forEach { m ->
        append(s.substring(i, m.range.first))
        withStyle(SpanStyle(color = t.link, fontWeight = FontWeight.SemiBold, background = t.link.copy(alpha = 0.10f))) { append(m.value) }
        i = m.range.last + 1
    }
    append(s.substring(i))
}

@Composable
private fun Meta(s: String) = Text(s, style = MaterialTheme.typography.labelSmall, color = LocalTokens.current.faint)

@Composable
private fun Pill(label: String, primary: Boolean = false, onClick: () -> Unit) {
    val t = LocalTokens.current
    Text(label, style = MaterialTheme.typography.labelLarge, color = if (primary) t.inkLabel else t.text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (primary) t.ink else t.fill).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp))
}

@Composable
private fun Chip(icon: ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(t.fill).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = t.text, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
