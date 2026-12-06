package app.brain2.capture

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import app.brain2.core.ai.LocalOmni
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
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
 * Writes down a recorded voice note on the phone, with LFM3-Omni (R2.2). Nothing leaves the device.
 *
 * @param omni LFM3-Omni on the phone (see [LocalOmni.transcribe]).
 */
class Transcriber(private val omni: LocalOmni) {
    /**
     * The words spoken in [wav], first letter capitalised.
     *
     * @param wav A recording from [VoiceRecorder] (16 kHz mono WAV).
     * @return The words; empty if nothing was said.
     * @throws app.brain2.core.ai.AiException MODEL_UNAVAILABLE if LFM3-Omni isn't on the phone; OTHER if it fails.
     */
    suspend fun transcribe(wav: File): String {
        val text = omni.transcribe(wav).trim()
        Log.i("Brain2Voice", "transcribed ${"%.1f".format(VoiceRecorder.durationSec(wav))} s: ${text.length} chars")
        return text.replaceFirstChar { it.uppercase() }
    }
}
