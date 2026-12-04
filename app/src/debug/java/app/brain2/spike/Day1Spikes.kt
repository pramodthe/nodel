package app.brain2.spike

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import app.brain2.demo.DemoNotes
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder.EmbeddingType
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder.TextFormatContext
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder.TextRole
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import java.io.File
import java.util.Locale
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Day-1 spikes 5.2 (STT), 5.3 (embedder), 5.4 (vector search). Results go to Logcat (tag Brain2Bench)
 * and the on-screen log.
 */
class Day1Spikes(val context: Context, val log: (String) -> Unit) {

    // ---------- 5.2 Speech-to-text: ML Kit GenAI Speech Recognition ----------

    private fun sttClient(mode: Int) = SpeechRecognition.getClient(speechRecognizerOptions {
        locale = Locale.US
        preferredMode = mode
    })

    private fun modeName(mode: Int) = if (mode == SpeechRecognizerOptions.Mode.MODE_ADVANCED) "ADVANCED" else "BASIC"

    private fun statusName(s: Int) = when (s) {
        FeatureStatus.AVAILABLE -> "AVAILABLE"
        FeatureStatus.DOWNLOADABLE -> "DOWNLOADABLE"
        FeatureStatus.DOWNLOADING -> "DOWNLOADING"
        FeatureStatus.UNAVAILABLE -> "UNAVAILABLE"
        else -> "UNKNOWN($s)"
    }

    suspend fun sttStatus() {
        for (mode in listOf(SpeechRecognizerOptions.Mode.MODE_ADVANCED, SpeechRecognizerOptions.Mode.MODE_BASIC)) {
            runCatching { sttClient(mode).use { statusName(it.checkStatus()) } }
                .onSuccess { log("STT ${modeName(mode)} status = $it") }
                .onFailure { log("STT ${modeName(mode)} status FAILED: ${it.javaClass.simpleName}: ${it.message}") }
        }
    }

    suspend fun sttDownload(mode: Int = SpeechRecognizerOptions.Mode.MODE_ADVANCED) {
        sttClient(mode).use { c ->
            var last = 0L
            c.download().collect { s ->
                when (s) {
                    is DownloadStatus.DownloadStarted -> log("STT ${modeName(mode)} download started: ${s.bytesToDownload / 1_000_000} MB")
                    is DownloadStatus.DownloadProgress -> {
                        val mb = s.totalBytesDownloaded / 1_000_000
                        if (mb - last >= 20) { last = mb; log("STT downloaded $mb MB") }
                    }
                    is DownloadStatus.DownloadCompleted -> log("STT ${modeName(mode)} download complete")
                    is DownloadStatus.DownloadFailed -> log("STT download FAILED: $s")
                    else -> log("STT download: $s")
                }
            }
        }
    }

    /** Transcribes the bundled synthetic voice note in both modes; reports latency and word error rate. */
    suspend fun sttTranscribe() {
        val wav = File(context.cacheDir, "voice-note.wav")
        context.assets.open("spike/voice-note.wav").use { i -> wav.outputStream().use { i.copyTo(it) } }
        val reference = context.assets.open("spike/voice-note.txt").bufferedReader().readText().trim()
        for (mode in listOf(SpeechRecognizerOptions.Mode.MODE_ADVANCED, SpeechRecognizerOptions.Mode.MODE_BASIC)) {
            val name = modeName(mode)
            try {
                sttClient(mode).use { c ->
                    val status = c.checkStatus()
                    if (status != FeatureStatus.AVAILABLE) { log("STT $name skipped: ${statusName(status)}"); return@use }
                    val t0 = SystemClock.elapsedRealtime()
                    val text = StringBuilder()
                    var partials = 0
                    c.startRecognition(speechRecognizerRequest { audioSource = AudioSource.fromFile(wav) }).collect { r ->
                        when (r) {
                            is SpeechRecognizerResponse.PartialTextResponse -> partials++
                            is SpeechRecognizerResponse.FinalTextResponse -> text.append(r.text).append(' ')
                            is SpeechRecognizerResponse.ErrorResponse -> log("STT $name error: ${r.e.message}")
                            else -> {}
                        }
                    }
                    val ms = SystemClock.elapsedRealtime() - t0
                    val hyp = text.toString().trim()
                    val wer = wer(reference, hyp)
                    log("STT $name: ${ms} ms, partials=$partials, WER=${"%.1f".format(wer * 100)}%")
                    log("  → $hyp")
                    Log.i(BENCH, "stt mode=$name ms=$ms wer=$wer audioSec=${audioSeconds(wav)}")
                }
            } catch (e: Exception) {
                log("STT $name FAILED: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    /** Fallback: platform on-device SpeechRecognizer fed from the WAV file (API 33+ EXTRA_AUDIO_SOURCE). */
    suspend fun platformStt(lang: String = "en-US") = withContext(Dispatchers.Main) {
        val available = android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        log("Platform STT on-device available = $available")
        if (!available) return@withContext
        val wav = File(context.cacheDir, "voice-note.wav")
        context.assets.open("spike/voice-note.wav").use { i -> wav.outputStream().use { i.copyTo(it) } }
        val reference = context.assets.open("spike/voice-note.txt").bufferedReader().readText().trim()
        val pcm = File(context.cacheDir, "voice-note.pcm")
        wav.inputStream().use { inp -> inp.skip(wavDataOffset(wav).toLong()); pcm.outputStream().use { inp.copyTo(it) } }
        val pfd = android.os.ParcelFileDescriptor.open(pcm, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        val rec = android.speech.SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        val t0 = SystemClock.elapsedRealtime()
        val result = kotlinx.coroutines.CompletableDeferred<String>()
        val parts = StringBuilder()
        rec.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(p: android.os.Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(b: android.os.Bundle?) {}
            override fun onEvent(t: Int, b: android.os.Bundle?) {}
            override fun onSegmentResults(b: android.os.Bundle) {
                b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { parts.append(it).append(' ') }
            }
            override fun onEndOfSegmentedSession() { result.complete(parts.toString()) }
            override fun onResults(b: android.os.Bundle?) {
                val t = b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                result.complete(if (parts.isNotEmpty()) parts.toString() else t ?: "")
            }
            override fun onError(e: Int) { if (parts.isNotEmpty()) result.complete(parts.toString()) else result.completeExceptionally(RuntimeException("SpeechRecognizer error $e")) }
        })
        val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(android.speech.RecognizerIntent.EXTRA_AUDIO_SOURCE, pfd)
            putExtra(android.speech.RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
            putExtra(android.speech.RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16_000)
            putExtra(android.speech.RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(android.speech.RecognizerIntent.EXTRA_SEGMENTED_SESSION, android.speech.RecognizerIntent.EXTRA_AUDIO_SOURCE)
        }
        rec.startListening(intent)
        try {
            val hyp = kotlinx.coroutines.withTimeout(60_000) { result.await() }.trim()
            val ms = SystemClock.elapsedRealtime() - t0
            val w = wer(reference, hyp)
            log("Platform STT [$lang]: $ms ms, WER=${"%.1f".format(w * 100)}%")
            log("  → $hyp")
            Log.i(BENCH, "stt mode=PLATFORM ms=$ms wer=$w")
        } catch (e: Exception) {
            log("Platform STT FAILED: ${e.javaClass.simpleName}: ${e.message}")
        } finally { rec.destroy(); pfd.close() }
    }

    /** Lists on-device language support and triggers the en-US pack download if needed. */
    suspend fun platformSttPrepare() = withContext(Dispatchers.Main) {
        val rec = android.speech.SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        rec.checkRecognitionSupport(intent, context.mainExecutor, object : android.speech.RecognitionSupportCallback {
            override fun onSupportResult(r: android.speech.RecognitionSupport) {
                log("Platform STT installed=${r.installedOnDeviceLanguages} pending=${r.pendingOnDeviceLanguages} supported(${r.supportedOnDeviceLanguages.size})=${r.supportedOnDeviceLanguages.take(8)}")
                done.complete(Unit)
            }
            override fun onError(e: Int) { log("Platform STT support check error $e"); done.complete(Unit) }
        })
        kotlinx.coroutines.withTimeoutOrNull(15_000) { done.await() }
        rec.triggerModelDownload(intent)
        log("Platform STT: triggered en-US model download")
        rec.destroy()
    }

    /** Offset of the "data" chunk payload in a RIFF/WAVE file. */
    private fun wavDataOffset(wav: File): Int {
        val b = wav.readBytes().copyOf(4096)
        for (i in 12 until b.size - 8) if (b[i] == 'd'.code.toByte() && b[i + 1] == 'a'.code.toByte() && b[i + 2] == 't'.code.toByte() && b[i + 3] == 'a'.code.toByte()) return i + 8
        return 44
    }

    private fun audioSeconds(wav: File) = (wav.length() - 44) / 32_000.0   // 16 kHz mono 16-bit

    private fun words(s: String) = s.lowercase().replace(Regex("[^a-z0-9' ]"), " ").split(Regex("\\s+")).filter { it.isNotBlank() }

    /** Word error rate via Levenshtein over words. */
    private fun wer(ref: String, hyp: String): Double {
        val r = words(ref); val h = words(hyp)
        if (r.isEmpty()) return 0.0
        var prev = IntArray(h.size + 1) { it }
        for (i in 1..r.size) {
            val cur = IntArray(h.size + 1); cur[0] = i
            for (j in 1..h.size) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (r[i - 1] == h[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[h.size].toDouble() / r.size
    }

    // ---------- 5.3 Embedder: EmbeddingGemma via MediaPipe TextEmbedder ----------

    /** Model is pushed to filesDir/models (never bundled in the APK). */
    private fun embedderModel(): File? =
        File(context.filesDir, "models").listFiles()?.firstOrNull { it.name.endsWith(".task") || it.name.endsWith(".litertlm") }

    suspend fun embedderBenchmark() = withContext(Dispatchers.Default) {
        val model = embedderModel() ?: return@withContext log("Embedder: no model in ${File(context.filesDir, "models")}")
        log("Embedder: loading ${model.name} (${model.length() / 1_000_000} MB)")
        val heap0 = Debug.getNativeHeapAllocatedSize()
        val t0 = SystemClock.elapsedRealtime()
        val embedder = try { TextEmbedder.createFromFile(context, model) } catch (e: Exception) {
            return@withContext log("Embedder load FAILED: ${e.javaClass.simpleName}: ${e.message}")
        }
        val loadMs = SystemClock.elapsedRealtime() - t0
        val nativeMb = (Debug.getNativeHeapAllocatedSize() - heap0) / 1_000_000
        log("Embedder loaded in $loadMs ms (+$nativeMb MB native heap)")

        embedder.use { e ->
            val doc = { title: String -> TextFormatContext.builder().setTaskType(EmbeddingType.RETRIEVAL_DOCUMENT).setRole(TextRole.DOCUMENT).setTitle(title).build() }
            val query = TextFormatContext.builder().setTaskType(EmbeddingType.RETRIEVAL_QUERY).setRole(TextRole.QUERY).build()
            fun vec(text: String, ctx: TextFormatContext) = e.embed(text, ctx).embeddingResult().embeddings().first().floatEmbedding()

            // Latency: 20 runs on a typical chunk (first run = cold).
            val notes = DemoNotes.load(context)
            val sample = notes.first().text
            val times = (1..20).map { val s = SystemClock.elapsedRealtime(); vec(sample, doc("none")); SystemClock.elapsedRealtime() - s }
            val full = vec(sample, doc("none"))
            log("Embedder: dims=${full.size}, cold=${times.first()} ms, warm p50=${p(times.drop(1), 50)} ms p95=${p(times.drop(1), 95)} ms")

            // Retrieval sanity on the 10 Maya notes, 256-dim Matryoshka truncation vs full.
            val docs = notes.map { vec(it.text, doc("none")) }
            val probes = listOf(
                "Why did I turn down the Leeds job?" to "n01",
                "When did I last have a seizure?" to "n02",
                "What did the neurologist tell me about my dose?" to "n04",
                "What do I owe Priya or need to give back?" to "n09",
                "How much was the desk lamp?" to "n08",
                "Where is Daniel's sister's flat?" to "n07",
                "What does Tom need from me and by when?" to "n10",
                "Why was I so tired at work in September?" to "n05",
            )
            for (dims in listOf(full.size, 256, 128)) {
                val dv = docs.map { norm(it.copyOf(dims)) }
                var hit1 = 0; var hit3 = 0
                for ((q, want) in probes) {
                    val qv = norm(vec(q, query).copyOf(dims))
                    val ranked = dv.indices.sortedByDescending { dot(qv, dv[it]) }.map { notes[it].id }
                    if (ranked.first() == want) hit1++
                    if (want in ranked.take(3)) hit3++
                }
                log("Embedder retrieval @${dims}d: top1 $hit1/${probes.size}, top3 $hit3/${probes.size}")
                Log.i(BENCH, "embed dims=$dims top1=$hit1 top3=$hit3 n=${probes.size}")
            }
            Log.i(BENCH, "embed model=${model.name} loadMs=$loadMs nativeMb=$nativeMb cold=${times.first()} p50=${p(times.drop(1), 50)} p95=${p(times.drop(1), 95)}")
        }
    }

    // ---------- 5.4 Brute-force vector search ----------

    suspend fun vectorBenchmark(n: Int = 10_000, dims: Int = 256, k: Int = 10) = withContext(Dispatchers.Default) {
        val rnd = Random(42)
        val data = FloatArray(n * dims)
        for (i in 0 until n) {
            var s = 0f
            for (d in 0 until dims) { val v = rnd.nextFloat() * 2 - 1; data[i * dims + d] = v; s += v * v }
            val inv = 1f / sqrt(s); for (d in 0 until dims) data[i * dims + d] *= inv
        }
        val times = mutableListOf<Double>()
        repeat(30) {
            val q = norm(FloatArray(dims) { rnd.nextFloat() * 2 - 1 })
            val t0 = System.nanoTime()
            topK(data, n, dims, q, k)
            times += (System.nanoTime() - t0) / 1e6
        }
        val warm = times.drop(5).sorted()
        log("Vector search ${n}×$dims top-$k: p50=${"%.2f".format(warm[warm.size / 2])} ms, p95=${"%.2f".format(warm[(warm.size * 95) / 100])} ms, memory=${n * dims * 4 / 1_000_000} MB")
        Log.i(BENCH, "vector n=$n dims=$dims p50=${warm[warm.size / 2]} p95=${warm[(warm.size * 95) / 100]}")
    }

    private fun topK(data: FloatArray, n: Int, dims: Int, q: FloatArray, k: Int): IntArray {
        val bestIdx = IntArray(k) { -1 }; val bestScore = FloatArray(k) { Float.NEGATIVE_INFINITY }
        for (i in 0 until n) {
            var s = 0f; val off = i * dims
            for (d in 0 until dims) s += data[off + d] * q[d]
            if (s > bestScore[k - 1]) {
                var j = k - 1
                while (j > 0 && bestScore[j - 1] < s) { bestScore[j] = bestScore[j - 1]; bestIdx[j] = bestIdx[j - 1]; j-- }
                bestScore[j] = s; bestIdx[j] = i
            }
        }
        return bestIdx
    }

    private fun dot(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s }
    private fun norm(v: FloatArray): FloatArray { val n = sqrt(dot(v, v)); return if (n == 0f) v else FloatArray(v.size) { v[it] / n } }
    private fun p(xs: List<Long>, pct: Int): Long = xs.sorted().let { it[((it.size - 1) * pct) / 100] }

    companion object { const val BENCH = "Brain2Bench" }
}
