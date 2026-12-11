package app.nodel.live

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Keyboard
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.nodel.AppGraph
import app.nodel.chat.ChatViewModel
import app.nodel.core.ui.Fur
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.RoundButton
import app.nodel.core.ui.pageWash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Voice mode: talking to Nodel, on a screen of its own. The mascot sits in a ring in the middle and is alive: it waves
 * hello, leans in while the user speaks, thinks, moves its mouth with its own voice, and reacts to a tap, a long press
 * or a swipe ([MascotStage]). Under it, what the user said in large type and Nodel's answer; at the bottom, the keyboard
 * (back to typing in Ask), one main button (Mute, Unmute or Tap to stop) and End.
 *
 * The camera is off until the user turns it on: then the ring is Nodel's view of the world, the mascot peeks from its
 * edge, and a question about what it sees goes to LFM3-Omni with the picture. Every turn goes through Ask's own
 * conversation ([answerThroughAsk]), so it is there in Ask afterwards.
 *
 * @param onEnd Leaves voice mode (End, Back, or Nodel leaving the screen).
 * @param onKeyboard Leaves voice mode for typing in Ask.
 */
/** What "Dance for me" plays, in turn, when asked again and again. */
private val DANCES = listOf(LiveReplies.Move.DANCE, LiveReplies.Move.SPIN, LiveReplies.Move.CHEER, LiveReplies.Move.SWAY)

@Composable
internal fun VoiceScreen(graph: AppGraph, chat: ChatViewModel, onEnd: () -> Unit, onKeyboard: () -> Unit) {
    val ctx = LocalContext.current
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<PreviewView?>(null) }
    // The mascot's moves: asked for ("Dance for me", not a request for the phone, which asked "What should I play?"), or
    // reactions to what happens (below).
    var cue by remember { mutableStateOf<Pair<Int, LiveReplies.Move?>>(0 to null) }
    fun play(m: LiveReplies.Move) { cue = (cue.first + 1) to m }
    var danced by remember { mutableIntStateOf(0) }
    val session = remember(graph, chat) {
        LiveSession(scope, ctx.cacheDir, graph.ai.omni,
            answer = { said ->
                val moves = LiveReplies.moves(said)
                when {
                    moves.isEmpty() -> answerThroughAsk(chat, said)
                    // Asked to dance again and again: the dance, a spin, the cheer and the sway in turn.
                    moves.size == 1 -> moves[0].let { m ->
                        play(if (m == LiveReplies.Move.DANCE) DANCES[danced++ % DANCES.size] else m); LiveReplies.moveLine(m) }
                    // Several at once: one after another.
                    else -> { scope.launch { moves.forEach { m -> play(m); delay(moveMillis(m)) } }; "Here goes!" }
                }
            },
            look = { said, picture -> if (chat.busy) null else lookAt(graph, said, picture)?.also { reply -> chat.recordCameraReply(said, reply) } },
            frame = { withContext(Dispatchers.Main) { preview?.bitmap } }, decider = graph.ai.decider,
            name = { picture -> nameWhatItSees(graph, picture) })
    }
    val mic = Manifest.permission.RECORD_AUDIO
    val cam = Manifest.permission.CAMERA
    fun granted(permission: String) = ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val micStart = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) session.start() else { Toast.makeText(ctx, "Allow the microphone to talk to Nodel.", Toast.LENGTH_LONG).show(); onEnd() }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        session.cameraOn = ok
        if (!ok) Toast.makeText(ctx, "Camera access is off.", Toast.LENGTH_SHORT).show()
    }
    // The voice model loads in the app's own scope, so leaving voice mode while it loads doesn't throw the work away
    // (on this screen's scope it was cancelled, "warm-up failed", and started again next time).
    LaunchedEffect(Unit) { graph.scope.launch(Dispatchers.IO) { runCatching { graph.ai.omni.warmUp() } } }
    LaunchedEffect(session) { if (granted(mic)) session.start() else micStart.launch(mic) }
    LaunchedEffect(session.cameraOn) { if (!session.cameraOn) preview = null else play(LiveReplies.Move.SURPRISED) }
    DisposableEffect(session) { onDispose { session.stop() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onEnd() }
    BackHandler { onEnd() }

    // Who the user is close to, from the memory graph (the people with the most facts): the mascot looks pleased when one
    // comes up. A thank-you gets a giggle, what it didn't catch makes it dizzy, a problem makes it sad.
    var close by remember { mutableStateOf<List<List<String>>>(emptyList()) }
    var thanked by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { close = graph.noteMemory.closePeople() }
    LaunchedEffect(session.lines.size) {
        val line = session.lines.lastOrNull() ?: return@LaunchedEffect
        when {
            // A thank-you gets a bow, then a giggle, in turn.
            line.fromUser && LiveReplies.thanks(line.text) -> play(if (thanked++ % 2 == 0) LiveReplies.Move.BOW else LiveReplies.Move.GIGGLE)
            line.fromUser && close.any { names -> names.any { n -> Regex("(?i)\\b${Regex.escape(n)}\\b").containsMatchIn(line.text) } } ->
                play(LiveReplies.Move.HAPPY)
            // A nod for what it did or saved, a head shake for what it hasn't got, a shrug for what it didn't catch. A move
            // it was asked for has been played already.
            !line.fromUser && LiveReplies.moves(session.lines.getOrNull(session.lines.size - 2)?.text.orEmpty()).isEmpty() ->
                LiveReplies.reaction(line.text)?.let { play(it) }
        }
    }
    LaunchedEffect(session.problem) { if (session.problem != null) play(LiveReplies.Move.SAD) }
    // Quiet for a while: it looks around, then dozes off; the user's voice, a turn or a touch wakes it.
    var asleep by remember { mutableStateOf(false) }
    var poked by remember { mutableIntStateOf(0) }
    LaunchedEffect(session.state, session.lines.size, poked) {
        asleep = false
        if (session.state == LiveState.LISTENING) { delay(22_000); play(LiveReplies.Move.LOOK); delay(38_000); asleep = true }
    }
    // A shake of the phone makes it dizzy.
    DisposableEffect(Unit) {
        val sensors = ctx.getSystemService(android.content.Context.SENSOR_SERVICE) as android.hardware.SensorManager
        var shook = 0L
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                val g = kotlin.math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / android.hardware.SensorManager.GRAVITY_EARTH
                val now = android.os.SystemClock.elapsedRealtime()
                if (g > 2.6f && now - shook > 2_500) { shook = now; play(LiveReplies.Move.DIZZY) }
            }
            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
        }
        sensors.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)?.let { sensors.registerListener(listener, it, android.hardware.SensorManager.SENSOR_DELAY_UI) }
        onDispose { sensors.unregisterListener(listener) }
    }
    // End: a wave goodbye, then away.
    var leaving by remember { mutableStateOf(false) }
    fun goodbye() { if (leaving) return; leaving = true; play(LiveReplies.Move.WAVE); scope.launch { delay(1_100); onEnd() } }
    val name = remember { app.nodel.memory.MemoryPrefs.yourName(ctx)?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() } }

    val state = session.state
    val mood = when (state) {
        LiveState.HEARING -> MascotMood.LISTEN
        LiveState.THINKING -> MascotMood.THINK
        LiveState.SPEAKING -> MascotMood.SPEAK
        LiveState.MUTED -> MascotMood.SLEEPY
        else -> if (asleep) MascotMood.ASLEEP else MascotMood.IDLE
    }
    val (status, dot) = when (state) {
        LiveState.STARTING -> "Starting…" to t.amber
        LiveState.LISTENING -> "Listening" to t.ok
        LiveState.HEARING -> "Hearing you" to t.ok
        LiveState.THINKING -> "Thinking" to t.link
        LiveState.SPEAKING -> "Speaking" to t.violet
        LiveState.MUTED -> "Muted" to t.faint
        LiveState.STOPPED -> "Stopped" to t.faint
    }

    Column(Modifier.fillMaxSize().pageWash(t).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Back to Ask", onEnd)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Nodel", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(dot)); Spacer(Modifier.width(6.dp))
                    Text("$status, on this phone", style = MaterialTheme.typography.labelMedium, color = t.muted)
                }
            }
            RoundButton(if (session.cameraOn) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff,
                if (session.cameraOn) "Turn the camera off" else "Let Nodel see: turn the camera on") {
                when {
                    session.cameraOn -> session.cameraOn = false
                    granted(cam) -> session.cameraOn = true
                    else -> cameraPermission.launch(cam)
                }
            }
        }
        Spacer(Modifier.weight(0.5f))
        Box(Modifier.align(Alignment.CenterHorizontally).size(300.dp), contentAlignment = Alignment.Center) {
            Ring({ maxOf(session.level, session.speech) })
            if (session.cameraOn) {
                LiveCamera(Modifier.size(248.dp).clip(CircleShape), onPreview = { preview = it }, onUnavailable = {
                    session.cameraOn = false
                    Toast.makeText(ctx, "Camera unavailable. You can keep talking.", Toast.LENGTH_LONG).show()
                })
                MascotStage(mood, { session.speech }, Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 8.dp).size(104.dp, 128.dp), cue = cue,
                    watching = true, onPoke = { poked++ })
            } else {
                Box(Modifier.size(248.dp).shadow(24.dp, CircleShape, ambientColor = Fur.blue.copy(alpha = 0.10f), spotColor = Fur.blue.copy(alpha = 0.18f))
                    .clip(CircleShape).background(Brush.radialGradient(listOf(t.card, Fur.sky.copy(alpha = 0.14f), Fur.pink.copy(alpha = 0.10f)))))
                MascotStage(mood, { session.speech }, Modifier.size(196.dp, 240.dp), greet = true, cue = cue, onPoke = { poked++ })
            }
        }
        // What was said: the user's words large, Nodel's answer under them.
        val said = session.lines.lastOrNull { it.fromUser }?.text
        val reply = session.lines.lastOrNull()?.takeIf { !it.fromUser }?.text
        Column(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(said ?: when {
                    state == LiveState.STOPPED -> "Voice mode has stopped."
                    session.cameraOn -> "Show me, and ask."
                    state == LiveState.STARTING -> "Getting ready…"
                    asleep -> "Say something to wake me."
                    else -> name?.let { "Hi $it, I'm listening." } ?: "I'm listening."
                },
                style = MaterialTheme.typography.headlineSmall.copy(lineBreak = androidx.compose.ui.text.style.LineBreak.Heading),
                color = if (said == null) t.muted else t.text, textAlign = TextAlign.Center,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            reply?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = t.muted, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.weight(1f))
        session.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.danger, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Outlined.Keyboard, "Type instead", onKeyboard)
            Spacer(Modifier.weight(1f))
            val (icon, label, action) = when (state) {
                LiveState.THINKING, LiveState.SPEAKING -> Triple(Icons.Outlined.Stop, "Tap to stop", session::interrupt)
                LiveState.MUTED -> Triple(Icons.Outlined.Mic, "Unmute", session::toggleMute)
                LiveState.LISTENING, LiveState.HEARING -> Triple(Icons.Outlined.MicOff, "Mute", session::toggleMute)
                LiveState.STOPPED -> Triple(Icons.Outlined.Close, "End", onEnd)
                LiveState.STARTING -> Triple(Icons.Outlined.Mic, "Starting…", null)
            }
            MainPill(icon, label, action)
            Spacer(Modifier.weight(1f))
            RoundButton(Icons.Outlined.Close, "End voice mode", ::goodbye)
        }
    }
}

/** The one main button: an ink pill with a white disc for its icon. Greyed while there is nothing to do. */
@Composable
private fun MainPill(icon: ImageVector, label: String, onClick: (() -> Unit)?) {
    val t = LocalTokens.current
    Row(Modifier.height(56.dp).clip(RoundedCornerShape(50)).background(if (onClick != null) t.ink else t.fill2)
        .clickable(enabled = onClick != null, role = Role.Button, onClickLabel = label) { onClick?.invoke() }
        .padding(start = 6.dp, end = 22.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(if (onClick != null) t.inkLabel else t.card), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (onClick != null) t.ink else t.faint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (onClick != null) t.inkLabel else t.faint)
    }
}

/** A ring of soft dots round the mascot; it swells a little with the voice in the room or Nodel's own. */
@Composable
private fun Ring(level: () -> Float) {
    val t = LocalTokens.current
    Canvas(Modifier.size(300.dp).graphicsLayer { val l = level(); scaleX = 1f + l * 0.05f; scaleY = 1f + l * 0.05f }) {
        val r = size.minDimension / 2f - 6.dp.toPx()
        val c = Offset(size.width / 2f, size.height / 2f)
        val n = 56
        for (i in 0 until n) {
            val a = 2 * PI * i / n
            // Brighter at the bottom, fading at the top, as if lit from below.
            val alpha = 0.18f + 0.32f * ((1 + sin(a)) / 2).toFloat()
            drawCircle(t.faint.copy(alpha = alpha), radius = 1.6.dp.toPx(), center = Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat()))
        }
        listOf(-PI / 2 to Fur.mint, PI / 6 to Fur.violet, PI * 5 / 6 to Fur.amber).forEach { (a, col) ->
            drawCircle(col.copy(alpha = 0.7f), radius = 3.5.dp.toPx(), center = Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat()))
        }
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
    LiveReplies.spoken(turn, said)
}

/** What the camera's picture mainly shows, named by LFM3-Omni in a few words; null when it can't say. */
internal suspend fun nameWhatItSees(graph: AppGraph, picture: Bitmap): String? = try {
    graph.ai.omni.ask(picture, "What is the main thing in this picture? Answer with its name only, in a few words, " +
        "for example \"Kirkland Signature Daily Multi multivitamins\" or \"a green mug\".", null, 24, 512).first.trim()
        .lineSequence().firstOrNull()?.trim()?.trim('"')?.takeIf { it.isNotBlank() && it.length < 80 }
} catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    android.util.Log.w("NodelLive", "Could not name what the camera sees", failure)
    null
}

/** A question about the camera's picture, answered by LFM3-Omni in a sentence or two. */
internal suspend fun lookAt(graph: AppGraph, said: String, picture: Bitmap): String? = try {
    graph.ai.omni.ask(picture, "$said\nAnswer in one or two short sentences, as you would say them out loud.", null, 160, 512).first.takeIf { it.isNotBlank() }
} catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    android.util.Log.w("NodelLive", "Could not answer from the camera", failure)
    null
}
