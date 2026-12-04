package app.brain2.capture

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.RandomAccessFile
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/**
 * Records 16 kHz mono 16-bit PCM straight to a WAV file in app storage (R2.1). The same file is what
 * gets transcribed and played back, so the original audio is always kept with the note.
 */
class VoiceRecorder(private val context: Context) {
    @Volatile private var recording = false

    fun newFile(): File = File(context.filesDir, "audio").apply { mkdirs() }.let { File(it, "voice-${System.currentTimeMillis()}.wav") }

    /** Records until [stop] is called or the coroutine is cancelled; reports a 0..1 level for the UI. */
    @SuppressLint("MissingPermission")   // caller checks RECORD_AUDIO
    suspend fun record(out: File, onLevel: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, RATE))
        val buf = ShortArray(RATE / 10)
        RandomAccessFile(out, "rw").use { f ->
            f.setLength(0); f.write(ByteArray(44))
            var bytes = 0
            recording = true
            rec.startRecording()
            try {
                while (recording && coroutineContext.isActive) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    val bb = ByteArray(n * 2)
                    var sum = 0.0
                    for (i in 0 until n) { val s = buf[i].toInt(); bb[2 * i] = (s and 0xff).toByte(); bb[2 * i + 1] = (s shr 8 and 0xff).toByte(); sum += s * s }
                    f.write(bb); bytes += bb.size
                    onLevel((sqrt(sum / n) / 6000.0).coerceIn(0.0, 1.0).toFloat())
                }
            } finally {
                rec.stop(); rec.release(); recording = false
                f.seek(0); f.write(wavHeader(bytes))
            }
        }
    }

    fun stop() { recording = false }

    companion object {
        const val RATE = 16_000
        fun durationSec(wav: File) = (wav.length() - 44).coerceAtLeast(0) / (RATE * 2.0)

        private fun wavHeader(dataBytes: Int): ByteArray {
            val b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()); b.putInt(36 + dataBytes); b.put("WAVE".toByteArray())
            b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1); b.putInt(RATE); b.putInt(RATE * 2)
            b.putShort(2); b.putShort(16); b.put("data".toByteArray()); b.putInt(dataBytes)
            return b.array()
        }
    }
}

/**
 * On-device transcription of a recorded WAV (R2.2, decision in design.md §15.1): the platform on-device
 * SpeechRecognizer fed from the file (API 33 EXTRA_AUDIO_SOURCE). Nothing leaves the device.
 */
class Transcriber(private val context: Context) {

    /** Picks an installed on-device English pack (en-US preferred), triggering a download if none is installed. */
    private suspend fun language(rec: SpeechRecognizer): String {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        val support = CompletableDeferred<RecognitionSupport?>()
        rec.checkRecognitionSupport(intent, context.mainExecutor, object : RecognitionSupportCallback {
            override fun onSupportResult(r: RecognitionSupport) { support.complete(r) }
            override fun onError(error: Int) { support.complete(null) }
        })
        val installed = withTimeoutOrNull(5_000) { support.await() }?.installedOnDeviceLanguages.orEmpty()
        if ("en-US" !in installed) rec.triggerModelDownload(intent)
        return when {
            "en-US" in installed -> "en-US"
            else -> installed.firstOrNull { it.startsWith("en") } ?: "en-US"
        }
    }

    suspend fun transcribe(wav: File): String = withContext(Dispatchers.Main) {
        check(SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) { "On-device speech recognition is not available" }
        val pcm = File(context.cacheDir, "stt-${wav.nameWithoutExtension}.pcm")
        withContext(Dispatchers.IO) { wav.inputStream().use { i -> i.skip(44); pcm.outputStream().use { i.copyTo(it) } } }
        val pfd = ParcelFileDescriptor.open(pcm, ParcelFileDescriptor.MODE_READ_ONLY)
        val rec = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        try {
            val lang = language(rec)
            val parts = StringBuilder()
            val done = CompletableDeferred<String>()
            rec.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(b: Bundle?) {}
                override fun onEvent(t: Int, b: Bundle?) {}
                override fun onSegmentResults(b: Bundle) {
                    b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
                        ?.let { parts.append(it.trim()).append(' ') }
                }
                override fun onEndOfSegmentedSession() { done.complete(parts.toString()) }
                override fun onResults(b: Bundle?) {
                    val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    done.complete(if (parts.isNotEmpty()) parts.toString() else t.orEmpty())
                }
                override fun onError(e: Int) {
                    if (parts.isNotEmpty() || e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) done.complete(parts.toString())
                    else done.completeExceptionally(IllegalStateException("speech recognizer error $e"))
                }
            })
            rec.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pfd)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VoiceRecorder.RATE)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            })
            val text = withTimeout(120_000) { done.await() }.trim()
            Log.i("Brain2Voice", "transcribed ${"%.1f".format(VoiceRecorder.durationSec(wav))} s [$lang]: ${text.length} chars")
            text.replaceFirstChar { it.uppercase() }
        } finally {
            rec.destroy(); pfd.close(); pcm.delete()
        }
    }
}
