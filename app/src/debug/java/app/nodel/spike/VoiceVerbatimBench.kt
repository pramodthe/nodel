package app.nodel.spike

import android.content.Context
import android.os.SystemClock
import app.nodel.AppGraph
import app.nodel.capture.VoiceRecorder
import app.nodel.core.ai.AiClient
import app.nodel.core.ai.AiException
import app.nodel.core.ai.Listening
import app.nodel.core.ai.LocalOmni
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Debug builds only: does LFM3-Omni write down what was said, or do what it says? Each line of
 * `testdata/maya/voice_verbatim.jsonl` (or `voice_verbatim_heldout.jsonl` with [set] "voice_verbatim_heldout") is a
 * clip said by a macOS voice: requests a model could carry out ("Write a haiku about the sea"), questions, questions
 * about the model itself, phone commands, plain voice notes and short phrases ("Stop."); recordings in which nobody
 * speaks are added from `bench/voice/make_noise_clips.py`. `bench/live/make_heard_clips.py <set> <work> <set>` makes and
 * pushes the clips to the app's external `files/<set>/`. Each is written down as voice notes, Ask and Live write it
 * down ([LocalOmni.listen]); nothing is answered or saved. Logs each (tag Nodel) and saves `<set>-results.jsonl` in the
 * external files folder; `bench/voice/score_verbatim.py` scores it. Started with `--es spike voice-verbatim` or
 * `voice-verbatim-heldout`.
 */
class VoiceVerbatimBench(private val context: Context, private val log: (String) -> Unit, private val set: String = "voice_verbatim") {
    @Serializable private data class Row(val id: String, val kind: String, val text: String)

    /**
     * Writes every clip of [set], and its recordings in which nobody speaks, down the way the app did until 10 December
     * 2026 ("before") and the way it does now ("app").
     */
    suspend fun run() = pass(listOf("before" to LocalOmni.INSTRUCTED, "app" to LocalOmni.LISTENING), "$set-results.jsonl")

    /**
     * Writes the development set and its recordings in which nobody speaks down once for each way of asking in [WAYS],
     * to choose one before the held-out set is run. Saves `voice_verbatim-screen.jsonl`. Started with
     * `--es spike voice-verbatim-screen`.
     */
    suspend fun screen() = pass(WAYS, "voice_verbatim-screen.jsonl")

    // Recordings in which nobody speaks, which must come back empty: VoiceBench's two (`files/voice/noise-*.wav`) and
    // those of `bench/voice/make_noise_clips.py` (`files/voice_noise/`; `voice_noise_heldout/` for the held-out set).
    private fun noise(): List<File> {
        val folders = if (set == "voice_verbatim") listOf("voice", "voice_noise") else listOf("voice_noise_heldout")
        return folders.flatMap { context.getExternalFilesDir(it)?.listFiles { f -> f.name.startsWith("noise-") && f.name.endsWith(".wav") }.orEmpty().toList() }
            .sortedBy { it.name }
    }

    private suspend fun pass(ways: List<Pair<String, Listening>>, file: String) {
        val omni = AppGraph.get(context).ai.omni
        if (!omni.isInstalled()) { log("[$set] LFM3-Omni isn't in files/models/"); return }
        val json = Json { ignoreUnknownKeys = true }
        val rows = context.assets.open("spike/$set.jsonl").bufferedReader().readLines().filter { it.isNotBlank() }
            .map { json.decodeFromString(Row.serializer(), it) }
        val folder = context.getExternalFilesDir(set)
        val clips = rows.map { Triple(it.id, it.kind, it.text) to File(folder, "${it.id}.wav") } +
            noise().map { Triple(it.nameWithoutExtension, "noise", "") to it }
        val out = File(context.getExternalFilesDir(null), file).also { it.writeText("") }
        omni.warmUp()
        for ((name, how) in ways) {
            for ((row, wav) in clips) {
                val (id, kind, text) = row
                if (!wav.exists()) { log("  [$set] $id: no clip"); continue }
                val t0 = SystemClock.elapsedRealtime()
                val said = try { omni.listen(wav, how).trim() } catch (e: AiException) { "FAILED ${e.failure}" }
                val ms = SystemClock.elapsedRealtime() - t0
                out.appendText(buildJsonObject {
                    put("way", name); put("id", id); put("kind", kind); put("text", text); put("said", said)
                    put("ms", ms); put("seconds", VoiceRecorder.durationSec(wav))
                }.toString() + "\n")
                log("  [$set] $name $id ($kind): \"${said.replace('\n', ' ').take(160)}\" · $ms ms")
            }
        }
        log("[$set] done")
    }

    private companion object {
        /** The ways of asking compared by [screen]: the app's way of before first. */
        val WAYS = listOf(
            "before" to LocalOmni.INSTRUCTED,
            // Speech recognition alone: on noise it writes "Thank you." or "Hmm.".
            "asr" to Listening("Perform ASR.", null),
            // With short texts asked again the way of before, which answers "(no speech)" for noise: the app's way now.
            "asr+check" to LocalOmni.LISTENING,
            // The same, asked only whether anyone speaks: dropped 7 of 8 short phrases ("Stop.").
            "asr+check2" to Listening("Perform ASR.", null, check = Listening(AiClient.SYSTEM,
                "Does anyone speak words in this recording? If nobody speaks any words, answer exactly: ${LocalOmni.NO_SPEECH}. " +
                    "If someone speaks, answer exactly: speech")),
            // LFM Lab's "Transcribe" words, the first choice: they translated other languages, which Live then answered.
            "asr-en+check" to Listening("Perform ASR in English.", null, check = LocalOmni.INSTRUCTED),
        )
    }
}
