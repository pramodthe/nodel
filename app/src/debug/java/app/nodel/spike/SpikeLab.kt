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
import app.nodel.spike.SpikeRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The model lab (benchmarks and model checks), reachable from Settings or over USB with `--es spike <name>`. */
@Composable
fun SpikeLab(
    runner: SpikeRunner,
    context: android.content.Context,
    log: (String) -> Unit,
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
        if (autoSpike != null) runSpike(scope, autoSpike, runner, context, log)
    }

    Column(Modifier.systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Nodel · model lab", style = MaterialTheme.typography.headlineSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // The checks and benchmarks in use; the rest stay reachable over USB (`--es spike <name>`, see runSpike).
            OutlinedButton(enabled = !busy, onClick = { run { runner.status() } }) { Text("Status") }
            OutlinedButton(enabled = !busy, onClick = { run { runner.hello() } }) { Text("Hello") }
            OutlinedButton(enabled = !busy, onClick = { run { SearchBench(context, log).run() } }) { Text("Search") }
            Button(enabled = !busy, onClick = { run { app.nodel.spike.DeviceBench(context, log).b14() } }) { Text("Phone actions") }
            Button(enabled = !busy, onClick = { run { app.nodel.spike.DocBench(context, log).b16() } }) { Text("Documents") }
            Button(enabled = !busy, onClick = { run { app.nodel.spike.RouterBench(context, log).run() } }) { Text("Router") }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
        }
    }
}

private fun runSpike(scope: CoroutineScope, spike: String, runner: SpikeRunner, context: android.content.Context, log: (String) -> Unit) {
    scope.launch {
        try {
            if (spike.startsWith("undo:")) {   // debug: undo an agent action by audit id (cleans up test actions)
                spike.removePrefix("undo:").split(',').mapNotNull { it.trim().toLongOrNull() }.forEach { id ->
                    Log.i("Nodel", "undo $id → ${app.nodel.AppGraph.get(context).agent.undo(id)}")
                }
                return@launch
            }
            // Never the phone's real calendar in a check: Plans and the phone agent read it for questions that reach them, so
            // Maya's made-up one stands in unless one is already set (`--es calendar`).
            val calendar = app.nodel.AppGraph.get(context).phoneCalendar
            if (calendar.debugEvents == null) {
                calendar.debugEvents = context.assets.open("maya_calendar.jsonl").bufferedReader().use { it.readText() }
                log("[calendar] Maya's made-up calendar stands in for the phone's (testdata/maya/calendar.jsonl)")
            }
            when (spike) {
                "status" -> runner.status()
                "download" -> runner.download()
                "warmup" -> runner.warmUp()
                "hello" -> runner.hello()
                "cancel" -> runner.cancel()
                "embed" -> SearchBench(context, log).run()
                "b14" -> app.nodel.spike.DeviceBench(context, log).b14()
                "b14-models" -> app.nodel.spike.DeviceBench(context, log).b14(modelsOnly = true)
                "b14-d1" -> app.nodel.spike.DeviceBench(context, log).b14(d1Only = true)
                "b16" -> app.nodel.spike.DocBench(context, log).b16()
                "router" -> app.nodel.spike.RouterBench(context, log).run()
                "vision" -> app.nodel.spike.VisionBench(context, log).run()
                "b16-fresh" -> app.nodel.spike.DocBench(context, log).b16(fresh = true)
                "voice" -> app.nodel.spike.VoiceBench(context, log).run()
                "speak" -> app.nodel.spike.VoiceBench(context, log).speak()
                "live" -> app.nodel.spike.LiveBench(context, log).run()
                "live-camera" -> app.nodel.spike.LiveBench(context, log).run(camera = true)
                "live-heard" -> app.nodel.spike.LiveHeardBench(context, log).run()
                "live-heard-heldout" -> app.nodel.spike.LiveHeardBench(context, log, "live_heard_heldout").run()
                "live-heard-live" -> app.nodel.spike.LiveHeardBench(context, log, "live_heard_live").run()
                "followups-probe" -> app.nodel.spike.FollowUpProbe(context, log).run()
                "kept" -> app.nodel.spike.HealthBench(context, log, "kept").run()
                "kept-heldout" -> app.nodel.spike.HealthBench(context, log, "kept_heldout").run()
                "voice-verbatim" -> app.nodel.spike.VoiceVerbatimBench(context, log).run()
                "voice-verbatim-heldout" -> app.nodel.spike.VoiceVerbatimBench(context, log, "voice_verbatim_heldout").run()
                "voice-verbatim-screen" -> app.nodel.spike.VoiceVerbatimBench(context, log).screen()
                "tidy" -> app.nodel.spike.MayaDocsBench(context, log).tidy()
                "maya-docs" -> app.nodel.spike.MayaDocsBench(context, log).run()
                "memory" -> app.nodel.spike.MemoryBench(context, log).run()
                "gliner" -> app.nodel.spike.GlinerBench(context, log).run()
                "gliner-names" -> app.nodel.spike.GlinerBench(context, log).names()
                "photo-sort" -> app.nodel.spike.PhotoSortBench(context, log).run()
                "routes" -> app.nodel.spike.RouteBench(context, log).run()
                "health" -> app.nodel.spike.HealthBench(context, log).run()
                "health-heldout" -> app.nodel.spike.HealthBench(context, log, "health_heldout").run()
                "finance" -> app.nodel.spike.HealthBench(context, log, "finance").run()
                "finance-heldout" -> app.nodel.spike.HealthBench(context, log, "finance_heldout").run()
                "finance-heldout2" -> app.nodel.spike.HealthBench(context, log, "finance_heldout2").run()
                "personal" -> app.nodel.spike.HealthBench(context, log, "personal").run()
                "personal-heldout" -> app.nodel.spike.HealthBench(context, log, "personal_heldout").run()
                "personal-heldout2" -> app.nodel.spike.HealthBench(context, log, "personal_heldout2").run()
                "personal-probe" -> app.nodel.spike.PersonalProbe(context, log).run()
                "route-chain" -> app.nodel.spike.RouteChainBench(context, log).run()
                "two-agent" -> app.nodel.spike.HealthBench(context, log, "two_agent").run()
                "notes" -> app.nodel.spike.HealthBench(context, log, "notes").run()
                "notes-heldout" -> app.nodel.spike.HealthBench(context, log, "notes_heldout").run()
                "notes-heldout2" -> app.nodel.spike.HealthBench(context, log, "notes_heldout2").run()
                "notes-heldout3" -> app.nodel.spike.HealthBench(context, log, "notes_heldout3").run()
                "notes-heldout4" -> app.nodel.spike.HealthBench(context, log, "notes_heldout4").run()
                "notes-heldout5" -> app.nodel.spike.HealthBench(context, log, "notes_heldout5").run()
                "general" -> app.nodel.spike.GeneralBench(context, log).run()
                "general-heldout" -> app.nodel.spike.GeneralBench(context, log, "general_heldout").run()
                "general-dates" -> app.nodel.spike.GeneralBench(context, log, "general_dates").run()
                "general-dates-heldout" -> app.nodel.spike.GeneralBench(context, log, "general_dates_heldout").run()
                "plans" -> app.nodel.spike.HealthBench(context, log, "plans").run()
                "plans-probe" -> app.nodel.spike.PlansProbe(context, log).run()
                "plans-heldout" -> app.nodel.spike.HealthBench(context, log, "plans_heldout").run()
                "time" -> app.nodel.spike.HealthBench(context, log, "time").run()
                "time-heldout" -> app.nodel.spike.HealthBench(context, log, "time_heldout").run()
                "actions" -> app.nodel.spike.HealthBench(context, log, "actions").run()
                "actions-heldout" -> app.nodel.spike.HealthBench(context, log, "actions_heldout").run()
                "route-heldout" -> app.nodel.spike.HealthBench(context, log, "route_heldout").run()
                "route-chain-heldout" -> app.nodel.spike.RouteChainBench(context, log, "route_questions_heldout").run()
                "route-heldout2" -> app.nodel.spike.HealthBench(context, log, "route_heldout2").run()
                "route-chain-heldout2" -> app.nodel.spike.RouteChainBench(context, log, "route_questions_heldout2").run()
            }
        } catch (e: Exception) {
            Log.e("Nodel", "auto spike failed", e)
        }
    }
}
