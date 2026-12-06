package app.brain2.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/** Two shallow scallops at the centre stay the same depth as the lens opens. */
private val LensShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val radius = min(h * 0.36f, w * 0.085f)
    val notch = min(h * 0.07f, w * 0.018f)
    val half = w / 2f
    val shoulder = w * 0.135f
    moveTo(radius, 0f)
    lineTo(half - shoulder, 0f)
    cubicTo(half - shoulder * 0.54f, 0f, half - shoulder * 0.65f, notch, half, notch)
    cubicTo(half + shoulder * 0.65f, notch, half + shoulder * 0.54f, 0f, half + shoulder, 0f)
    lineTo(w - radius, 0f)
    quadraticTo(w, 0f, w, radius)
    lineTo(w, h - radius)
    quadraticTo(w, h, w - radius, h)
    lineTo(half + shoulder, h)
    cubicTo(half + shoulder * 0.54f, h, half + shoulder * 0.65f, h - notch, half, h - notch)
    cubicTo(half - shoulder * 0.65f, h - notch, half - shoulder * 0.54f, h, half - shoulder, h)
    lineTo(radius, h)
    quadraticTo(0f, h, 0f, h - radius)
    lineTo(0f, radius)
    quadraticTo(0f, 0f, radius, 0f)
    close()
}

@Composable
internal fun ChatVisor(live: Boolean, state: LiveState?, level: () -> Float, idleHeight: Dp, liveHeight: Dp,
                       cameraOn: Boolean, streaming: Boolean, onTap: () -> Unit,
                       cameraView: @Composable (Modifier) -> Unit) {
    val height by animateDpAsState(if (live) liveHeight else idleHeight, tween(360), label = "Visor height")
    val rim = Brush.horizontalGradient(listOf(LiveAqua, Color(0xFF8AC1F8), Color(0xFFC5AEFF)))
    val glass = Brush.linearGradient(listOf(Color(0xFF16353B), Color(0xFF101C2B), Color(0xFF25263F)))
    Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp).widthIn(max = 680.dp).fillMaxWidth()
        .height(height).shadow(7.dp, LensShape, ambientColor = Color(0xFF557987), spotColor = Color(0xFF5E668B))
        .clip(LensShape).background(glass)
        .border(1.5.dp, rim, LensShape)
        .clearAndSetSemantics {
            role = Role.Button
            contentDescription = if (live) "Live visor" else "Nodel eyes"
            onClick(if (live) "End Live and return to chat" else "Start live camera and microphone") { onTap(); true }
        }) {
        if (live && cameraOn) cameraView(Modifier.fillMaxSize())
        AnimatedVisibility(visible = !live || !cameraOn || !streaming, enter = fadeIn(tween(120)), exit = fadeOut(tween(180))) {
            LiveMascot(state, level, Modifier.fillMaxSize().background(glass))
        }
        if (live && streaming) {
            Text("Live", color = Color.White, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 10.dp)
                    .background(Color(0xCC101C24), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp))
        }
        Row(Modifier.align(if (live) Alignment.TopEnd else Alignment.CenterEnd).padding(horizontal = 14.dp, vertical = 8.dp)
            .background(Color(0xCC182A36), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(if (live) Icons.Outlined.ExpandLess else Icons.Outlined.Videocam,
                contentDescription = if (live) "Return to chat" else null, tint = LiveAqua, modifier = Modifier.size(16.dp))
            if (!live) Text("Go live", style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
        // Keep the whole lens tappable, including when the native preview is at the surface.
        Box(Modifier.matchParentSize().clickable(role = Role.Button, onClick = onTap))
    }
}
