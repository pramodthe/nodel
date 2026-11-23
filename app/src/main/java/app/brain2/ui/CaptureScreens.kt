package app.brain2.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.brain2.AppGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

val MOODS = listOf("calm", "happy", "tired", "anxious", "low")

/** Date chip with back-dating (R1.3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateMoodRow(date: LocalDate, onDate: (LocalDate) -> Unit, mood: String?, onMood: (String?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AssistChip(onClick = { picking = true }, label = { Text(dayLabel(date.toString())) },
            leadingIcon = { Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(18.dp)) })
        MOODS.forEach { m -> FilterChip(selected = mood == m, onClick = { onMood(if (mood == m) null else m) }, label = { Text(m) }) }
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
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("New note") },
            navigationIcon = { IconButton(onClick = { onDone(null) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
            actions = {
                Button(enabled = text.isNotBlank(), onClick = {
                    scope.launch { onDone(graph.notes.addText(text, date, mood)) }
                }, modifier = Modifier.padding(end = 8.dp)) { Text("Keep") }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DateMoodRow(date, { date = it }, mood, { mood = it })
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                placeholder = { Text("What happened? Who did you see? What do you need to remember?") },
                modifier = Modifier.fillMaxWidth().weight(1f), textStyle = MaterialTheme.typography.bodyLarge,
            )
            PrivacyNote()
        }
    }
}

@Composable
fun PrivacyNote() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(6.dp))
        Text("No titles, folders or tags needed. Organised on this phone by Qwen on the NPU.",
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

    Scaffold(topBar = {
        TopAppBar(title = { Text("Voice note") },
            navigationIcon = { IconButton(onClick = { graph.recorder.stop(); onDone(null) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.padding(pad).padding(24.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            DateMoodRow(date, { date = it }, mood, { mood = it })
            Spacer(Modifier.weight(1f))
            val pulse by animateFloatAsState(if (phase == "recording") 1f + level * 0.6f else 1f, label = "pulse")
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(200.dp)) {
                Box(Modifier.size(140.dp).scale(pulse).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer))
                IconButton(
                    enabled = hasMic && phase in setOf("idle", "recording", "error"),
                    onClick = { if (phase == "recording") stop() else start() },
                    modifier = Modifier.size(104.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                ) {
                    Icon(if (phase == "recording") Icons.Outlined.Stop else Icons.Outlined.Mic,
                        if (phase == "recording") "Stop" else "Record", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(48.dp))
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
            Text("The audio never leaves your phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
