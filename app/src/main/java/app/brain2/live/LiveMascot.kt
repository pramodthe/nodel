package app.brain2.live

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal val LiveAqua = Color(0xFF76EEE0)

/** The idle visor smiles. When the camera is off, the eyes show the current voice state. */
@Composable
internal fun LiveMascot(state: LiveState?, micLevel: () -> Float, modifier: Modifier = Modifier) {
    val awake = state != LiveState.MUTED && state != LiveState.STOPPED
    val moving = awake && ValueAnimator.areAnimatorsEnabled()
    val cycle = if (moving) {
        rememberInfiniteTransition(label = "Live eyes").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(4800, easing = LinearEasing)), label = "Expression",
        )
    } else null

    Canvas(modifier) {
        val unit = if (state == null) minOf(38.dp.toPx(), size.width / 10f, size.height / 2.5f)
                   else minOf(28.dp.toPx(), size.width / 7f, size.height / 3.4f)
        val time = cycle?.value ?: 0f
        val wave = sin(2 * PI * time).toFloat()
        val opening = when (state) {
            null -> 1f
            LiveState.STARTING -> 0.52f
            LiveState.LISTENING -> 0.90f + 0.05f * wave
            LiveState.HEARING -> 1.05f + if (moving) 0.30f * micLevel().coerceIn(0f, 1f) else 0f
            LiveState.THINKING -> 0.64f
            LiveState.SPEAKING -> 0.90f + 0.18f * sin(8 * PI * time).toFloat()
            LiveState.MUTED, LiveState.STOPPED -> 0.19f
        }
        val blink = if (moving) (abs(time - 0.82f) / 0.019f).coerceIn(0.14f, 1f) else 1f
        val eye = Size(unit * 1.02f, unit * 1.34f * opening * blink)
        val gaze = if (state == LiveState.THINKING) Offset(unit * (0.2f + 0.14f * wave), -unit * 0.17f) else Offset.Zero
        val color = when (state) {
            LiveState.MUTED, LiveState.STOPPED -> Color(0xFF8396A8)
            LiveState.THINKING -> Color(0xFFA6BFFF)
            else -> LiveAqua
        }
        for (side in -1..1 step 2) {
            val middle = center + gaze + Offset(unit * 1.28f * side, 0f)
            val glow = unit * (1.8f + if (moving) 0.1f * wave else 0f)
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = if (awake) 0.19f else 0.05f), Color.Transparent),
                center = middle, radius = glow), radius = glow, center = middle)
            if (state == null) {
                val arc = Path().apply {
                    moveTo(middle.x - unit * 0.57f, middle.y + unit * 0.1f)
                    quadraticTo(middle.x, middle.y - unit * 0.68f * blink, middle.x + unit * 0.57f, middle.y + unit * 0.1f)
                }
                drawPath(arc, color.copy(alpha = 0.14f), style = Stroke(unit * 0.31f, cap = StrokeCap.Round))
                drawPath(arc, Color(0xFFADFFF1), style = Stroke(unit * 0.15f, cap = StrokeCap.Round))
                continue
            }
            val tilt = if (state == LiveState.SPEAKING) side * unit * 0.09f * cos(8 * PI * time).toFloat() else 0f
            val top = middle - Offset(eye.width / 2, eye.height / 2) + Offset(0f, tilt)
            drawRoundRect(Brush.verticalGradient(listOf(if (awake) Color(0xFFE3FFFE) else color, color),
                startY = top.y, endY = top.y + eye.height), topLeft = top, size = eye, cornerRadius = CornerRadius(unit))
        }
    }
}
