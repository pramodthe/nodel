package app.nodel.live

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.nodel.core.ai.AiException
import app.nodel.core.ai.Decider
import app.nodel.core.ai.LocalOmni
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.coroutineContext

/** Where a live conversation is. */
enum class LiveState { STARTING, LISTENING, HEARING, THINKING, SPEAKING, MUTED, STOPPED }

/** One line of a live conversation: what the user said, or what Nodel answered. */
data class LiveLine(val fromUser: Boolean, val text: String)

/**
 * Live mode: a spoken conversation with Nodel, hands-free, everything on the phone. It listens, and when the user
 * pauses, LFM3-Omni writes down what was said; [answer] gets the words (Ask's whole pipeline: memory, phone actions,
 * health…), and LFM3-Omni says the reply out loud; then it listens again. With the camera on, a question about what
 * it sees ("what is this?") goes to [look] with the camera's picture instead.
 *
 * Holds the state a screen draws ([state], [lines], [level], [cameraOn]); it has no layout of its own. While Nodel
 * speaks, the microphone is ignored, so it doesn't hear itself; [interrupt] stops the reply. Words that only fill a
 * pause or answer someone else ("Yes. Yes. So") get no reply, unless Nodel has just asked a question, and neither does
 * speech that isn't English ([LiveHeard]). Limits: no speaking over
 * Nodel to interrupt it, English only, and a reply is a few sentences (the rest stays in Ask). LFM3-Omni runs next to
 * LFM3 and d1, which warms the phone: keep sessions short.
 *
 * @param omni LFM3-Omni: writes down speech, speaks the replies, looks at the camera's picture.
 * @param answer Nodel's spoken answer to what the user said, e.g. through Ask's conversation.
 * @param look The answer to a question about [frame]'s picture; null to answer it through [answer] instead.
 * @param frame The camera's current picture, or null when the camera is off or not ready.
 * @param decider d1, which tells whether what was heard is English; null to answer it whatever the language.
 * @param name What the camera's picture shows, in a few words ("Kirkland Signature Daily Multi multivitamins"), for a
 *   request about it ("add this to my note"), which then goes through [answer] with the name in; null, or a null result,
 *   sends the request through [answer] as heard.
 */
class LiveSession(
    private val scope: CoroutineScope,
    private val cacheDir: File,
    private val omni: LocalOmni,
    private val answer: suspend (String) -> String,
    private val look: suspend (String, Bitmap) -> String?,
    private val frame: suspend () -> Bitmap?,
    private val decider: Decider? = null,
    private val name: (suspend (Bitmap) -> String?)? = null,
) {
    var state by mutableStateOf(LiveState.STARTING)
        private set
    /** The conversation so far, oldest first. */
    val lines = mutableStateListOf<LiveLine>()
    /** The microphone's level, 0..1, for a meter. */
    var level by mutableFloatStateOf(0f)
        private set
    /**
     * How loud Nodel's own voice is where the speaker is playing it now, 0..1: the mascot's mouth follows it. Measured as
     * speech is made and read at the speaker's position, since a whole reply is made ahead of what plays.
     */
    var speech by mutableFloatStateOf(0f)
        private set
    /** True while the camera's picture goes with questions about what it sees. */
    var cameraOn by mutableStateOf(false)
    /** A short problem for the user, e.g. "Nodel can't hear you yet…"; null when all is well. */
    var problem by mutableStateOf<String?>(null)
        private set

    private var micJob: Job? = null
    private var turnJob: Job? = null
    @Volatile private var track: AudioTrack? = null
    private val turnAudio = ByteArrayOutputStream()

    /** Starts listening; LFM3-Omni starts loading at once, so the first reply doesn't wait for it. */
    fun start(microphoneAllowed: Boolean = true) {
        if (!microphoneAllowed) { state = LiveState.MUTED; return }
        if (!omni.isInstalled()) { problem = "Nodel can't hear you yet: get LFM3-Omni in You, under Models."; state = LiveState.STOPPED; return }
        scope.launch(Dispatchers.IO) { runCatching { omni.warmUp() }.onFailure { Log.w(TAG, "warm-up failed: ${it.message}") } }
        state = LiveState.LISTENING
        LiveActivity.on.value = true
        startMic()
    }

    /** Ends the session: the microphone, any reply and its sound stop. */
    fun stop() {
        micJob?.cancel(); turnJob?.cancel()
        stopSound()
        state = LiveState.STOPPED
        LiveActivity.on.value = false
    }

    /** Stops Nodel's reply (or its thinking) and listens again. */
    fun interrupt() {
        turnJob?.cancel()
        stopSound()
        if (state != LiveState.STOPPED && state != LiveState.MUTED) state = LiveState.LISTENING
    }

    /** Mutes or unmutes the microphone; while muted, nothing is heard. */
    fun toggleMute() {
        state = when (state) {
            LiveState.MUTED -> LiveState.LISTENING
            LiveState.STOPPED -> LiveState.STOPPED
            else -> { turnJob?.cancel(); stopSound(); LiveState.MUTED }
        }
    }

    @SuppressLint("MissingPermission")   // the screen asks for the microphone before starting
    private fun startMic() {
        micJob = scope.launch(Dispatchers.IO) {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, CHUNK_BYTES * 4))
            val buf = ByteArray(CHUNK_BYTES)
            val preRoll = ArrayDeque<ByteArray>()   // the moment before speech starts, so the first syllable isn't cut
            var noise = 300f; var speechMs = 0; var quietMs = 0; var turnMs = 0; var inTurn = false
            try {
                rec.startRecording()
                while (isActive) {
                    var got = 0
                    while (got < buf.size && isActive) { val n = rec.read(buf, got, buf.size - got); if (n <= 0) break; got += n }
                    if (got < buf.size) continue
                    val rms = rms(buf)
                    withContext(Dispatchers.Main) { level = (rms / 6000f).coerceIn(0f, 1f) }
                    val s = state
                    if (s != LiveState.LISTENING && s != LiveState.HEARING) { inTurn = false; preRoll.clear(); continue }
                    val loud = rms > maxOf(MIN_SPEECH_RMS, noise * 3f)
                    if (!inTurn) {
                        if (!loud) noise = noise * 0.95f + rms * 0.05f   // follows the room's background level
                        preRoll.addLast(buf.copyOf()); if (preRoll.size > PRE_ROLL_CHUNKS) preRoll.removeFirst()
                        if (loud) {
                            inTurn = true; speechMs = 0; quietMs = 0; turnMs = 0
                            synchronized(turnAudio) { turnAudio.reset(); preRoll.forEach { turnAudio.write(it) } }
                            preRoll.clear()
                            withContext(Dispatchers.Main) { state = LiveState.HEARING }
                        }
                        continue
                    }
                    synchronized(turnAudio) { turnAudio.write(buf) }
                    turnMs += CHUNK_MS
                    if (loud) { speechMs += CHUNK_MS; quietMs = 0 } else quietMs += CHUNK_MS
                    if (quietMs >= END_SILENCE_MS || turnMs >= MAX_TURN_MS) {
                        inTurn = false
                        val pcm = synchronized(turnAudio) { turnAudio.toByteArray().also { turnAudio.reset() } }
                        if (speechMs < MIN_SPEECH_MS) { withContext(Dispatchers.Main) { state = LiveState.LISTENING }; continue }   // a cough, a click
                        withContext(Dispatchers.Main) { state = LiveState.THINKING; turnJob = scope.launch { turn(pcm) } }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e   // the session was stopped: not a failure
            } catch (e: Exception) {
                Log.w(TAG, "microphone failed", e)
                withContext(Dispatchers.Main) { problem = "Nodel couldn't use the microphone."; state = LiveState.STOPPED }
            } finally {
                runCatching { rec.stop() }; rec.release()
            }
        }
    }

    /**
     * Debug builds' Live test: one turn from recorded speech, as if the microphone had heard it (16 kHz mono PCM, no
     * header), waiting until Nodel has finished saying the reply.
     */
    internal suspend fun hearForTest(pcm: ByteArray) { state = LiveState.THINKING; turn(pcm) }

    // One exchange: write down what was said, answer it, say the answer, listen again. The log has the timings only,
    // never the words.
    private suspend fun turn(pcm: ByteArray) {
        try {
            val t0 = SystemClock.elapsedRealtime()
            val wav = File(cacheDir, "live-turn.wav")
            withContext(Dispatchers.IO) { wav.writeBytes(app.nodel.core.ai.Wav.withHeader(pcm, RATE)) }
            val said = omni.transcribe(wav).trim().also { wav.delete() }
            val asked = lines.lastOrNull()?.let { !it.fromUser && it.text.trimEnd().endsWith("?") } == true
            LiveHeard.ignored(said, asked, decider)?.let { why -> state = LiveState.LISTENING; Log.i(TAG, "turn: $why in ${pcm.size / (RATE * 2)} s, not answered"); return }
            val heard = SystemClock.elapsedRealtime()
            val lastReply = lines.lastOrNull { !it.fromUser }?.text
            lines += LiveLine(true, said.replaceFirstChar { it.uppercase() })
            val picture = if (cameraOn && LiveReplies.asksAboutWhatItSees(said)) frame() else null
            val reply = when {
                // "What?", "Sorry?": the last answer again.
                lastReply != null && LiveReplies.wantsRepeat(said) -> lastReply
                // A request about what's in view ("add this to my note", "remind me to buy this"): the picture is named,
                // and the request goes through Ask, which can do it. LFM3-Omni alone only talks: asked to add a note, it
                // said "I've added a note" and none was saved.
                picture != null && LiveReplies.asksToAct(said) ->
                    answer(name?.invoke(picture)?.let { LiveReplies.withSeen(said, it) } ?: said)
                picture != null -> look(said, picture) ?: answer(said)
                // Half heard, most likely: said so, not answered from the notes about something else. After Nodel's own
                // question, a short reply is an answer to it.
                !asked && LiveReplies.fragment(said) -> LiveReplies.DIDNT_CATCH
                else -> answer(said)
            }.let(LiveReplies::forSpeech)
            val answered = SystemClock.elapsedRealtime()
            lines += LiveLine(false, reply)
            state = LiveState.SPEAKING
            val firstSound = speak(reply)
            Log.i(TAG, "turn: written down in ${heard - t0} ms, answered in ${answered - heard} ms" +
                (if (picture != null) " (from the camera)" else "") + ", first sound " + if (firstSound > 0) "${firstSound - answered} ms later" else "never (stopped)")
        } catch (e: AiException) {
            Log.w(TAG, "turn failed: ${e.failure}", e)
            lines += LiveLine(false, "Sorry, I couldn't do that just now.")
        } finally {
            if (state == LiveState.THINKING || state == LiveState.SPEAKING) state = LiveState.LISTENING
        }
    }

    // Says [text] a sentence at a time (the first sound comes sooner), then waits until the speaker has played it all.
    // The speaker's buffer holds a whole reply, so the model makes speech as fast as it can instead of waiting for room,
    // and playing starts once [START_MS] of it is waiting. With a buffer of a fraction of a second, the next sentence
    // was only started when the last had nearly played, so every sentence's start and every slow moment left a gap.
    // Returns when the speaker started playing (elapsed realtime).
    private suspend fun speak(text: String): Long = withContext(Dispatchers.IO) {
        val rate = LocalOmni.SPEECH_RATE
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(rate * 2 * BUFFER_SECONDS)
            .setTransferMode(AudioTrack.MODE_STREAM).build()
        t.setStartThresholdInFrames(rate * START_MS / 1000)   // otherwise playing waits until the whole buffer is full
        track = t
        var frames = 0L
        var playing = 0L
        fun started() { if (playing == 0L && t.playbackHeadPosition > 0) playing = SystemClock.elapsedRealtime() }
        // The voice's loudness, measured as speech is made and read at the speaker's position while it plays.
        val envelope = SpeechEnvelope(rate)
        fun measure(pcm: ByteArray) = envelope.add(pcm)
        val meter = launch {
            while (isActive) {
                val v = envelope.at(t.playbackHeadPosition.toLong())
                withContext(Dispatchers.Main) { speech = v }
                delay(40)
            }
        }
        try {
            t.play()
            val start = SystemClock.elapsedRealtime()
            for (sentence in LiveReplies.sentences(text)) {
                coroutineContext.ensureActive()
                omni.speak(sentence) { pcm -> started(); measure(pcm); t.write(pcm, 0, pcm.size); frames += pcm.size / 2 }
            }
            val made = SystemClock.elapsedRealtime() - start
            t.setStartThresholdInFrames(1)   // a reply shorter than START_MS plays too
            val until = SystemClock.elapsedRealtime() + frames * 1000 / rate + 2_000
            while (isActive && t.playbackHeadPosition.toLong() < frames && SystemClock.elapsedRealtime() < until) { started(); delay(20) }
            if (playing != 0L) Log.i(TAG, "speech: ${"%.1f".format(frames / rate.toFloat())} s made in $made ms, played over " +
                "${SystemClock.elapsedRealtime() - playing} ms; the speaker ran dry ${t.underrunCount} times")
        } finally {
            withContext(NonCancellable) { meter.cancelAndJoin() }   // it reads the speaker, which is released below
            withContext(NonCancellable + Dispatchers.Main) { speech = 0f }
            if (track === t) track = null
            runCatching { t.stop() }; t.release()
        }
        playing
    }

    private fun stopSound() {
        track?.let { runCatching { it.pause(); it.flush() } }
    }

    private fun rms(pcm: ByteArray): Float {
        var sum = 0.0
        var i = 0
        while (i + 1 < pcm.size) { val s = ((pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)).toShort().toInt(); sum += s * s; i += 2 }
        return kotlin.math.sqrt(sum / (pcm.size / 2)).toFloat()
    }

    private companion object {
        const val TAG = "NodelLive"
        const val RATE = 16_000
        const val CHUNK_MS = 100
        const val CHUNK_BYTES = RATE / 1000 * CHUNK_MS * 2
        const val PRE_ROLL_CHUNKS = 3
        /** Speech is at least this loud, and three times the room's background level. */
        const val MIN_SPEECH_RMS = 700f
        /** Less speech than this in a turn is a cough or a click, not words. */
        const val MIN_SPEECH_MS = 300
        /** This much quiet after speech ends the user's turn. */
        const val END_SILENCE_MS = 900
        /** The longest turn; longer speech is answered in pieces. */
        const val MAX_TURN_MS = 30_000
        /** The speaker's buffer, in seconds of speech: longer than a spoken reply. */
        const val BUFFER_SECONDS = 30
        /** Speech waiting before the speaker starts playing, so a slow moment in making it doesn't leave a gap. */
        const val START_MS = 500
    }
}

/**
 * Speech's loudness every 40 ms, 0..1, from 16-bit mono PCM as it is made, so it can be read later at whatever frame
 * the speaker has reached. Safe to add from one thread while another reads.
 *
 * @param rate Frames a second, e.g. 24,000.
 */
internal class SpeechEnvelope(rate: Int) {
    private val step = (rate / 25).coerceAtLeast(1)
    private val levels = java.util.Collections.synchronizedList(ArrayList<Float>())
    private var sum = 0.0
    private var count = 0

    /** Adds [pcm]: 16-bit little-endian samples. */
    fun add(pcm: ByteArray) {
        var i = 0
        while (i + 1 < pcm.size) {
            val v = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toDouble()
            sum += v * v; count++
            if (count == step) { levels += (kotlin.math.sqrt(sum / count) / 5000.0).toFloat().coerceIn(0f, 1f); sum = 0.0; count = 0 }
            i += 2
        }
    }

    /** Returns the loudness at [frame], 0..1; 0 past what has been measured. */
    fun at(frame: Long): Float = (frame / step).toInt().let { if (it in 0 until levels.size) levels[it] else 0f }
}
