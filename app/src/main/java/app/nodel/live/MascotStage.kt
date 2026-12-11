package app.nodel.live

import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.nodel.R
import kotlinx.coroutines.delay
import kotlin.math.abs

/** What the mascot is doing in voice mode: each has its own clip (`art/mascot/README.md`). */
enum class MascotMood {
    /** Breathing and blinking. */
    IDLE,
    /** Leaning in, eyes wide, held while the user speaks. */
    LISTEN,
    /** Hand to chin while an answer is worked out. */
    THINK,
    /** Its mouth moving with its own voice. */
    SPEAK,
    /** Microphone muted: sleepy eyes. */
    SLEEPY,
    /** Nothing has happened for a while: it nods off, until something happens or it's touched. */
    ASLEEP,
}

/**
 * Nodel's mascot, alive in voice mode: a clip for each [mood], a mouth that follows its own voice ([speech], 0..1, with
 * five frames rendered from the mascot's 3D file: closed, three steps of open, and an "o"), and reactions to touch. A tap
 * plays a quick face (a wink, a laugh, surprise), a burst of taps makes it dizzy, a long press squeezes it until let go,
 * and a swipe pushes it sideways. [greet] waves once on first showing; a new [cue] (a count, and the move) plays that
 * move once (a dance, a wave, a giggle…). [onPoke] is told of every touch, so a sleeping mascot can be woken. [watching]: it sits below and right of the camera's view and looks up at it while idle or listening (a still
 * rendered with that gaze, `art/mascot/talk/mascot_look_ring.png`). With animations off in the system, it holds still.
 */
@Composable
fun MascotStage(mood: MascotMood, speech: () -> Float, modifier: Modifier = Modifier, greet: Boolean = false,
                cue: Pair<Int, LiveReplies.Move?> = 0 to null, watching: Boolean = false, onPoke: () -> Unit = {}) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val still = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    var reaction by remember { mutableStateOf<Int?>(if (greet && !still) R.drawable.mascot_anim_wave else null) }
    var squeezing by remember { mutableStateOf(false) }
    var mouth by remember { mutableIntStateOf(0) }
    val taps = remember { ArrayDeque<Long>() }
    var poke by remember { mutableIntStateOf(0) }
    val speaking by rememberUpdatedState(mood == MascotMood.SPEAK)
    // Asked to dance or wave: it does.
    var lastCue by remember { mutableIntStateOf(cue.first) }   // a mascot drawn again (the camera turned on) doesn't repeat it
    LaunchedEffect(cue.first) {
        if (cue.first > lastCue && !still) cue.second?.let { reaction = clipFor(it) }
        lastCue = cue.first
    }

    // The mouth: the voice's loudness picks one of the frames, with a little hold so it doesn't flutter.
    LaunchedEffect(mood) {
        if (mood != MascotMood.SPEAK) { mouth = 0; return@LaunchedEffect }
        var held = 0
        while (speaking) {
            val next = mouthFor(speech(), poke)
            if (next != mouth && held >= 1) { mouth = next; held = 0 } else held++
            poke++
            delay(60)
        }
    }

    val clip: Clip = when {
        still -> Clip.Still(if (mood == MascotMood.SPEAK) TALK[0] else R.drawable.mascot)
        squeezing -> Clip.Once(R.drawable.mascot_anim_squeeze)
        reaction != null -> Clip.Once(reaction!!)
        mood == MascotMood.SPEAK -> Clip.Still(TALK[mouth])
        watching && (mood == MascotMood.IDLE || mood == MascotMood.LISTEN) -> Clip.Still(R.drawable.mascot_look_ring)
        mood == MascotMood.THINK -> Clip.Loop(R.drawable.mascot_anim_think)
        mood == MascotMood.LISTEN -> Clip.Once(R.drawable.mascot_anim_listen)
        mood == MascotMood.SLEEPY -> Clip.Loop(R.drawable.mascot_anim_face_sleepy)
        mood == MascotMood.ASLEEP -> Clip.Loop(R.drawable.mascot_anim_sleep)
        else -> Clip.Loop(R.drawable.mascot_anim_idle)
    }
    val density = LocalDensity.current
    val swipe = with(density) { 56.dp.toPx() }
    Box(modifier
        // Read while drawing, so the voice's loudness moves the layer without composing the mascot again.
        .graphicsLayer { val bob = if (speaking && !still) speech() else 0f
            translationY = -bob * 6.dp.toPx(); scaleX = 1f + bob * 0.025f; scaleY = 1f + bob * 0.025f }
        .semantics { contentDescription = "Nodel"; onClick("Poke Nodel") { reaction = R.drawable.mascot_anim_face_wink; true } }
        .pointerInput(still) {
            if (still) return@pointerInput
            detectTapGestures(
                onPress = { onPoke(); tryAwaitRelease(); squeezing = false },
                onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); squeezing = true },
                onTap = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val now = System.currentTimeMillis()
                    taps.addLast(now); while (taps.isNotEmpty() && now - taps.first() > 1_600) taps.removeFirst()
                    reaction = if (taps.size >= 4) { taps.clear(); R.drawable.mascot_anim_dizzy } else TAP_FACES[(now / 7 % TAP_FACES.size).toInt()]
                })
        }
        .pointerInput(still) {
            if (still) return@pointerInput
            var moved = 0f
            detectHorizontalDragGestures(onDragStart = { moved = 0f }, onDragEnd = {
                if (abs(moved) > swipe) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); reaction = R.drawable.mascot_anim_swipe }
            }) { _, dx -> moved += dx }
        }) {
        ClipView(clip, onEnd = { if (reaction != null) reaction = null })
    }
}

/**
 * Which mouth frame a loudness shows: 0 closed, 1 to 3 more and more open, 4 an "o" now and then for a middling sound.
 *
 * @param level The voice's loudness, 0..1.
 * @param tick A counter that moves on with each frame, so the "o" comes now and then.
 */
internal fun mouthFor(level: Float, tick: Int): Int = when {
    level < 0.05f -> 0
    level < 0.16f -> 1
    level < 0.32f -> if (tick % 5 == 0) 4 else 2
    else -> 3
}

/** The clip for a [LiveReplies.Move] (`art/mascot/README.md`). */
private fun clipFor(m: LiveReplies.Move): Int = when (m) {
    LiveReplies.Move.DANCE -> R.drawable.mascot_anim_dance
    LiveReplies.Move.CHEER -> R.drawable.mascot_anim_cheer
    LiveReplies.Move.SWAY -> R.drawable.mascot_anim_lean
    LiveReplies.Move.NOD -> R.drawable.mascot_anim_nod
    LiveReplies.Move.SHAKE -> R.drawable.mascot_anim_shake
    LiveReplies.Move.SHRUG -> R.drawable.mascot_anim_shrug
    LiveReplies.Move.BOW -> R.drawable.mascot_anim_bow
    LiveReplies.Move.SPIN -> R.drawable.mascot_anim_spin
    LiveReplies.Move.WAVE -> R.drawable.mascot_anim_wave
    LiveReplies.Move.GIGGLE -> R.drawable.mascot_anim_giggle
    LiveReplies.Move.HAPPY -> R.drawable.mascot_anim_face_happy
    LiveReplies.Move.SURPRISED -> R.drawable.mascot_anim_face_surprised
    LiveReplies.Move.SAD -> R.drawable.mascot_anim_face_sad
    LiveReplies.Move.DIZZY -> R.drawable.mascot_anim_dizzy
    LiveReplies.Move.LOOK -> R.drawable.mascot_anim_look
}

/** How long a move's clip plays, in milliseconds (its frames at 80 ms), so several asked for together play in turn. */
internal fun moveMillis(m: LiveReplies.Move): Long = 80L * when (m) {
    LiveReplies.Move.DANCE -> 41; LiveReplies.Move.CHEER -> 22; LiveReplies.Move.SWAY -> 32; LiveReplies.Move.WAVE -> 43
    LiveReplies.Move.NOD -> 17; LiveReplies.Move.SHAKE -> 20; LiveReplies.Move.SHRUG -> 23; LiveReplies.Move.BOW -> 26
    LiveReplies.Move.SPIN -> 22; else -> 14
}

/** The mouth frames, closed to wide, then "o" (`art/mascot/talk/`). */
private val TALK = intArrayOf(R.drawable.mascot_talk_0, R.drawable.mascot_talk_1, R.drawable.mascot_talk_2, R.drawable.mascot_talk_3, R.drawable.mascot_talk_o)

/** Quick faces for a tap, taken in turn by the clock so they vary. */
private val TAP_FACES = intArrayOf(R.drawable.mascot_anim_face_wink, R.drawable.mascot_anim_face_laugh, R.drawable.mascot_anim_face_surprised,
    R.drawable.mascot_anim_face_happy, R.drawable.mascot_anim_giggle)

private sealed interface Clip {
    val res: Int
    /** A picture that doesn't move. */
    data class Still(@DrawableRes override val res: Int) : Clip
    /** An animation played round and round. */
    data class Loop(@DrawableRes override val res: Int) : Clip
    /** An animation played once; it ends on its last frame. */
    data class Once(@DrawableRes override val res: Int) : Clip
}

// One ImageView for every clip, so changing clip never flashes. Animated WebPs decode a frame at a time.
@Composable
private fun ClipView(clip: Clip, onEnd: () -> Unit) {
    val resources = LocalContext.current.resources
    val ended by rememberUpdatedState(onEnd)
    val drawable: Drawable = remember(clip) {
        if (clip is Clip.Still) resources.getDrawable(clip.res, null)
        else ImageDecoder.decodeDrawable(ImageDecoder.createSource(resources, clip.res))
    }
    DisposableEffect(drawable) {
        val animated = drawable as? AnimatedImageDrawable
        // Left registered when the clip changes: the drawable posts its end notice from draw() and reads its callback list
        // when that runs, so unregistering the last one in between could crash it. A disposed clip's notice is ignored.
        var disposed = false
        val callback = object : Animatable2.AnimationCallback() {
            override fun onAnimationEnd(d: Drawable?) { if (!disposed) ended() }
        }
        animated?.let {
            it.repeatCount = if (clip is Clip.Loop) AnimatedImageDrawable.REPEAT_INFINITE else 0
            it.registerAnimationCallback(callback)
            it.start()
        }
        onDispose { disposed = true; animated?.stop() }
    }
    AndroidView(factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER; importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO } },
        update = { if (it.drawable !== drawable) it.setImageDrawable(drawable) }, modifier = Modifier.fillMaxSize())
}
