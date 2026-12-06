package app.brain2.chat

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.brain2.AppGraph
import app.brain2.capture.VoiceRecorder
import app.brain2.core.ai.AiException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Voice input for the assistant, heard on the phone by LFM3-Omni (nothing leaves the phone). It records until the user
 * has been quiet for a moment after speaking, or taps the mic again, then writes down what was said and sends it as a
 * message. The words appear when the user stops (about a second later), not while they speak; LFM3-Omni starts loading
 * as soon as listening begins, so that wait stays short.
 *
 * @param onFinal Called with what was said, first letter capitalised, when it is written down.
 * @param onError Called with a short message for the user when the microphone or the model fails.
 */
class VoiceInput(private val context: Context, private val onFinal: (String) -> Unit, private val onError: (String) -> Unit) {
    /** True while recording. */
    var listening by mutableStateOf(false)
        private set
    /** True while LFM3-Omni writes down what was said. */
    var writing by mutableStateOf(false)
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var recorder: VoiceRecorder? = null

    /** Starts listening; does nothing while the last words are still being written down. */
    fun start() {
        if (writing) return
        val omni = AppGraph.get(context).ai.omni
        if (!omni.isInstalled()) { onError("Nodel can't hear you yet: get LFM3-Omni in You, under Models."); return }
        release()
        val rec = VoiceRecorder(context).also { recorder = it }
        val wav = File(context.cacheDir, "ask-voice.wav")
        listening = true
        scope.launch(Dispatchers.IO) { runCatching { omni.warmUp() }.onFailure { Log.w(TAG, "warm-up failed: ${it.message}") } }
        job = scope.launch {
            val t0 = SystemClock.elapsedRealtime()
            var heard = false
            var quietSince = 0L
            try {
                rec.record(wav) { level ->
                    val now = SystemClock.elapsedRealtime()
                    when {
                        level >= SPEECH_LEVEL -> { heard = true; quietSince = 0L }
                        heard && quietSince == 0L -> quietSince = now
                        heard && now - quietSince > QUIET_MS -> rec.stop()
                    }
                    if ((!heard && now - t0 > WAIT_MS) || now - t0 > MAX_MS) rec.stop()
                }
            } catch (e: Exception) {
                Log.w(TAG, "recording failed", e)
                listening = false
                onError("I couldn't use the microphone just now.")
                return@launch
            }
            listening = false
            if (!heard) { wav.delete(); return@launch }
            writing = true
            try {
                val text = omni.transcribe(wav).trim()
                if (text.isNotEmpty()) onFinal(text.replaceFirstChar { it.uppercase() }) else onError("I didn't catch that. Try again.")
            } catch (e: AiException) {
                Log.w(TAG, "transcription failed: ${e.failure}", e)
                onError("I couldn't hear that. Try again.")
            } finally {
                writing = false
                wav.delete()
            }
        }
    }

    /** Stops listening; what was said so far is written down and sent. */
    fun stop() { recorder?.stop() }

    /** Stops listening and drops what was recorded, e.g. when the screen closes. */
    fun release() {
        job?.cancel(); job = null
        recorder?.stop(); recorder = null
        listening = false; writing = false
    }

    private companion object {
        const val TAG = "Brain2Voice"
        /** The recorder's 0..1 level that counts as speech (room noise is about 0.01–0.03). */
        const val SPEECH_LEVEL = 0.06f
        /** Quiet this long after speaking ends the turn. */
        const val QUIET_MS = 1_200L
        /** Nothing said for this long stops listening. */
        const val WAIT_MS = 8_000L
        /** The longest a turn records. */
        const val MAX_MS = 60_000L
    }
}
