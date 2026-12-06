package app.brain2.live

import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Own just this preview's binding, including when the user turns the camera off during startup. */
@Composable
internal fun LiveCamera(modifier: Modifier, onPreview: (PreviewView?) -> Unit, onUnavailable: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val reportPreview by rememberUpdatedState(onPreview)
    val reportUnavailable by rememberUpdatedState(onUnavailable)
    val view = remember(ctx) { PreviewView(ctx).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    DisposableEffect(view, owner) {
        var closed = false
        var provider: ProcessCameraProvider? = null
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            if (!closed) {
                try {
                    val cameras = future.get()
                    provider = cameras
                    cameras.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                    reportPreview(view)
                } catch (e: Exception) {
                    android.util.Log.w("Brain2Live", "Camera preview unavailable", e)
                    reportUnavailable()
                }
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose {
            closed = true
            provider?.unbind(preview)
            reportPreview(null)
        }
    }
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFF16222C))) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        Text("Camera", color = Color.White, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.74f)).padding(horizontal = 10.dp, vertical = 4.dp))
    }
}
