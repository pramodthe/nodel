package app.brain2.capture

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.brain2.AppGraph
import app.brain2.core.ui.CardRadius
import app.brain2.core.ui.ChoicePill
import app.brain2.core.ui.Fur
import app.brain2.core.ui.InkPill
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.SubpageBar
import app.brain2.core.ui.WordsStyle
import app.brain2.core.ui.pageWash
import app.brain2.notes.dayLabel
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val MOODS = listOf("calm", "happy", "tired", "anxious", "low")

/** Date chip with back-dating (R1.3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateMoodRow(date: LocalDate, onDate: (LocalDate) -> Unit, mood: String?, onMood: (String?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val t = LocalTokens.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(t.card).clickable(role = Role.Button, onClickLabel = "Change the date") { picking = true }
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CalendarMonth, null, tint = t.link, modifier = Modifier.size(16.dp)); Spacer(Modifier.size(6.dp))
            Text(dayLabel(date.toString()), style = MaterialTheme.typography.labelLarge)
        }
        MOODS.forEach { m -> ChoicePill(m.replaceFirstChar { it.uppercase() }, mood == m) { onMood(if (mood == m) null else m) } }
    }
    if (picking) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= System.currentTimeMillis()
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    picking = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WriteScreen(graph: AppGraph, onDone: (Long?) -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var mood by remember { mutableStateOf<String?>(null) }
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize().pageWash(t, Fur.notes).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SubpageBar("New note", onBack = { onDone(null) }) {
            InkPill("Keep", enabled = text.isNotBlank()) { scope.launch { onDone(graph.notes.addText(text, date, mood)) } }
        }
        DateMoodRow(date, { date = it }, mood, { mood = it })
        // A page to write on: white, no box around it, the words in the note's own type.
        Box(Modifier.fillMaxWidth().weight(1f).clip(CardRadius).background(t.card).padding(20.dp)) {
            if (text.isEmpty()) Text("What happened? Who did you see? What do you need to remember?", style = WordsStyle.copy(fontSize = 18.sp, lineHeight = 26.sp), color = t.faint)
            androidx.compose.foundation.text.BasicTextField(text, { text = it }, textStyle = WordsStyle.copy(fontSize = 18.sp, lineHeight = 26.sp, color = t.text),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(t.link), modifier = Modifier.fillMaxSize())
        }
        PrivacyNote()
        Spacer(Modifier.size(4.dp))
    }
}

@Composable
fun PrivacyNote() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(6.dp))
        Text("No titles, folders or tags needed. Organised on this phone.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Voice capture (R2): record → keep audio → on-device transcription → queued for extraction. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceScreen(graph: AppGraph, onDone: (Long?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var hasMic by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasMic = it }
    var phase by remember { mutableStateOf("idle") }          // idle | recording | transcribing | error
    var level by remember { mutableFloatStateOf(0f) }
    var startedAt by remember { mutableLongStateOf(0L) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var file by remember { mutableStateOf<File?>(null) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var mood by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var recJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    LaunchedEffect(Unit) { if (!hasMic) ask.launch(Manifest.permission.RECORD_AUDIO) }
    LaunchedEffect(phase) { while (phase == "recording") { elapsed = System.currentTimeMillis() - startedAt; delay(200) } }
    DisposableEffect(Unit) { onDispose { graph.recorder.stop() } }

    fun start() {
        val f = graph.recorder.newFile(); file = f
        startedAt = System.currentTimeMillis(); phase = "recording"
        recJob = scope.launch { graph.recorder.record(f) { level = it } }
    }
    fun stop() {
        graph.recorder.stop(); phase = "transcribing"
        scope.launch {
            recJob?.join()
            try { onDone(graph.notes.addVoice(file!!, date, mood)) }
            catch (e: Exception) { error = e.message; phase = "error" }
        }
    }

    val t = LocalTokens.current
    Box(Modifier.fillMaxSize().pageWash(t, Fur.you)) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            SubpageBar("Voice note", onBack = { graph.recorder.stop(); onDone(null) })
            DateMoodRow(date, { date = it }, mood, { mood = it })
            Spacer(Modifier.weight(1f))
            val pulse by animateFloatAsState(if (phase == "recording") 1f + level * 0.6f else 1f, label = "pulse")
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(200.dp)) {
                Box(Modifier.size(140.dp).scale(pulse).clip(CircleShape).background(if (phase == "recording") t.danger.copy(alpha = 0.14f) else t.violet.copy(alpha = 0.12f)))
                IconButton(
                    enabled = hasMic && phase in setOf("idle", "recording", "error"),
                    onClick = { if (phase == "recording") stop() else start() },
                    modifier = Modifier.size(104.dp).clip(CircleShape).background(if (phase == "recording") t.danger else t.ink),
                ) {
                    Icon(if (phase == "recording") Icons.Outlined.Stop else Icons.Outlined.Mic,
                        if (phase == "recording") "Stop" else "Record", tint = t.inkLabel, modifier = Modifier.size(48.dp))
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                when (phase) {
                    "recording" -> "%d:%02d".format(elapsed / 60_000, (elapsed / 1000) % 60)
                    "transcribing" -> "Transcribing on this phone…"
                    "error" -> "Couldn't transcribe: $error\nYour audio is saved."
                    else -> if (hasMic) "Tap to start talking" else "Brain2 needs the microphone to record"
                },
                style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(1f))
            Text("The recording never leaves your phone.", style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(bottom = 16.dp))
        }
    }
}
