package app.brain2.live

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import app.brain2.AppGraph
import app.brain2.chat.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val Night = Color(0xFF0A121D)
private val QuietText = Color(0xFFACBFCB)
private val LivePanel = Color(0xFF192936)

/** Hands-free voice and camera using the same conversation as Ask. */
@Composable
fun LiveScreen(graph: AppGraph, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val chat = viewModel { ChatViewModel(graph) }
    var preview by remember { mutableStateOf<PreviewView?>(null) }

    val session = remember {
        LiveSession(
            scope = scope,
            cacheDir = ctx.cacheDir,
            omni = graph.ai.omni,
            answer = { said -> answerThroughAsk(chat, said) },
            look = { said, picture -> lookAt(graph, said, picture) },
            frame = { withContext(Dispatchers.Main) { preview?.bitmap } },
        )
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) session.start() else {
            Toast.makeText(ctx, "Allow microphone access to use Live.", Toast.LENGTH_LONG).show()
            onClose()
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        session.cameraOn = ok
        if (!ok) Toast.makeText(ctx, "Camera access is off. You can keep talking.", Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(Unit) {
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) session.start()
        else mic.launch(Manifest.permission.RECORD_AUDIO)
    }
    DisposableEffect(Unit) { onDispose { session.stop() } }

    val window = LocalActivity.current?.window
    val view = LocalView.current
    DisposableEffect(window, view) {
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        val wasLightStatus = bars?.isAppearanceLightStatusBars ?: false
        val wasLightNav = bars?.isAppearanceLightNavigationBars ?: false
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            bars?.isAppearanceLightStatusBars = wasLightStatus
            bars?.isAppearanceLightNavigationBars = wasLightNav
        }
    }

    LiveContent(state = session.state, problem = session.problem, micLevel = { session.level },
        lines = session.lines, cameraOn = session.cameraOn, onMute = session::toggleMute, onInterrupt = session::interrupt,
        onEnd = { session.stop(); onClose() }, onCamera = {
            when {
                session.cameraOn -> session.cameraOn = false
                ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> session.cameraOn = true
                else -> camera.launch(Manifest.permission.CAMERA)
            }
        }) { modifier ->
        LiveCamera(modifier, onPreview = { preview = it }, onUnavailable = {
            session.cameraOn = false
            Toast.makeText(ctx, "Camera unavailable. You can keep talking.", Toast.LENGTH_LONG).show()
        })
    }
}

@Composable
internal fun LiveContent(
    state: LiveState, problem: String?, micLevel: () -> Float, lines: List<LiveLine>, cameraOn: Boolean,
    onMute: () -> Unit, onInterrupt: () -> Unit, onEnd: () -> Unit, onCamera: () -> Unit,
    cameraView: @Composable (Modifier) -> Unit,
) {
    val ready = state != LiveState.STARTING && state != LiveState.STOPPED
    val canInterrupt = state == LiveState.THINKING || state == LiveState.SPEAKING
    val muted = state == LiveState.MUTED
    val listening = state == LiveState.LISTENING || state == LiveState.HEARING

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF102332), Night, Night)))
        .systemBarsPadding().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Nodel Live", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.semantics { heading() })
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, null, tint = LiveAqua, modifier = Modifier.size(14.dp))
                Text("On device", style = MaterialTheme.typography.labelMedium, color = QuietText)
            }
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth > 460.dp && maxWidth > maxHeight
            val cameraHeight = (maxHeight * 0.32f).coerceAtMost(220.dp)
            val face: @Composable (Modifier) -> Unit = { modifier ->
                LiveFace(state, problem, micLevel, modifier, enabled = ready,
                    action = when { canInterrupt -> "Interrupt reply"; muted -> "Unmute microphone"; else -> "Mute microphone" },
                    onTap = { if (canInterrupt) onInterrupt() else onMute() })
            }
            if (wide && (cameraOn || lines.isNotEmpty())) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    face(Modifier.weight(1f).fillMaxSize())
                    Column(Modifier.weight(1f).fillMaxSize()) {
                        if (cameraOn) cameraView(Modifier.fillMaxWidth().weight(1f))
                        if (lines.isNotEmpty()) Transcript(lines, Modifier.fillMaxWidth().weight(1f))
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    face(Modifier.fillMaxWidth().weight(if (cameraOn) 0.85f else 1.35f))
                    if (cameraOn) cameraView(Modifier.fillMaxWidth().height(cameraHeight))
                    if (lines.isNotEmpty()) Transcript(lines, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }

        Row(Modifier.widthIn(max = 448.dp).fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
            LiveButton(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, if (muted) "Unmute" else "Mute",
                enabled = ready, fill = if (listening) LiveAqua else LivePanel,
                ink = if (listening) Night else Color.White, onClick = onMute)
            LiveButton(if (cameraOn) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff,
                "Camera", action = if (cameraOn) "Turn camera off" else "Turn camera on",
                status = if (cameraOn) "On" else "Off",
                enabled = ready, fill = if (cameraOn) LiveAqua else LivePanel,
                ink = if (cameraOn) Night else Color.White, onClick = onCamera)
            LiveButton(Icons.Outlined.Stop, "Stop", action = "Interrupt reply", enabled = canInterrupt, onClick = onInterrupt)
            LiveButton(Icons.Outlined.Close, "End", action = "End live mode", fill = Color(0xFF442B35), ink = Color(0xFFFFBBC5), onClick = onEnd)
        }
    }
}

@Composable
private fun LiveFace(state: LiveState, problem: String?, level: () -> Float, modifier: Modifier,
                     enabled: Boolean, action: String, onTap: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f, fill = false).size(width = 228.dp, height = 164.dp).clip(RoundedCornerShape(32.dp))
            .semantics { contentDescription = "Nodel's eyes" }
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = action, onClick = onTap),
            contentAlignment = Alignment.Center) {
            LiveMascot(state, level, Modifier.fillMaxSize())
        }
        Text(problem ?: when (state) {
            LiveState.STARTING -> "Starting…"
            LiveState.LISTENING -> "Listening"
            LiveState.HEARING -> "Hearing you"
            LiveState.THINKING -> "Thinking"
            LiveState.SPEAKING -> "Speaking"
            LiveState.MUTED -> "Microphone muted"
            LiveState.STOPPED -> "Session stopped"
        }, color = if (problem != null) Color(0xFFFFBBC5) else Color.White, style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (enabled) Text(when (state) {
            LiveState.MUTED -> "Tap the eyes to unmute"
            LiveState.THINKING, LiveState.SPEAKING -> "Tap the eyes to interrupt"
            else -> "Pause when you’re ready for an answer"
        }, color = QuietText, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Transcript(lines: List<LiveLine>, modifier: Modifier) {
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) {
        // Stable keys hold the reading position. Follow the conversation only at its newest edge.
        if (!list.isScrollInProgress && list.firstVisibleItemIndex <= 1 && list.firstVisibleItemScrollOffset == 0)
            list.scrollToItem(0)
    }
    LazyColumn(modifier, state = list, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.Bottom),
        contentPadding = PaddingValues(vertical = 10.dp)) {
        items(count = lines.size, key = { index -> lines.lastIndex - index }) { index ->
            val line = lines[lines.lastIndex - index]
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (line.fromUser) LivePanel else Color(0xFF112B30))
                .padding(horizontal = 14.dp, vertical = 9.dp)) {
                Text(if (line.fromUser) "You" else "Nodel", style = MaterialTheme.typography.labelMedium,
                    color = if (line.fromUser) QuietText else LiveAqua)
                Text(line.text, style = MaterialTheme.typography.bodyLarge, color = Color.White)
            }
        }
    }
}

@Composable
private fun LiveButton(icon: ImageVector, label: String, action: String = label, status: String? = null, enabled: Boolean = true,
                       fill: Color = LivePanel, ink: Color = Color.White, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).semantics { if (status != null) stateDescription = status }
        .clickable(enabled = enabled, role = Role.Button,
        onClickLabel = action, onClick = onClick).padding(horizontal = 3.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(48.dp).background(if (enabled) fill else Color(0xFF17222C), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (enabled) ink else Color(0xFF7F909F), modifier = Modifier.size(22.dp))
        }
        Text(label, color = if (enabled) Color.White else QuietText, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * Sends [said] through Ask's conversation, as if typed there, and waits for its answer (at most two minutes).
 *
 * @return The spoken form of whatever answered it (see [LiveReplies.spoken]).
 */
private suspend fun answerThroughAsk(chat: ChatViewModel, said: String): String = withContext(Dispatchers.Main) {
    if (!chat.ask(said)) return@withContext "I'm still working on the last one."
    val turn = chat.turns.last()
    withTimeoutOrNull(120_000) { snapshotFlow { turn.busy }.first { !it } } ?: return@withContext "That's taking a while. It's on the Ask screen."
    LiveReplies.spoken(turn)
}

/** A question about the camera's picture, answered by LFM3-Omni in a sentence or two. */
private suspend fun lookAt(graph: AppGraph, said: String, picture: Bitmap): String? = runCatching {
    graph.ai.omni.ask(picture, "$said\nAnswer in one or two short sentences, as you would say them out loud.", null, 160, 512).first
}.getOrNull()?.takeIf { it.isNotBlank() }
