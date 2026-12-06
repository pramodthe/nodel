package app.brain2.live

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.StopCircle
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import app.brain2.AppGraph
import app.brain2.chat.ChatViewModel
import app.brain2.core.ui.LocalTokens
import app.brain2.home.Mascot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Live mode's screen: talk to Nodel hands-free, with the camera if you like (see [LiveSession]). What you say goes
 * through Ask's own conversation, so it appears there too, with any card that needs a tap (a confirmation, a meal to
 * log).
 *
 * The layout here is deliberately plain: a working first version (status, the mascot, the camera's picture, the
 * conversation, and mute / camera / stop / close buttons) for a designer to restyle. Everything it shows comes from
 * [LiveSession]'s state, so a new design needs no changes to the session.
 */
@Composable
fun LiveScreen(graph: AppGraph, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val t = LocalTokens.current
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
        if (ok) session.start() else onClose()
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> session.cameraOn = ok }
    LaunchedEffect(Unit) {
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) session.start()
        else mic.launch(Manifest.permission.RECORD_AUDIO)
    }
    DisposableEffect(Unit) { onDispose { session.stop() } }

    val listState = rememberLazyListState()
    LaunchedEffect(session.lines.size) { if (session.lines.isNotEmpty()) listState.animateScrollToItem(session.lines.size - 1) }

    Column(Modifier.fillMaxSize().background(t.canvas).systemBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Live", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(12.dp))
        Mascot(if (session.cameraOn) 64.dp else 120.dp, thinking = session.state == LiveState.THINKING)
        Spacer(Modifier.height(12.dp))
        if (session.cameraOn) {
            val owner = LocalLifecycleOwner.current
            AndroidView(
                factory = { c ->
                    PreviewView(c).also { view ->
                        preview = view
                        val future = ProcessCameraProvider.getInstance(c)
                        future.addListener({
                            val provider = future.get()
                            val p = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                            provider.unbindAll()
                            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, p)
                        }, ContextCompat.getMainExecutor(c))
                    }
                },
                onRelease = { ProcessCameraProvider.getInstance(ctx).get().unbindAll(); preview = null },
                modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(20.dp)),
            )
            Spacer(Modifier.height(12.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(session.lines) { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.fromUser) Arrangement.End else Arrangement.Start) {
                    Text(line.text, style = MaterialTheme.typography.bodyLarge, color = if (line.fromUser) t.inkLabel else t.text,
                        modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp))
                            .background(if (line.fromUser) t.ink else t.card).padding(horizontal = 14.dp, vertical = 10.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(session.problem ?: statusText(session.state), style = MaterialTheme.typography.labelLarge,
            color = if (session.problem != null) t.danger else t.link,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        // The microphone's level, so the user can see Nodel hears them.
        Box(Modifier.padding(top = 6.dp).fillMaxWidth(0.5f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(t.fill)) {
            Box(Modifier.fillMaxWidth(if (session.state == LiveState.MUTED) 0f else session.level).height(4.dp).background(t.link))
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            LiveButton(if (session.state == LiveState.MUTED) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                if (session.state == LiveState.MUTED) "Unmute" else "Mute") { session.toggleMute() }
            LiveButton(if (session.cameraOn) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam,
                if (session.cameraOn) "Turn the camera off" else "Turn the camera on") {
                when {
                    session.cameraOn -> session.cameraOn = false
                    ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> session.cameraOn = true
                    else -> camera.launch(Manifest.permission.CAMERA)
                }
            }
            if (session.state == LiveState.SPEAKING || session.state == LiveState.THINKING)
                LiveButton(Icons.Outlined.StopCircle, "Stop") { session.interrupt() }
            LiveButton(Icons.Outlined.Close, "End live mode", danger = true) { session.stop(); onClose() }
        }
    }
}

@Composable
private fun LiveButton(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.size(56.dp).clip(CircleShape).background(if (danger) t.dangerBg else t.card)
        .clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (danger) t.danger else t.text, modifier = Modifier.size(24.dp))
    }
}

private fun statusText(s: LiveState) = when (s) {
    LiveState.STARTING -> "Starting…"
    LiveState.LISTENING -> "Listening…"
    LiveState.HEARING -> "Hearing you…"
    LiveState.THINKING -> "Thinking…"
    LiveState.SPEAKING -> "Speaking…"
    LiveState.MUTED -> "Muted"
    LiveState.STOPPED -> "Stopped"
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
