package app.brain2.core.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import app.brain2.core.ai.engine.Engine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * LFM3-Omni-2B (Liquid AI, 4-bit) on the phone: reads the text in photos and PDF pages, and writes down what was said
 * in a recording. Its engine is [Engine.OMNI] (see [MediaModel]); on the NPU, Omni's audio came out garbled in LFM Lab,
 * so its image and audio part runs on the CPU.
 *
 * Measured on a realme GT 7 Pro (7 Dec 2026): B16's eight documents read word for word, about 5 s a page; six voice
 * clips written down with 7% of words wrong (names and spoken digits: "Fernhill" as "furnal"), under 1 s for 5 seconds
 * of speech. Meal photos go to [LocalVlm]: Omni's calorie estimates were much worse (sushi platter 120 kcal).
 */
class LocalOmni(context: Context) : MediaModel(context, Engine.OMNI, MODEL_FILE, MMPROJ_FILE, MIN_BYTES, MIN_MMPROJ_BYTES, CONTEXT, TAG) {

    /**
     * The text printed or written in [page], line by line as it appears; a table's cells on one line joined with " | ",
     * which the lab-report reader expects ("TSH | 6.8 | mIU/L | 0.40 - 4.00").
     *
     * @param page A photo or a rendered page of a PDF, any size: it is downscaled to [PAGE_SIDE] pixels first.
     * @return The text; empty if the page has none.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't on the phone or won't load; OTHER if the request fails.
     */
    suspend fun readText(page: Bitmap): String {
        val (text, ms) = ask(page, READ_PROMPT, null, READ_TOKENS, PAGE_SIDE)
        val out = text.trim().takeUnless { it.equals(NO_TEXT, ignoreCase = true) || it.equals("$NO_TEXT.", ignoreCase = true) }.orEmpty()
        Log.i(tag, "read ${out.length} characters in $ms ms")
        return out
    }

    /**
     * The words spoken in [wav], written down. A long recording is sent in pieces of at most [CHUNK_SECONDS] seconds,
     * each cut at its quietest moment near the end, so a word is rarely split.
     *
     * @param wav A 16 kHz mono 16-bit WAV file, as [app.brain2.capture.VoiceRecorder] records.
     * @return The words, as one text; empty if nothing was said.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't on the phone or won't load; OTHER if a request fails.
     */
    suspend fun transcribe(wav: File): String {
        val pcm = withContext(Dispatchers.IO) { wav.readBytes() }.let { if (it.size > WAV_HEADER) it.copyOfRange(WAV_HEADER, it.size) else ByteArray(0) }
        val parts = mutableListOf<String>()
        var t = 0L
        for (piece in Wav.pieces(pcm, RATE, CHUNK_SECONDS)) {
            if (Wav.isSilent(piece)) continue
            val audio = buildJsonObject {
                put("type", "input_audio")
                put("input_audio", buildJsonObject { put("data", Base64.encodeToString(Wav.withHeader(piece, RATE), Base64.NO_WRAP)); put("format", "wav") })
            }
            val (text, ms) = request(audio, LISTEN_PROMPT, null, LISTEN_TOKENS)
            t += ms
            text.trim().takeIf { it.isNotEmpty() && !it.trimEnd('.').equals(NO_SPEECH, ignoreCase = true) }?.let(parts::add)
        }
        Log.i(tag, "wrote down ${"%.1f".format(pcm.size / (RATE * 2.0))} s of audio in $t ms")
        return parts.joinToString(" ")
    }

    /**
     * Says [text] out loud in LFM3-Omni's own voice: the engine writes the speech and [onAudio] gets it as it is made,
     * 16-bit mono PCM at [SPEECH_RATE] Hz, so it can be played before the sentence is finished. Send a sentence or two
     * at a time: the first sound comes sooner.
     *
     * @param onAudio Called with each piece of audio, an even number of bytes; it may throw to stop.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't on the phone or won't load; OTHER if speaking fails.
     */
    suspend fun speak(text: String, onAudio: (ByteArray) -> Unit) {
        if (text.isBlank()) return
        val body = buildJsonObject {
            put("input", text); put("voice", VOICE); put("lang", "en"); put("stream", true); put("response_format", "pcm16")
        }.toString()
        withEngine { engine ->
            var carry: Byte? = null   // a piece can end in the middle of a 16-bit sample
            val code = engine.stream("/tts", body, SPEAK_TIME_LIMIT_MS) { buf, n ->
                var bytes = buf.copyOf(n)
                carry?.let { bytes = byteArrayOf(it) + bytes; carry = null }
                if (bytes.size % 2 == 1) { carry = bytes.last(); bytes = bytes.copyOf(bytes.size - 1) }
                if (bytes.isNotEmpty()) onAudio(bytes)
            }
            if (code !in 200..299) throw AiException(AiFailure.OTHER, java.io.IOException("speech answered HTTP $code"))
        }
    }

    companion object {
        const val TAG = "Brain2Omni"
        const val MODEL_FILE = "LFM3-Omni-2B-Q4_0.gguf"
        const val MMPROJ_FILE = "mmproj-LFM3-Omni-2B-Q8_0.gguf"
        /** Hugging Face source of [MODEL_FILE] and [MMPROJ_FILE]. */
        const val MODEL_REPO = "LiquidAI/LFM3-Omni-2B-GGUF"
        /** What the model answers for a page without text (the reading prompt asks for exactly this). */
        const val NO_TEXT = "No text"
        private const val READ_PROMPT = "Copy all the text in this image exactly as printed, line by line, keeping every " +
            "number, date and symbol. Put each row of a table on one line, with \" | \" between its cells. Output only " +
            "the text. If there is no text, answer: $NO_TEXT"
        /** What the model answers for a recording in which nobody speaks (the listening prompt asks for exactly this). */
        const val NO_SPEECH = "(no speech)"
        // Without the last sentence, a recording of room noise came back described ("The hum of machinery fills the air.").
        private const val LISTEN_PROMPT = "Write down the words spoken in this recording, exactly, word for word. Output only " +
            "those words. Do not describe sounds or noise. If nobody speaks any words, answer exactly: $NO_SPEECH"
        private const val MIN_BYTES = 900_000_000L
        private const val MIN_MMPROJ_BYTES = 400_000_000L
        private const val CONTEXT = 8192
        private const val PAGE_SIDE = 1024
        private const val READ_TOKENS = 1500
        private const val LISTEN_TOKENS = 400
        private const val CHUNK_SECONDS = 30
        private const val RATE = 16_000
        private const val WAV_HEADER = 44
        /** The sample rate of [speak]'s audio. */
        const val SPEECH_RATE = 24_000
        private const val VOICE = "female"
        private const val SPEAK_TIME_LIMIT_MS = 60_000
    }
}

/** 16 kHz mono 16-bit PCM helpers for [LocalOmni.transcribe]: cutting a recording into pieces, and WAV headers. */
internal object Wav {
    /**
     * [pcm] in pieces of at most [maxSeconds] seconds. Each cut is at the quietest tenth of a second in the last five
     * seconds before the limit, so it falls between words when it can.
     *
     * @return The pieces in order; one piece for a short recording, none for an empty one.
     */
    fun pieces(pcm: ByteArray, rate: Int, maxSeconds: Int): List<ByteArray> {
        val max = maxSeconds * rate * 2
        val window = rate / 10 * 2
        val out = mutableListOf<ByteArray>()
        var start = 0
        while (pcm.size - start > max) {
            var cut = start + max
            var quietest = Long.MAX_VALUE
            var w = start + max - 5 * rate * 2
            while (w + window <= start + max) {
                val e = energy(pcm, w, w + window)
                if (e < quietest) { quietest = e; cut = w + window / 2 }
                w += window
            }
            cut -= cut % 2
            out += pcm.copyOfRange(start, cut)
            start = cut
        }
        if (pcm.size > start) out += pcm.copyOfRange(start, pcm.size)
        return out
    }

    /** True when [pcm] never gets louder than a whisper (its loudest sample under about 1% of full scale). */
    fun isSilent(pcm: ByteArray): Boolean {
        var i = 0
        while (i + 1 < pcm.size) {
            val s = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            if (kotlin.math.abs(s.toShort().toInt()) > 330) return false
            i += 2
        }
        return true
    }

    /** [pcm] as a WAV file: a 44-byte header (16-bit mono at [rate]) and the samples. */
    fun withHeader(pcm: ByteArray, rate: Int): ByteArray {
        val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray()).put("fmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(pcm.size)
        return h.array() + pcm
    }

    private fun energy(pcm: ByteArray, from: Int, to: Int): Long {
        var sum = 0L
        var i = from
        while (i + 1 < to) {
            val s = ((pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)).toShort().toInt()
            sum += s.toLong() * s
            i += 2
        }
        return sum
    }
}
