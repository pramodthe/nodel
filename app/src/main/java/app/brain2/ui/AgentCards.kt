package app.brain2.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.brain2.agent.GeneralAgent
import app.brain2.agent.device.DevicePlan
import app.brain2.agent.device.DeviceResult
import app.brain2.agent.device.DeviceTool
import app.brain2.agent.device.Engine
import app.brain2.agent.device.Tier
import app.brain2.agent.device.Understanding
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A stored item found for a request: thumbnail, what it is and why it was chosen, the matching words, and actions. */
@Composable
fun DocResultCard(d: app.brain2.retrieval.FoundDoc, onOpen: () -> Unit, onAddToCalendar: () -> Unit) {
    val t = LocalTokens.current
    Row(verticalAlignment = Alignment.Top) {
        Spacer(Modifier.width(38.dp))
        Column(Modifier.widthIn(max = 330.dp).softCard(t).clickable(onClick = onOpen).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                DocThumb(d)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(d.title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    Text(d.why, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2)
                    listOfNotNull(d.merchant, d.total).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · "), style = MaterialTheme.typography.labelMedium) }
                }
            }
            if (d.snippet.isNotBlank()) Text(highlightWords(d.snippet, d.matched, t.highlight), style = MaterialTheme.typography.bodySmall, color = t.text, maxLines = 3,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.fill).padding(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Open", primary = true, onClick = onOpen)
                d.appointmentAt?.takeIf { it.isAfter(java.time.LocalDateTime.now()) }?.let { at ->
                    Pill("Add ${d.appointmentWhat?.lowercase() ?: "it"} to calendar · ${at.format(DateTimeFormatter.ofPattern("d MMM", Locale.UK))}, ${at.format(TIME).lowercase()}", onClick = onAddToCalendar)
                }
            }
        }
    }
}

@Composable
private fun DocThumb(d: app.brain2.retrieval.FoundDoc) {
    val t = LocalTokens.current
    val bmp by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, d.mediaPath) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            d.mediaPath?.let { p -> runCatching {
                if (d.kind == app.brain2.data.Note.Kind.DOCUMENT) app.brain2.capture.PdfPages.render(java.io.File(p), 0, 320)
                else app.brain2.pipeline.OcrWorker.loadBitmap(java.io.File(p), 320)
            }.getOrNull() }
        }
    }
    Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(t.fill), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) androidx.compose.foundation.Image(b.asImageBitmap(), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(64.dp))
        else Icon(if (d.kind == app.brain2.data.Note.Kind.VOICE) Icons.Outlined.MusicNote else Icons.Outlined.Description, null, tint = t.muted)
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

/** A device turn in the conversation: what was understood, and what happened. */
class DeviceTurn(val request: String) {
    var understanding by mutableStateOf<Understanding?>(null)
    var result by mutableStateOf<DeviceResult?>(null)
    var auditId by mutableStateOf<Long?>(null)
    var undone by mutableStateOf(false)
    var working by mutableStateOf(false)
    var cancelled by mutableStateOf(false)
}

/** A general-agent turn: the on-device answer, and the cloud answer if the user asked for it. */
class GeneralTurn(val message: String) {
    var reply by mutableStateOf<GeneralAgent.Reply?>(null)
    var cloud by mutableStateOf<GeneralAgent.Reply?>(null)
    var cloudBusy by mutableStateOf(false)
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
    else -> "Do it"
}

@Composable
fun DeviceCard(
    d: DeviceTurn, canUseCloud: Boolean,
    onRun: (DevicePlan, Boolean) -> Unit, onAllow: (DevicePlan, List<String>) -> Unit, onUndo: (Long) -> Unit,
    onCloud: () -> Unit, onSearchNotes: () -> Unit, onOpenClock: () -> Unit,
) {
    val t = LocalTokens.current
    val u = d.understanding ?: return
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.widthIn(max = 330.dp).softCard(t).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        if (canUseCloud) Chip(Icons.Outlined.Cloud, "Try in the cloud, names hidden", onCloud)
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
                     onUndo: (Long) -> Unit, onOpenClock: () -> Unit) {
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
                if (id != null && r.undo != null && !d.undone) Pill("Undo") { onUndo(id) }
                if (r.clock) Pill("Open Clock") { onOpenClock() }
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
        r is DeviceResult.Failed -> Text(r.reason, style = MaterialTheme.typography.bodyMedium, color = t.danger)
        r is DeviceResult.OpenCamera -> Text("Opening the camera. The photo becomes a note.", style = MaterialTheme.typography.bodyMedium)
    }
    Meta(p.engine.label + when (p.tier) { Tier.T0 -> ""; Tier.T1 -> " · asks first"; Tier.T2 -> " · you send" })
}

@Composable
fun GeneralCard(g: GeneralTurn, canUseCloud: Boolean, onCloud: () -> Unit, onSearchNotes: () -> Unit) {
    val t = LocalTokens.current
    val r = g.reply ?: return
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.widthIn(max = 330.dp).softCard(t).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (r) {
                is GeneralAgent.Reply.Text -> Text(r.text, style = MaterialTheme.typography.bodyLarge)
                is GeneralAgent.Reply.Failed -> Text("I couldn't answer that on this phone. ${r.reason}.", style = MaterialTheme.typography.bodyLarge)
            }
            Meta("Answered on this phone · not from your notes")
            g.cloud?.let { c ->
                Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).size(1.dp).background(t.line))
                when (c) {
                    is GeneralAgent.Reply.Text -> Text(c.text, style = MaterialTheme.typography.bodyLarge)
                    is GeneralAgent.Reply.Failed -> Text(c.reason + ".", style = MaterialTheme.typography.bodyMedium, color = t.danger)
                }
                Meta("Cloud model (Fireworks) · names hidden · listed in What left this phone")
            }
            if (g.cloudBusy) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                Text("Asking the cloud model", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canUseCloud && g.cloud == null && !g.cloudBusy) Chip(Icons.Outlined.Cloud, "Ask the cloud model", onCloud)
                Chip(Icons.Outlined.Search, "Search my notes", onSearchNotes)
            }
        }
    }
}

@Composable
private fun Meta(s: String) = Text(s, style = MaterialTheme.typography.labelSmall, color = LocalTokens.current.faint)

@Composable
private fun Pill(label: String, primary: Boolean = false, onClick: () -> Unit) {
    val t = LocalTokens.current
    Text(label, style = MaterialTheme.typography.labelLarge, color = if (primary) t.inkLabel else t.text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (primary) t.ink else t.fill).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp))
}

@Composable
private fun Chip(icon: ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(t.fill).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = t.text, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * Live voice input for the assistant: the platform's on-device recogniser (nothing leaves the phone), partial words
 * shown as you speak, the final text sent as a message.
 */
class VoiceInput(private val context: Context, private val onPartial: (String) -> Unit, private val onFinal: (String) -> Unit,
                 private val onError: (String) -> Unit) {
    var listening by mutableStateOf(false)
        private set
    private var rec: SpeechRecognizer? = null

    fun start() {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) { onError("On-device speech recognition isn't available on this phone."); return }
        stop()
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { listening = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(type: Int, p: Bundle?) {}
            override fun onError(error: Int) {
                listening = false; release()
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT && error != SpeechRecognizer.ERROR_CLIENT)
                    onError("I couldn't hear that (error $error).")
            }
            override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial) }
            override fun onResults(b: Bundle?) {
                listening = false
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onFinal)
                release()
            }
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
        listening = true
    }

    fun stop() { rec?.stopListening() }
    fun release() { rec?.destroy(); rec = null; listening = false }
}
