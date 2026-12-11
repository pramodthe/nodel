package app.nodel.spike

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import app.nodel.AppGraph
import app.nodel.chat.ChatViewModel
import app.nodel.live.LiveActivity
import app.nodel.live.LiveSession
import app.nodel.live.answerThroughAsk
import app.nodel.live.lookAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Debug builds only: Live mode end to end, from recorded speech instead of the microphone. Each `*.wav` (16 kHz mono)
 * in the app's external `files/live/` folder is one thing said to Nodel, in name order; Live writes it down with
 * LFM3-Omni, answers it through Ask's conversation (so the turns appear in Ask, and phone actions really run), and says
 * the reply out loud. Logs what was heard, the reply, and the session's timings (tag NodelLive). Started with
 * `--es spike live`. Only the microphone and the pause detector are skipped.
 *
 * With [camera] (`--es spike live-camera`) the clips come from `files/live-camera/`, the camera is on, and a picture
 * with the same name (`.jpg` or `.png`) stands in for what the camera sees when the clip is heard; a clip without one
 * is said with the camera on but nothing in view.
 */
class LiveBench(private val context: Context, private val log: (String) -> Unit) {
    suspend fun run(camera: Boolean = false) = withContext(Dispatchers.Main) {
        val g = AppGraph.get(context)
        if (!g.ai.omni.isInstalled()) { log("[live] LFM3-Omni isn't in files/models/"); return@withContext }
        val folder = if (camera) "live-camera" else "live"
        val clips = context.getExternalFilesDir(folder)?.listFiles { f -> f.name.endsWith(".wav") }?.sortedBy { it.name }.orEmpty()
        log("[live] ${clips.size} clips${if (camera) ", camera on" else ""}")
        val chat = ChatViewModel(g)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        var inView: Bitmap? = null
        val session = LiveSession(scope, context.cacheDir, g.ai.omni, answer = { said -> answerThroughAsk(chat, said) },
            look = { said, picture -> lookAt(g, said, picture)?.also { reply -> chat.recordCameraReply(said, reply) } },
            frame = { inView }, decider = g.ai.decider, name = { picture -> app.nodel.live.nameWhatItSees(g, picture) })
        session.cameraOn = camera
        g.ai.omni.warmUp()
        LiveActivity.on.value = true   // as session.start() does
        for (wav in clips) {
            val base = wav.path.removeSuffix(".wav")
            inView = listOf("$base.jpg", "$base.png").map(::File).firstOrNull { it.exists() }
                ?.let { withContext(Dispatchers.IO) { BitmapFactory.decodeFile(it.path) } }
            val pcm = withContext(Dispatchers.IO) { wav.readBytes() }.let { it.copyOfRange(44, it.size) }
            val before = session.lines.size
            val t0 = SystemClock.elapsedRealtime()
            session.hearForTest(pcm)
            val said = session.lines.drop(before).firstOrNull { it.fromUser }?.text ?: "(nothing heard)"
            val reply = session.lines.drop(before).firstOrNull { !it.fromUser }?.text ?: "(no reply)"
            log("  [live] ${wav.nameWithoutExtension}${if (inView != null) " (picture in view)" else ""}: heard \"$said\" → \"$reply\" · " +
                "whole turn ${SystemClock.elapsedRealtime() - t0} ms")
        }
        session.stop()   // also lets the held learning run
        scope.cancel()
        log("[live] done")
    }
}
