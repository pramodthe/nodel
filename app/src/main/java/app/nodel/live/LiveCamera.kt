package app.nodel.live

import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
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
        val streamObserver = Observer<PreviewView.StreamState> { state ->
            reportPreview(if (state == PreviewView.StreamState.STREAMING) view else null)
        }
        view.previewStreamState.observe(owner, streamObserver)
        var closed = false
        var provider: ProcessCameraProvider? = null
        // 15 frames a second at about 960 x 720: at the default (30, the camera's largest preview) the phone's camera
        // service took about one core, which Live's speech is made on, and replies came with gaps.
        val preview = Preview.Builder()
            .setTargetFrameRate(android.util.Range(PREVIEW_FPS, PREVIEW_FPS))
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(
                android.util.Size(960, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
            .build().also { it.setSurfaceProvider(view.surfaceProvider) }
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            if (!closed) {
                try {
                    val cameras = future.get()
                    provider = cameras
                    cameras.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                } catch (e: Exception) {
                    android.util.Log.w("NodelLive", "Camera preview unavailable", e)
                    reportUnavailable()
                }
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose {
            closed = true
            view.previewStreamState.removeObserver(streamObserver)
            provider?.unbind(preview)
            reportPreview(null)
        }
    }
    AndroidView(factory = { view }, modifier = modifier)
}

/** Frames a second of Live's camera preview: enough to aim it, at half the camera's usual work. */
private const val PREVIEW_FPS = 15
