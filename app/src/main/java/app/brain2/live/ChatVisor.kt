package app.brain2.live

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** What Nodel's eyes in the visor show. */
enum class VisorMood { IDLE, TYPING, THINKING, HAPPY, STARTING, LISTENING, HEARING, SPEAKING, MUTED }

/**
 * The visor's drawing, from `art/nodel/visor.svg` (pull request #3): a polished silver shell, black glass, graphite
 * side hinges, a sculpted nose bridge and a curved violet-grey reflection on the right lens. The paths and gradients
 * are the SVG's own (view box 55 176 516 282); [Fit] places them on the visor without stretching.
 */
private object Svg {
    const val X = 55f
    const val Y = 176f
    const val W = 516f
    const val H = 282f

    private fun parse(d: String): android.graphics.Path = PathParser.createPathFromPathData(d)

    const val SHELL = "M313 184.4C235 184.4 161 185.1 121 193.1C92.9 198.6 78.6 206 74.2 232.1C71.3 253.7 70.5 286.2 70.3 311.7" +
        "C70.3 342.1 71.5 375.9 73.8 398.3C75.9 424.8 88.2 435.5 119.6 441.2C164.8 450.4 245.6 451.7 313 451.8" +
        "C380.4 451.7 461.3 450.4 506.4 441.2C537.7 435.5 550.1 424.8 552.2 398.3C554.5 375.9 555.7 342.1 555.7 311.7" +
        "C555.5 286.2 554.7 253.7 551.8 232.1C547.4 206 533.1 198.6 505 193.1C465 185.1 391 184.4 313 184.4Z"
    val shell = parse(SHELL)
    const val LENS = "M313 194.1C260 194.1 162 194.7 109.9 205.1C88.3 209.5 80.3 216.4 77.1 237.6C74.8 261.2 73.7 289.1 73.5 313.3" +
        "C73.4 341.2 74.2 371.7 76.8 394.2C78.4 416.6 84.8 424.2 106.2 428.8C144.1 436.1 207.5 439.6 258.7 439.8" +
        "C271.6 440.2 275.1 435.6 282.8 425.6C291.3 414.5 300.2 410.5 312.7 410.5C325.1 410.5 334.7 414.6 342.9 425.6" +
        "C350.7 435.9 354.5 440.1 367.1 439.8C418.5 439.4 481.8 436 519.8 428.8C541.3 424.1 547.6 416.5 549.3 394.2" +
        "C551.2 370 551.7 341.5 551.6 313.3C551.4 288.5 550.9 261.9 548.9 237.6C545.7 216.4 537.7 209.5 516.1 205.1" +
        "C464.2 194.7 366.1 194.1 313 194.1Z"
    val lens = parse(LENS)
    const val REFLECTION = "M284.9 183C283.1 203.6 282.4 235.1 287.9 262.2C294.3 302.6 307.5 334.1 329.2 360.2" +
        "C353 392.3 390.1 420.6 444 436.9L575 444V180Z"
    val reflection = parse(REFLECTION)
    val topGlint = parse("M78.8 231.9c2.7-15.9 11.1-23.4 30.6-28.5 51.1-12.2 136.2-13.1 203.6-13.3 67.4.2 152.5 1.1 203.6 13.3 " +
        "19.5 5.1 27.9 12.6 30.6 28.5-3.7-17-13.8-22.7-31.4-26.2-52.2-10.3-148.8-12.1-202.8-12.2-54 .1-150.6 1.9-202.8 12.2" +
        "-17.6 3.5-27.7 9.2-31.4 26.2Z")
    val bridgeEdge = parse("M261 440.4c12.8-.3 16.5-5.5 22.1-13.3 8.2-11.4 17.8-15.3 29.6-15.3 12.4 0 21.8 4.5 30.3 15.5 " +
        "7.5 9.8 11.3 13.2 22.2 13.2")
    val hinge = parse("M65.3 243.8h11v110.1H64.8q-4.3 0-4.3-5.5v-98.6q0-6 4.8-6Z")
    val hingeGlint = parse("M65.5 244.9h10v18H64.7v-14q0-2.7.8-4Z")
    val topHardware = parse("M168.6 189.1C209.3 178.5 399.1 177.4 455.3 189.4L450 193H175Z")
    val feet = parse("M148 445.9c12.2 4.1 30.6 7.5 51.4 7.5 11.1 0 17.6-.4 20.8-3.5l-5.8-3.2Z" +
        "M406.1 449.9c3.3 3.1 9.7 3.5 20.8 3.5 20.8 0 39.2-3.4 51.4-7.5l-67 .8Z")
    val lensLine = parse("M76.3 255.5c2-29.9 6.3-43.6 34-48.8 57.2-10.7 119.4-10.3 171.7-10.7")

    fun stops(vararg s: Pair<Float, Int>) = s.map { (o, c) -> o to Color(c.toLong() or 0xFF000000) }.toTypedArray()
    val metal = stops(0f to 0xbcbcbc, .026f to 0xd1d1d1, .10f to 0xe1e1e1, .31f to 0xe7e7e7, .56f to 0xe4e4e4, .82f to 0xe2e2e2,
        .94f to 0xe9e9e9, .99f to 0xdedede, 1f to 0xc3c3c3)
    val shellEdge = stops(0f to 0xececec, .21f to 0xb6b6b6, .58f to 0xa5a5a5, .9f to 0xe4e4e4, .99f to 0xcccccc, 1f to 0x7b7b7b)
    val gasket = stops(0f to 0xcfcbce, .013f to 0xa09c9f, .06f to 0x555354, .37f to 0x242425, .75f to 0x39393a, .91f to 0x4f4e4f, 1f to 0x999999)
    val glassEdge = stops(0f to 0xdcd7db, .08f to 0x646064, .35f to 0x323132, .76f to 0x454345, 1f to 0x5c595b)
    val bridge = stops(0f to 0xe4e4e4, .18f to 0xacacac, .28f to 0x9e9e9e, .49f to 0xdedede, .69f to 0xf8f8f8, .77f to 0xffffff,
        .94f to 0xd8d8d8, 1f to 0xe4e4e4)
    val reflectionStops = stops(0f to 0xb2a5b4, .072f to 0x9c8f9e, .16f to 0x817683, .28f to 0x605862, .43f to 0x403b41,
        .59f to 0x272528, .74f to 0x171719, .89f to 0x0d0d0e, 1f to 0x0b0b0b)
    val hingeBarrel = stops(0f to 0x888888, .13f to 0x515151, .28f to 0x454545, .40f to 0x4b4b4b, .48f to 0x343434, .61f to 0x202020, 1f to 0x292929)
    val topGlintStops = arrayOf(0f to Color.White.copy(alpha = 0f), .09f to Color(0xFFF4F4F4), .37f to Color.White, .64f to Color.White,
        .89f to Color(0xFFFAFAFA), 1f to Color.White.copy(alpha = 0f))
    val hingeGlintStops = arrayOf(0f to Color(0xFF3D3D3D), .20f to Color(0xFFB7B7B7), .4f to Color(0xFFA9A9A9), .7f to Color(0xFF515151),
        1f to Color(0x00484848))

    /** Where extra height goes (or comes from): the middle of the lens, where its sides run straight. */
    const val SPLIT = 317f
    /** The hinges' vertical middle, in the SVG. */
    const val HINGE_MID = 298.85f

}

/**
 * How the SVG fits a [w] × [h] visor: scaled evenly by the width, so nothing is stretched, with the difference in
 * height taken up at the middle of the lens ([Svg.SPLIT]), where its sides run straight. Corners, nose bridge, hinges
 * and reflection keep their shape however tall the visor grows.
 */
private class Fit(w: Float, val h: Float) {
    val s = w / Svg.W
    /** Extra height (or less, when negative) compared with the SVG's own proportions. */
    val gap = h - Svg.H * s
    fun x(x: Float) = (x - Svg.X) * s
    fun y(y: Float) = (y - Svg.Y) * s + if (y > Svg.SPLIT) gap else 0f
    /** Smoothly across the lens, top to bottom: for the reflection, a soft shape that a step at the middle would kink. */
    fun yLens(y: Float) = y(194f) + (y - 194f) * (y(440f) - y(194f)) / (440f - 194f)
    /** For parts wholly above the middle. */
    val top: android.graphics.Matrix get() = android.graphics.Matrix().apply { setTranslate(-Svg.X, -Svg.Y); postScale(s, s) }
    /** For parts wholly below it. */
    val bottom: android.graphics.Matrix get() = top.apply { postTranslate(0f, gap) }
    /** For the hinges: their own size, centred on the visor's height. */
    val hinge: android.graphics.Matrix get() = android.graphics.Matrix().apply {
        setTranslate(-Svg.X, -Svg.HINGE_MID); postScale(s, s); postTranslate(0f, h / 2f)
    }
    fun path(p: android.graphics.Path, m: android.graphics.Matrix): Path = android.graphics.Path(p).apply { transform(m) }.asComposePath()
    fun point(m: android.graphics.Matrix, x: Float, y: Float): Offset = floatArrayOf(x, y).also { m.mapPoints(it) }.let { Offset(it[0], it[1]) }

    /** An SVG path of absolute commands (M, L, H, V, C, Z), each point mapped with [x] and [y] ([yLens] if [smooth]). */
    fun outline(d: String, smooth: Boolean = false): Path {
        fun y(v: Float) = if (smooth) yLens(v) else this.y(v)
        val out = Path()
        val tokens = Regex("[MLHVCZ]|-?(?:\\d+\\.?\\d*|\\.\\d+)").findAll(d).map { it.value }.toList()
        var i = 0; var cmd = 'M'; var cx = 0f; var cy = 0f
        fun num() = tokens[i++].toFloat()
        while (i < tokens.size) {
            if (tokens[i][0].isLetter()) {
                cmd = tokens[i++][0]
                if (cmd == 'Z') { out.close(); continue }
            }
            when (cmd) {
                'M' -> { cx = num(); cy = num(); out.moveTo(x(cx), y(cy)); cmd = 'L' }
                'L' -> { cx = num(); cy = num(); out.lineTo(x(cx), y(cy)) }
                'H' -> { cx = num(); out.lineTo(x(cx), y(cy)) }
                'V' -> { cy = num(); out.lineTo(x(cx), y(cy)) }
                'C' -> {
                    val x1 = num(); val y1 = num(); val x2 = num(); val y2 = num(); cx = num(); cy = num()
                    out.cubicTo(x(x1), y(y1), x(x2), y(y2), x(cx), y(cy))
                }
                else -> error("unsupported path command $cmd")
            }
        }
        return out
    }
}

private val ShellShape = GenericShape { size, _ -> addPath(Fit(size.width, size.height).outline(Svg.SHELL)) }
private val LensShape = GenericShape { size, _ -> addPath(Fit(size.width, size.height).outline(Svg.LENS)) }

/** The eyes' colours: white, so they read against the black glass and don't echo Nodel's teal fur. */
private object Eye {
    val Core = Color.White
    val Shade = Color(0xFFD5DEE8)
    val Glow = Color(0xFFE8F0FF)
    val Think = Color(0xFFC9BEFF)
    val Asleep = Color(0xFF8C939B)
    val Recording = Color(0xFFFF5A5F)
}

/**
 * Nodel's visor at the top of Ask, drawn from the polished-visor SVG: a silver shell and black glass with a curved
 * reflection, and white eyes behind the glass that are alive. They blink and glance around, follow a finger on the
 * visor, look down while the user types, squint upwards while Nodel thinks, smile when an answer arrives; in Live they
 * widen with the user's voice, pulse while Nodel speaks and close when muted. With the camera on, the lens shows it and
 * the eyes move to its top edge.
 *
 * Small in Ask's header at rest; the caller sizes it ([modifier]), growing it in place for Live. Tapping it starts Live;
 * in Live it stops Nodel's reply, or mutes and unmutes.
 *
 * @param mood What the eyes show.
 * @param level The microphone's level, 0..1, read while drawing.
 * @param status What Nodel is doing, for screen readers, e.g. "Answering from your notes"; null when idle.
 * @param cameraView The camera's preview, given the modifier that shapes it to the lens.
 */
@Composable
internal fun ChatVisor(live: Boolean, mood: VisorMood, level: () -> Float, cameraOn: Boolean, streaming: Boolean,
                       status: String?, onTap: () -> Unit, modifier: Modifier, cameraView: @Composable (Modifier) -> Unit) {
    val tapNow by rememberUpdatedState(onTap)
    var touch by remember { mutableStateOf<Offset?>(null) }
    Box(modifier
        .clearAndSetSemantics {
            role = Role.Button
            contentDescription = if (live) "Nodel's visor, live" else "Nodel's visor"
            // The header no longer says what Nodel is doing: a screen reader hears it here.
            status?.let { stateDescription = it }
            onClick(if (live) "Stop or mute" else "Talk to Nodel hands-free") { tapNow(); true }
        }
        .pointerInput(Unit) {
            // Eyes follow the finger; a short touch that doesn't travel is a tap.
            awaitEachGesture {
                val down = awaitFirstDown()
                val start = down.uptimeMillis
                var moved = false
                fun look(p: Offset) { touch = Offset((p.x / size.width * 2f - 1f).coerceIn(-1f, 1f), (p.y / size.height * 2f - 1f).coerceIn(-1f, 1f)) }
                look(down.position)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: break
                    look(change.position)
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                    if (!change.pressed) { if (!moved && change.uptimeMillis - start < 500) tapNow(); break }
                }
                touch = null
            }
        }
    ) {
        Canvas(Modifier.matchParentSize()) { shadowOutside(); body() }
        // Behind the glass: the camera (when on) and the eyes.
        Box(Modifier.matchParentSize().clip(LensShape)) {
            if (live && cameraOn) cameraView(Modifier.matchParentSize())
            VisorEyes(mood, level, touch, overCamera = live && cameraOn && streaming, Modifier.matchParentSize())
        }
        Canvas(Modifier.matchParentSize()) { glassOver(dimmed = live && cameraOn) }
    }
}

// A soft shadow under the visor, drawn only outside its shell: an ordinary shadow would show through the clear glass.
private fun DrawScope.shadowOutside() {
    val f = Fit(size.width, size.height)
    val shell = f.outline(Svg.SHELL)
    val below = android.graphics.Path().apply { addPath(shell.asAndroidPath()); offset(0f, 2.6f * f.s) }
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(56, 0, 0, 0)
        maskFilter = android.graphics.BlurMaskFilter(20f * f.s, android.graphics.BlurMaskFilter.Blur.NORMAL)
    }
    clipPath(shell, clipOp = androidx.compose.ui.graphics.ClipOp.Difference) {
        drawIntoCanvas { it.nativeCanvas.drawPath(below, paint) }
    }
}

// The hardware, the silver shell (with its bridge and top glint) and the smoked lens, under the eyes.
private fun DrawScope.body() {
    val f = Fit(size.width, size.height)
    for (mirror in listOf(false, true)) {
        val m = f.hinge.apply { if (mirror) { preTranslate(626f, 0f); preScale(-1f, 1f) } }
        drawPath(f.path(Svg.hinge, m), Brush.horizontalGradient(*Svg.hingeBarrel, startX = f.point(m, 60.5f, 0f).x, endX = f.point(m, 76.3f, 0f).x))
        drawPath(f.path(Svg.hingeGlint, m), Brush.verticalGradient(*Svg.hingeGlintStops, startY = f.point(m, 0f, 244.9f).y, endY = f.point(m, 0f, 262.9f).y))
        drawLine(Color(0x38999999), f.point(m, 62.3f, 248.1f), f.point(m, 62.3f, 347.8f), strokeWidth = 0.6f * f.s)
    }
    drawPath(f.path(Svg.topHardware, f.top), Color(0xFF090909))
    drawPath(f.path(Svg.feet, f.bottom), Color(0xFF0C0C0C))

    val shell = f.outline(Svg.SHELL)
    drawPath(shell, Brush.horizontalGradient(*Svg.metal, startX = f.x(70f), endX = f.x(556f)))
    drawPath(shell, Brush.verticalGradient(*Svg.shellEdge, startY = f.y(184f), endY = f.y(452f)), style = Stroke(0.85f * f.s))
    clipPath(shell) {
        // The nose bridge: lit across, fading out downwards.
        val bridge = Rect(f.x(262f), f.y(408f), f.x(364f), f.y(453f))
        drawIntoCanvas { it.saveLayer(bridge, Paint()) }
        drawRect(Brush.horizontalGradient(*Svg.bridge, startX = f.x(267f), endX = f.x(355f)), bridge.topLeft, bridge.size)
        drawRect(Brush.verticalGradient(0f to Color.White, 0.46f to Color.White, 1f to Color.Transparent, startY = f.y(411f), endY = f.y(452f)),
            bridge.topLeft, bridge.size, blendMode = BlendMode.DstIn)
        drawIntoCanvas { it.restore() }
        drawPath(f.path(Svg.bridgeEdge, f.bottom), Color(0xBD515151), style = Stroke(3.9f * f.s, cap = StrokeCap.Round))
        drawPath(f.path(Svg.topGlint, f.top), Brush.horizontalGradient(*Svg.topGlintStops, startX = f.x(79f), endX = f.x(547f)))
    }
    // Smoked glass you can see through: the conversation scrolling behind the visor shows, darkened.
    val lens = f.outline(Svg.LENS)
    drawPath(lens, Brush.verticalGradient(0f to Color(0xD80A0C0E), 0.6f to Color(0xC4060708), 1f to Color(0xD0030303), startY = f.y(194f), endY = f.y(440f)))
    drawPath(lens, Brush.verticalGradient(*Svg.gasket, startY = f.y(191f), endY = f.y(441f)), style = Stroke(2.65f * f.s, join = StrokeJoin.Round))
}

// Over the eyes and the camera: the curved reflection (added as light, so the eyes still show through it), the lens's
// inner edge and a faint line of light along its top.
private fun DrawScope.glassOver(dimmed: Boolean) {
    val f = Fit(size.width, size.height)
    val lens = f.outline(Svg.LENS)
    clipPath(lens) {
        drawPath(f.outline(Svg.REFLECTION, smooth = true), Brush.radialGradient(*Svg.reflectionStops, center = Offset(f.x(274f), f.yLens(179f)), radius = 348f * f.s),
            alpha = if (dimmed) 0.55f else 1f, blendMode = BlendMode.Screen)
        drawPath(lens, Brush.verticalGradient(*Svg.glassEdge, startY = f.y(194f), endY = f.y(440f)), style = Stroke(1.65f * f.s))
        drawPath(f.path(Svg.lensLine, f.top), Color(0x61918D92), style = Stroke(0.65f * f.s))
    }
}

/**
 * The two white eyes behind the glass, either side of its middle. Motion respects the system's "remove animations"
 * setting: with it off, the eyes still change with the mood but don't blink or wander.
 *
 * @param touch Where a finger is on the visor, each axis -1..1; null when there is none.
 * @param overCamera True when the camera fills the lens: the eyes shrink to its top edge.
 */
@Composable
private fun VisorEyes(mood: VisorMood, level: () -> Float, touch: Offset?, overCamera: Boolean, modifier: Modifier) {
    val alive = ValueAnimator.areAnimatorsEnabled()
    val blink = remember { Animatable(0f) }
    val gazeX = remember { Animatable(0f) }
    val gazeY = remember { Animatable(0f) }
    var wander by remember { mutableStateOf(Offset.Zero) }
    // A clock for breathing, talking and the camera's red dot; off otherwise, so an idle Ask screen doesn't redraw every frame.
    val clock = if (alive && (mood == VisorMood.LISTENING || mood == VisorMood.SPEAKING || overCamera))
        rememberInfiniteTransition(label = "Eyes").animateFloat(0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "Clock")
    else null

    // Blinks every few seconds, now and then twice; none while asleep or smiling.
    LaunchedEffect(alive, mood) {
        // A mood change can cut a blink short: open the eyes again first, or they'd stay shut until the next blink.
        blink.snapTo(0f)
        if (!alive || mood == VisorMood.MUTED || mood == VisorMood.HAPPY) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(2200, 5600))
            repeat(if (Random.nextFloat() < 0.18f) 2 else 1) {
                blink.animateTo(1f, tween(70)); blink.animateTo(0f, tween(110)); delay(90)
            }
        }
    }
    // Small glances around while nothing else holds the eyes' attention.
    LaunchedEffect(alive, mood) {
        wander = Offset.Zero
        if (!alive || mood !in setOf(VisorMood.IDLE, VisorMood.LISTENING)) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(1400, 3800))
            wander = if (Random.nextFloat() < 0.35f) Offset.Zero else Offset(Random.nextFloat() * 1.2f - 0.6f, Random.nextFloat() * 0.6f - 0.3f)
        }
    }
    val target = touch ?: when (mood) {
        VisorMood.TYPING -> Offset(0f, 0.85f)
        VisorMood.THINKING -> Offset(0.55f, -0.65f)
        VisorMood.HEARING, VisorMood.SPEAKING -> Offset.Zero
        else -> wander
    }
    LaunchedEffect(target) {
        launch { gazeX.animateTo(target.x, spring(dampingRatio = 0.72f, stiffness = 320f)) }
        gazeY.animateTo(target.y, spring(dampingRatio = 0.72f, stiffness = 320f))
    }
    val openness by animateFloatAsState(when (mood) {
        VisorMood.MUTED -> 0f
        VisorMood.STARTING -> 0.45f
        VisorMood.THINKING -> 0.58f
        VisorMood.TYPING -> 0.86f
        else -> 1f
    }, spring(dampingRatio = 0.6f, stiffness = 260f), label = "Openness")
    val glow by animateFloatAsState(when (mood) { VisorMood.MUTED -> 0f; VisorMood.THINKING -> 0.6f; else -> 1f }, tween(400), label = "Glow")
    val scale by animateFloatAsState(if (overCamera) 0.42f else 1f, tween(320), label = "Eye size")

    Canvas(modifier) {
        val w = size.width; val h = size.height
        // Sized by the width, like the visor, so the eyes keep their size as the lens grows; centred on the lens, a
        // little high because the nose bridge takes the bottom middle.
        val gap = h - w * Svg.H / Svg.W
        val eyeH = w * 0.142f * scale
        val eyeW = eyeH * 0.56f
        val centreY = if (overCamera) w * 0.11f else w * 0.262f + gap / 2f
        // Each eye in the middle of its own lens, as behind real goggles (the lenses' centres are 0.27 and 0.73 across).
        val spread = if (overCamera) eyeW * 2.4f else w * 0.225f
        if (overCamera) drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent), endY = h * 0.34f))
        val time = clock?.value ?: 0f
        val wave = sin(2 * PI * time * 6).toFloat()           // once a second
        val talk = sin(2 * PI * time * 18).toFloat()          // three times a second
        val voice = if (mood == VisorMood.HEARING) level().coerceIn(0f, 1f) else 0f
        val halo = if (mood == VisorMood.THINKING) Eye.Think else Eye.Glow
        for (side in listOf(-1f, 1f)) {
            val gaze = Offset(gazeX.value * eyeW * 0.9f, gazeY.value * eyeH * 0.55f)
            val c = Offset(w / 2f + side * spread, centreY) + gaze
            // A soft light around each eye; it brightens with the user's voice.
            val r = eyeH * (1.2f + 0.35f * voice)
            drawCircle(Brush.radialGradient(listOf(halo.copy(alpha = (0.20f + 0.35f * voice) * glow), Color.Transparent), center = c, radius = r), r, c)
            when {
                mood == VisorMood.HAPPY -> arc(c, eyeW * 1.5f, eyeH * 0.42f, up = true, Eye.Core)
                openness < 0.08f -> arc(c, eyeW * 1.4f, eyeH * 0.16f, up = false, Eye.Asleep)
                else -> {
                    val speaking = if (mood == VisorMood.SPEAKING) 0.82f + 0.18f * abs(talk) else 1f
                    val breathing = if (mood == VisorMood.LISTENING) 1f + 0.03f * wave else 1f
                    val open = (openness * (1f - blink.value) * speaking * breathing * (1f + 0.28f * voice)).coerceAtLeast(0.06f)
                    val ew = eyeW * (1f - 0.18f * abs(gazeX.value)) * (1f + 0.12f * voice)
                    val eh = eyeH * open
                    // White, shaded a little towards the bottom so it reads as a lit capsule, not a flat shape.
                    drawRoundRect(Brush.verticalGradient(listOf(Eye.Core, Eye.Core, Eye.Shade), startY = c.y - eh / 2, endY = c.y + eh / 2),
                        topLeft = Offset(c.x - ew / 2, c.y - eh / 2), size = Size(ew, eh),
                        cornerRadius = CornerRadius(ew / 2, minOf(ew / 2, eh / 2)))
                }
            }
        }
        if (overCamera) {
            // The camera is on: a small red dot beside the eyes, as on any camera.
            val pulse = 0.55f + 0.45f * abs(wave)
            drawCircle(Eye.Recording.copy(alpha = pulse), eyeW * 0.32f, Offset(w / 2f - spread - eyeW * 2.2f, centreY))
        }
    }
}

// A smiling eye (an arc bowing up) or a closed, sleeping one (bowing down).
private fun DrawScope.arc(c: Offset, width: Float, bow: Float, up: Boolean, colour: Color) {
    val path = Path().apply {
        moveTo(c.x - width / 2, c.y + if (up) bow / 2 else -bow / 2)
        quadraticTo(c.x, c.y + if (up) -bow * 1.5f else bow * 1.5f, c.x + width / 2, c.y + if (up) bow / 2 else -bow / 2)
    }
    drawPath(path, colour.copy(alpha = 0.3f), style = Stroke(width * 0.32f, cap = StrokeCap.Round))
    drawPath(path, colour, style = Stroke(width * 0.16f, cap = StrokeCap.Round))
}

/** Fades content out over [height] at its top edge, so the conversation slides under the visor instead of being cut. */
fun Modifier.fadeTopEdge(height: Dp = 24.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val stop = (height.toPx() / size.height).coerceIn(0f, 1f)
        drawRect(Brush.verticalGradient(0f to Color.Transparent, stop to Color.Black), blendMode = BlendMode.DstIn)
    }
