package app.brain2.live

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.brain2.AppGraph
import app.brain2.chat.ChatViewModel
import app.brain2.core.ui.LocalTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The visor stays mounted in Ask. Its microphone, camera and answering jobs belong to a single expanded session. */
@Composable
internal fun ChatWithVisor(graph: AppGraph, chat: ChatViewModel, live: Boolean, onStart: () -> Unit,
                           onEnd: () -> Unit, typing: Boolean = false, busy: Boolean = false, answered: Long? = null,
                           empty: Boolean = false, status: String? = null, onBack: () -> Unit = onEnd,
                           header: @Composable () -> Unit = {}, chatContent: @Composable ColumnScope.(LiveSession?, Dp) -> Unit) {
    val ctx = LocalContext.current
    var preview by remember { mutableStateOf<PreviewView?>(null) }
    val session = if (live) {
        val scope = rememberCoroutineScope()
        remember(graph, chat) {
            LiveSession(scope, ctx.cacheDir, graph.ai.omni,
                answer = { said -> answerThroughAsk(chat, said) },
                look = { said, picture ->
                    if (chat.busy) null else lookAt(graph, said, picture)?.also { reply -> chat.recordCameraReply(said, reply) }
                },
                frame = { withContext(Dispatchers.Main) { preview?.bitmap } })
        }
    } else null

    val mic = Manifest.permission.RECORD_AUDIO
    val cam = Manifest.permission.CAMERA
    fun granted(permission: String) = ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    fun begin(current: LiveSession) {
        current.cameraOn = granted(cam)
        if (!granted(mic) && !current.cameraOn) {
            Toast.makeText(ctx, "Allow the camera or microphone to start Live.", Toast.LENGTH_LONG).show()
            onEnd()
            return
        }
        current.start(microphoneAllowed = granted(mic))
        if (!current.cameraOn && current.state != LiveState.STOPPED)
            Toast.makeText(ctx, "Camera is off. You can still talk to Nodel.", Toast.LENGTH_SHORT).show()
    }
    val startPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (session != null) begin(session)
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) session?.start() else if (session != null)
            Toast.makeText(ctx, "Microphone access is off.", Toast.LENGTH_SHORT).show()
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        session?.cameraOn = ok
        if (!ok && session != null) Toast.makeText(ctx, "Camera access is off.", Toast.LENGTH_SHORT).show()
    }
    if (session != null) {
        LaunchedEffect(session) {
            val missing = listOf(mic, cam).filterNot(::granted)
            if (missing.isEmpty()) begin(session) else startPermissions.launch(missing.toTypedArray())
        }
        DisposableEffect(session) { onDispose { session.stop() } }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onEnd() }
    }

    // A new answer makes the eyes smile for a moment.
    var smiling by remember { mutableStateOf(false) }
    LaunchedEffect(answered) { if (answered != null) { smiling = true; kotlinx.coroutines.delay(1_400); smiling = false } }
    val mood = when {
        session != null -> when (session.state) {
            LiveState.STARTING -> VisorMood.STARTING
            LiveState.LISTENING -> VisorMood.LISTENING
            LiveState.HEARING -> VisorMood.HEARING
            LiveState.THINKING -> VisorMood.THINKING
            LiveState.SPEAKING -> VisorMood.SPEAKING
            LiveState.MUTED, LiveState.STOPPED -> VisorMood.MUTED
        }
        busy -> VisorMood.THINKING
        smiling -> VisorMood.HAPPY
        typing -> VisorMood.TYPING
        else -> VisorMood.IDLE
    }
    // At rest the visor is small, in the middle of the header; in Live it grows in place into a wide visor over the top of
    // the conversation, which scrolls behind its glass. Back floats over it then.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val headerHeight = 64.dp
        val short = maxHeight < 420.dp
        val wide = (maxWidth - 24.dp).coerceAtMost(520.dp)
        val ratio = when { session?.cameraOn == true -> 0.62f; else -> 0.547f }
        val spring = spring<Dp>(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)
        val width by animateDpAsState(if (live) (if (short) wide * 0.6f else wide) else SMALL_VISOR, spring, label = "Visor width")
        val height by animateDpAsState(if (live) (if (short) wide * 0.6f else wide) * ratio else SMALL_VISOR * 0.46f, spring, label = "Visor height")
        val top by animateDpAsState(if (live) 4.dp else (headerHeight - SMALL_VISOR * 0.46f) / 2, spring, label = "Visor top")
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(headerHeight)) { header() }
            chatContent(session, (top + height + 8.dp - headerHeight).coerceAtLeast(0.dp))
            if (session != null) {
                LiveControls(session.state, session.problem, session.cameraOn,
                    onMute = { if (granted(mic)) session.toggleMute() else micPermission.launch(mic) }, onInterrupt = session::interrupt, onEnd = onEnd,
                    onCamera = {
                        when {
                            session.cameraOn -> session.cameraOn = false
                            granted(cam) -> session.cameraOn = true
                            else -> cameraPermission.launch(cam)
                        }
                    })
            }
        }
        ChatVisor(live, mood, { session?.level ?: 0f }, cameraOn = session?.cameraOn == true, streaming = preview != null,
            status = status,
            onTap = {
                // In Live a tap stops Nodel's reply, or mutes and unmutes; End and Back leave Live.
                when {
                    session == null -> onStart()
                    session.state == LiveState.THINKING || session.state == LiveState.SPEAKING -> session.interrupt()
                    granted(mic) -> session.toggleMute()
                    else -> micPermission.launch(mic)
                }
            },
            modifier = Modifier.align(Alignment.TopCenter).offset(y = top).size(width, height)) { modifier ->
            if (session != null) LiveCamera(modifier, onPreview = { preview = it }, onUnavailable = {
                session.cameraOn = false
                Toast.makeText(ctx, "Camera unavailable. You can keep talking.", Toast.LENGTH_LONG).show()
            })
        }
        if (live) Box(Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 8.dp)) {
            app.brain2.core.ui.RoundButton(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
        }
    }
}

/** The visor's width at rest, in the header. */
private val SMALL_VISOR = 112.dp

@Composable
internal fun LiveControls(state: LiveState, problem: String?, cameraOn: Boolean,
                                 onMute: () -> Unit, onInterrupt: () -> Unit, onEnd: () -> Unit, onCamera: () -> Unit) {
    val t = LocalTokens.current
    val active = state != LiveState.STARTING && state != LiveState.STOPPED
    val interruptible = state == LiveState.THINKING || state == LiveState.SPEAKING
    val muted = state == LiveState.MUTED
    val status = problem ?: when (state) {
        LiveState.STARTING -> "Starting Live…"
        LiveState.LISTENING -> "Listening"
        LiveState.HEARING -> "Hearing you"
        LiveState.THINKING -> "Thinking"
        LiveState.SPEAKING -> "Speaking"
        LiveState.MUTED -> "Microphone muted"
        LiveState.STOPPED -> "Live has stopped"
    }
    Text(status, style = MaterialTheme.typography.labelLarge, color = if (problem == null) t.muted else t.danger,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        LiveButton(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, if (muted) "Unmute" else "Mute", enabled = active, onClick = onMute)
        LiveButton(if (cameraOn) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff, "Camera",
            action = if (cameraOn) "Turn camera off" else "Turn camera on", enabled = state != LiveState.STARTING, selected = cameraOn, onClick = onCamera)
        LiveButton(Icons.Outlined.Stop, "Stop", action = "Interrupt reply", enabled = interruptible, onClick = onInterrupt)
        LiveButton(Icons.Outlined.Close, "End", action = "End live mode", danger = true, onClick = onEnd)
    }
}

@Composable
internal fun LiveMessage(line: LiveLine) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = if (line.fromUser) Arrangement.End else Arrangement.Start) {
        Column(Modifier.widthIn(max = 310.dp).clip(RoundedCornerShape(18.dp))
            .background(if (line.fromUser) t.mine else t.card).padding(horizontal = 14.dp, vertical = 9.dp)) {
            Text(if (line.fromUser) "You" else "Nodel", style = MaterialTheme.typography.labelSmall,
                color = if (line.fromUser) t.inkLabel else t.link)
            Text(line.text, style = MaterialTheme.typography.bodyLarge, color = if (line.fromUser) t.inkLabel else t.text)
        }
    }
}

@Composable
private fun LiveButton(icon: ImageVector, label: String, action: String = label, enabled: Boolean = true,
                       selected: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable(enabled = enabled, role = Role.Button,
        onClickLabel = action, onClick = onClick).padding(horizontal = 3.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val bg = when { danger -> t.dangerBg; selected -> t.ink; enabled -> t.card; else -> t.fill2 }
        val fg = when { danger -> t.danger; selected -> t.inkLabel; enabled -> t.text; else -> t.faint }
        Box(Modifier.size(48.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
        }
        Text(label, color = if (enabled) t.text else t.faint, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * Sends [said] through Ask's conversation, as if typed there, and waits for its answer (at most two minutes).
 *
 * @return The spoken form of whatever answered it (see [LiveReplies.spoken]).
 */
internal suspend fun answerThroughAsk(chat: ChatViewModel, said: String): String = withContext(Dispatchers.Main) {
    if (!chat.ask(said)) return@withContext "I'm still working on the last one."
    val turn = chat.turns.last()
    withTimeoutOrNull(120_000) { snapshotFlow { turn.busy }.first { !it } } ?: return@withContext "That's taking a while. It's on the Ask screen."
    LiveReplies.spoken(turn)
}

/** A question about the camera's picture, answered by LFM3-Omni in a sentence or two. */
internal suspend fun lookAt(graph: AppGraph, said: String, picture: Bitmap): String? = try {
    graph.ai.omni.ask(picture, "$said\nAnswer in one or two short sentences, as you would say them out loud.", null, 160, 512).first.takeIf { it.isNotBlank() }
} catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    android.util.Log.w("Brain2Live", "Could not answer from the camera", failure)
    null
}
