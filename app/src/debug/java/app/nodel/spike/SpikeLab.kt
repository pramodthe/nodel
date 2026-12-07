package app.nodel.spike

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
import app.nodel.demo.DemoMemoryLoader
import app.nodel.spike.Day1Spikes
import app.nodel.spike.SpikeRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Phase-0 model lab (benchmarks and spikes), reachable from the overflow menu or via adb `--es spike`. */
@Composable
fun SpikeLab(
    runner: SpikeRunner,
    day1: Day1Spikes,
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
        scope.launch { try { block() } catch (e: Exception) { Log.e("Nodel", "spike failed", e) } finally { busy = false } }
    }

    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.animateScrollToItem(lines.size - 1) }
    LaunchedEffect(autoSpike) {
        if (autoSpike != null) runSpike(scope, autoSpike, runner, day1)
    }

    Column(Modifier.systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Nodel · model lab", style = MaterialTheme.typography.headlineSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // The checks and benchmarks in use; the rest stay reachable over USB (`--es spike <name>`, see runSpike).
            OutlinedButton(enabled = !busy, onClick = { run { runner.status() } }) { Text("Status") }
            OutlinedButton(enabled = !busy, onClick = { run { runner.hello() } }) { Text("Hello") }
            OutlinedButton(enabled = !busy, onClick = { run { day1.embedderBenchmark() } }) { Text("Search") }
            Button(enabled = !busy, onClick = { run { app.nodel.spike.DeviceBench(day1.context, day1.log).b14() } }) { Text("Phone actions") }
            Button(enabled = !busy, onClick = { run { app.nodel.spike.DocBench(day1.context, day1.log).b16() } }) { Text("Documents") }
            Button(enabled = !busy, onClick = { run { app.nodel.spike.RouterBench(day1.context, day1.log).run() } }) { Text("Router") }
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
                    Log.i("Nodel", "undo $id → ${app.nodel.AppGraph.get(day1.context).agent.undo(id)}")
                }
                return@launch
            }
            when (spike) {
                "status" -> runner.status()
                "download" -> runner.download()
                "warmup" -> runner.warmUp()
                "hello" -> runner.hello()
                "cancel" -> runner.cancel()
                "stt-platform" -> day1.platformStt()
                "stt-platform-au" -> day1.platformStt("en-AU")
                "stt-platform-prepare" -> day1.platformSttPrepare()
                "embed" -> day1.embedderBenchmark()
                "vector" -> day1.vectorBenchmark()
                "bench-load" -> benchLoad(day1)
                "b14" -> app.nodel.spike.DeviceBench(day1.context, day1.log).b14()
                "b14-models" -> app.nodel.spike.DeviceBench(day1.context, day1.log).b14(modelsOnly = true)
                "b14-d1" -> app.nodel.spike.DeviceBench(day1.context, day1.log).b14(d1Only = true)
                "b16" -> app.nodel.spike.DocBench(day1.context, day1.log).b16()
                "router" -> app.nodel.spike.RouterBench(day1.context, day1.log).run()
                "vision" -> app.nodel.spike.VisionBench(day1.context, day1.log).run()
                "b16-fresh" -> app.nodel.spike.DocBench(day1.context, day1.log).b16(fresh = true)
                "voice" -> app.nodel.spike.VoiceBench(day1.context, day1.log).run()
                "speak" -> app.nodel.spike.VoiceBench(day1.context, day1.log).speak()
                "live" -> app.nodel.spike.LiveBench(day1.context, day1.log).run()
                "live-camera" -> app.nodel.spike.LiveBench(day1.context, day1.log).run(camera = true)
                "tidy" -> app.nodel.spike.MayaDocsBench(day1.context, day1.log).tidy()
                "maya-docs" -> app.nodel.spike.MayaDocsBench(day1.context, day1.log).run()
                "memory" -> app.nodel.spike.MemoryBench(day1.context, day1.log).run()
                "gliner" -> app.nodel.spike.GlinerBench(day1.context, day1.log).run()
                "photo-sort" -> app.nodel.spike.PhotoSortBench(day1.context, day1.log).run()
                "routes" -> app.nodel.spike.RouteBench(day1.context, day1.log).run()
                "b4" -> app.nodel.spike.Day5Bench(day1.context, day1.log).b4()
                "b6" -> app.nodel.spike.Day5Bench(day1.context, day1.log).b6()
            }
        } catch (e: Exception) {
            Log.e("Nodel", "auto spike failed", e)
        }
    }
}

private suspend fun benchLoad(day1: Day1Spikes) {
    val n = DemoMemoryLoader.load(day1.context, app.nodel.AppGraph.get(day1.context))
    day1.log("queued $n golden notes for on-device extraction (keep the app open)")
}


/** Task 49.1: an A2UI surface compiled from the context graph and rendered with Nodel's catalog. `--es spike a2ui[:Name]` */
