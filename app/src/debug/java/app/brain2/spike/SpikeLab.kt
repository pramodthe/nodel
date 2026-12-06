package app.brain2.spike

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.brain2.demo.DemoMemoryLoader
import app.brain2.spike.Day1Spikes
import app.brain2.spike.SpikeRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Phase-0 model lab (benchmarks and spikes), reachable from the overflow menu or via adb `--es spike`. */
@Composable
fun SpikeLab(
    runner: SpikeRunner,
    day1: Day1Spikes,
    cloud: Boolean,
    lines: List<String>,
    autoSpike: String?,
) {
    // Benchmarks run for minutes: keep this screen on while the lab is open.
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch { try { block() } catch (e: Exception) { Log.e("Brain2", "spike failed", e) } finally { busy = false } }
    }

    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.animateScrollToItem(lines.size - 1) }
    LaunchedEffect(autoSpike) {
        if (autoSpike != null) runSpike(scope, autoSpike, runner, day1)
    }

    Column(Modifier.systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Nodel · model lab", style = MaterialTheme.typography.headlineSmall)
        Text(if (cloud) "Cloud: Fireworks key saved" else "Cloud: no Fireworks key (phone only)", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(enabled = !busy, onClick = { run { runner.status() } }) { Text("Status") }
            OutlinedButton(enabled = !busy, onClick = { run { runner.download() } }) { Text("Download model") }
            OutlinedButton(enabled = !busy, onClick = { run { runner.warmUp() } }) { Text("Warm up") }
            OutlinedButton(enabled = !busy, onClick = { run { runner.hello() } }) { Text("Hello") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.sttStatus() } }) { Text("STT status") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.sttDownload() } }) { Text("STT download") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.sttTranscribe() } }) { Text("STT transcribe") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.embedderBenchmark() } }) { Text("Embedder") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.vectorBenchmark() } }) { Text("Vector 10k") }
            OutlinedButton(enabled = !busy, onClick = { run { benchLoad(day1) } }) { Text("Load 40 golden notes") }
            Button(enabled = !busy, onClick = { run { app.brain2.spike.Day5Bench(day1.context, day1.log).b4() } }) { Text("B4 agent") }
            Button(enabled = !busy, onClick = { run { app.brain2.spike.Day5Bench(day1.context, day1.log).b6() } }) { Text("B6 receipts") }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
        }
    }
}

private fun runSpike(scope: CoroutineScope, spike: String, runner: SpikeRunner, day1: Day1Spikes) {
    scope.launch {
        try {
            if (spike.startsWith("undo:")) {   // debug: undo an agent action by audit id (cleans up test actions)
                spike.removePrefix("undo:").split(',').mapNotNull { it.trim().toLongOrNull() }.forEach { id ->
                    Log.i("Brain2", "undo $id → ${app.brain2.AppGraph.get(day1.context).agent.undo(id)}")
                }
                return@launch
            }
            when (spike) {
                "status" -> runner.status()
                "download" -> runner.download()
                "warmup" -> runner.warmUp()
                "hello" -> runner.hello()
                "cancel" -> runner.cancel()
                "stt-status" -> day1.sttStatus()
                "stt-download" -> day1.sttDownload()
                "stt-download-basic" -> day1.sttDownload(com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions.Mode.MODE_BASIC)
                "stt" -> day1.sttTranscribe()
                "stt-platform" -> day1.platformStt()
                "stt-platform-au" -> day1.platformStt("en-AU")
                "stt-platform-prepare" -> day1.platformSttPrepare()
                "embed" -> day1.embedderBenchmark()
                "vector" -> day1.vectorBenchmark()
                "bench-load" -> benchLoad(day1)
                "b14" -> app.brain2.spike.DeviceBench(day1.context, day1.log).b14()
                "b16" -> app.brain2.spike.DocBench(day1.context, day1.log).b16()
                "b16-fresh" -> app.brain2.spike.DocBench(day1.context, day1.log).b16(fresh = true)
                "b4" -> app.brain2.spike.Day5Bench(day1.context, day1.log).b4()
                "b6" -> app.brain2.spike.Day5Bench(day1.context, day1.log).b6()
            }
        } catch (e: Exception) {
            Log.e("Brain2", "auto spike failed", e)
        }
    }
}

private suspend fun benchLoad(day1: Day1Spikes) {
    val n = DemoMemoryLoader.load(day1.context, app.brain2.AppGraph.get(day1.context))
    day1.log("queued $n golden notes for on-device extraction (keep the app open)")
}


/** Task 49.1: an A2UI surface compiled from the context graph and rendered with Brain2's catalog. `--es spike a2ui[:Name]` */
