package app.brain2.spike

import android.content.Context
import android.os.SystemClock
import app.brain2.AppGraph
import app.brain2.capture.VoiceRecorder
import app.brain2.core.ai.AiException

/**
 * Debug builds only: voice notes written down by LFM3-Omni, through Nodel's own path ([app.brain2.capture.Transcriber]).
 *
 * Reads every `*.wav` (16 kHz mono) in the app's external `files/voice/` folder, each with a `.txt` beside it holding
 * what was said; push them first. Logs each transcript, its word error rate (WER: words missed, added or wrong, over the
 * words said) and how long it took; then the mean WER and the median time. A second WER counts a number written as
 * digits ("7", "28") the same as in words ("seven", "twenty eight"), and British and American spellings
 * ("kilometres") as one, so it counts only real mistakes. Started with `--es spike voice`; results in logcat, tag Brain2.
 */
class VoiceBench(private val context: Context, private val log: (String) -> Unit) {
    suspend fun run() {
        val g = AppGraph.get(context)
        if (!g.ai.omni.isInstalled()) { log("[voice] LFM3-Omni isn't in files/models/"); return }
        val clips = context.getExternalFilesDir("voice")?.listFiles { f -> f.name.endsWith(".wav") }?.sortedBy { it.name }.orEmpty()
        log("[voice] ${clips.size} clips")
        var raw = 0.0; var lenient = 0.0; var n = 0; val times = mutableListOf<Long>()
        for (wav in clips) {
            val ref = java.io.File(wav.path.removeSuffix(".wav") + ".txt").takeIf { it.exists() }?.readText()?.trim() ?: continue
            val t0 = SystemClock.elapsedRealtime()
            try {
                val text = g.transcriber.transcribe(wav)
                val ms = SystemClock.elapsedRealtime() - t0
                val w = wer(words(ref), words(text)); val l = wer(lenientWords(ref), lenientWords(text))
                raw += w; lenient += l; n++; times += ms
                log("  [voice] ${wav.nameWithoutExtension} (${"%.1f".format(VoiceRecorder.durationSec(wav))} s): WER ${"%.2f".format(w)}, " +
                    "real mistakes ${"%.2f".format(l)} · $ms ms · \"$text\"")
            } catch (e: AiException) {
                log("  [voice] FAILED ${wav.nameWithoutExtension}: ${e.failure} ${e.cause?.message?.take(120)}")
            }
        }
        if (n > 0) log("[voice] $n clips · WER ${"%.3f".format(raw / n)} · real mistakes ${"%.3f".format(lenient / n)} · median ${times.sorted()[times.size / 2]} ms")
    }

    /**
     * Says one sentence out loud through LFM3-Omni's speech, as Live mode does, and logs how long until the first sound
     * and until the whole sentence was made, against how long it plays. Started with `--es spike speak`.
     */
    suspend fun speak(text: String = "Hello, I'm Nodel. Live mode is ready, and everything stays on this phone.") {
        val omni = AppGraph.get(context).ai.omni
        if (!omni.isInstalled()) { log("[speak] LFM3-Omni isn't in files/models/"); return }
        omni.warmUp()
        val track = android.media.AudioTrack.Builder()
            .setAudioFormat(android.media.AudioFormat.Builder().setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(app.brain2.core.ai.LocalOmni.SPEECH_RATE).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(android.media.AudioTrack.MODE_STREAM).build()
        track.play()
        val t0 = SystemClock.elapsedRealtime(); var first = -1L; var bytes = 0
        try {
            omni.speak(text) { pcm -> if (first < 0) first = SystemClock.elapsedRealtime() - t0; bytes += pcm.size; track.write(pcm, 0, pcm.size) }
            val made = SystemClock.elapsedRealtime() - t0
            val seconds = bytes / 2.0 / app.brain2.core.ai.LocalOmni.SPEECH_RATE
            log("[speak] first sound after $first ms · ${"%.1f".format(seconds)} s of speech made in $made ms")
            kotlinx.coroutines.delay((seconds * 1000).toLong() + 500)
        } catch (e: AiException) {
            log("[speak] FAILED: ${e.failure} ${e.cause?.message?.take(160)}")
        } finally { track.stop(); track.release() }
    }

    private fun words(t: String) = t.lowercase().replace(Regex("[^a-z0-9' ]"), " ").split(' ').filter { it.isNotBlank() }

    // Numbers in words become digits ("twenty eight" → "28", "third" → "3"), and a few spellings are made one.
    private fun lenientWords(t: String): List<String> {
        val out = mutableListOf<String>()
        var pending: Int? = null
        fun flush() { pending?.let { out += it.toString() }; pending = null }
        for (w0 in words(t)) {
            val w = SPELLING[w0] ?: w0.removeSuffix("st").removeSuffix("nd").removeSuffix("rd").removeSuffix("th").takeIf { w0.first().isDigit() } ?: w0
            val v = UNITS[w] ?: ORDINALS[w] ?: TENS[w] ?: w.toIntOrNull()
            when {
                v == null -> { flush(); out += w }
                pending != null && pending!! % 10 == 0 && pending!! >= 20 && v < 10 -> pending = pending!! + v
                else -> { flush(); pending = v }
            }
        }
        flush()
        return out
    }

    private fun wer(r: List<String>, h: List<String>): Double {
        val d = IntArray(h.size + 1) { it }
        for (i in 1..r.size) {
            var prev = d[0]; d[0] = i
            for (j in 1..h.size) { val cur = minOf(d[j] + 1, d[j - 1] + 1, prev + if (r[i - 1] == h[j - 1]) 0 else 1); prev = d[j]; d[j] = cur }
        }
        return d[h.size].toDouble() / maxOf(1, r.size)
    }

    private companion object {
        val UNITS = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen").withIndex().associate { (i, w) -> w to i }
        val ORDINALS = mapOf("first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "fifth" to 5)
        val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)
        val SPELLING = mapOf("kilometres" to "kilometers", "centre" to "center", "dr" to "doctor")
    }
}
