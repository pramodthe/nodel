package app.nodel.spike

import android.content.Context
import app.nodel.AppGraph
import app.nodel.live.LiveHeard
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Debug builds only: does Live answer what it hears? Each line of `testdata/maya/live_heard.jsonl` (or
 * `live_heard_heldout.jsonl` with [set] "live_heard_heldout") is a clip said by a macOS voice, English to answer and
 * other languages to leave alone, made and pushed to the app's external `files/live-heard/` by
 * `bench/live/make_heard_clips.py`. LFM3-Omni writes each down as Live does, and [LiveHeard.ignored] decides; nothing
 * is answered, so nothing goes into Ask or memory. Logs each (tag Nodel) and saves `<set>-results.jsonl` in the external
 * files folder. Started with `--es spike live-heard` or `live-heard-heldout`; `live-heard-live` checks LiveBench's own
 * clips (`testdata/maya/live_heard_live.jsonl`: "Yes. Yes. So" and "Um, okay" are left alone, the rest answered).
 */
class LiveHeardBench(private val context: Context, private val log: (String) -> Unit, private val set: String = "live_heard") {
    @Serializable private data class Row(val id: String, val lang: String, val expect: String)

    suspend fun run() {
        val omni = AppGraph.get(context).ai.omni
        val decider = AppGraph.get(context).ai.decider
        if (!omni.isInstalled()) { log("[$set] LFM3-Omni isn't in files/models/"); return }
        val json = Json { ignoreUnknownKeys = true }
        val rows = context.assets.open("spike/$set.jsonl").bufferedReader().readLines().filter { it.isNotBlank() }
            .map { json.decodeFromString(Row.serializer(), it) }
        // "live_heard_live" checks Live's own clips (LiveBench's `files/live/`), where they already are.
        val folder = context.getExternalFilesDir(if (set == "live_heard_live") "live" else "live-heard")
        val out = File(context.getExternalFilesDir(null), "$set-results.jsonl").also { it.writeText("") }
        omni.warmUp()
        var answered = 0; var english = 0; var left = 0; var other = 0
        for (r in rows) {
            val wav = File(folder, "${r.id}.wav")
            if (!wav.exists()) { log("  [$set] ${r.id}: no clip"); continue }
            val said = omni.transcribe(wav).trim()
            val t0 = android.os.SystemClock.elapsedRealtime()
            val why = LiveHeard.ignored(said, asked = false, decider = decider)
            val ms = android.os.SystemClock.elapsedRealtime() - t0
            if (r.expect == "answer") { english++; if (why == null) answered++ } else { other++; if (why != null) left++ }
            out.appendText(buildJsonObject { put("id", r.id); put("lang", r.lang); put("expect", r.expect); put("said", said); put("ignored", why ?: ""); put("check_ms", ms) }.toString() + "\n")
            log("  [$set] ${r.id} (${r.lang}): \"$said\" → ${why ?: "answered"} · checked in $ms ms")
        }
        log("[$set] English answered $answered/$english · other languages left alone $left/$other")
        log("[$set] done")
    }
}
