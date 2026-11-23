package app.brain2.ui

import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import android.content.Context
import android.speech.SpeechRecognizer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import androidx.work.WorkManager
import app.brain2.AppGraph
import app.brain2.data.Fact
import app.brain2.demo.DemoMemoryLoader
import app.brain2.retrieval.ModelDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ====================================================================== Onboarding (R11, R24)

object Onboarding {
    private fun prefs(c: Context) = c.getSharedPreferences("brain2", Context.MODE_PRIVATE)
    fun done(c: Context) = prefs(c).getBoolean("onboarded", false)
    fun markDone(c: Context) = prefs(c).edit().putBoolean("onboarded", true).apply()
}

@Composable
fun OnboardingScreen(graph: AppGraph, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val needleSpec = remember { app.brain2.ai.ModelInstaller.needle(graph.ai) }
    val llmSpec = remember { app.brain2.ai.ModelInstaller.llm(graph.ai) }
    var needle by remember { mutableStateOf(if (app.brain2.ai.ModelInstaller.installed(needleSpec)) "ready" else "not downloaded") }
    var needleProgress by remember { mutableFloatStateOf(-1f) }
    var llm by remember { mutableStateOf(if (app.brain2.ai.ModelInstaller.installed(llmSpec)) "ready" else "not downloaded") }
    var llmProgress by remember { mutableFloatStateOf(-1f) }
    var embedder by remember { mutableStateOf(if (graph.embedder.isAvailable()) "ready" else "not downloaded") }
    var embedProgress by remember { mutableFloatStateOf(-1f) }
    var demo by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(8.dp))
        Text("Brain2", style = MaterialTheme.typography.headlineMedium)
        Text("Your memory, connected. Only on your phone.", style = MaterialTheme.typography.titleLarge)
        Text("Say or write anything — Brain2 turns it into memories you can ask about. Your notes are understood on this phone, " +
            "by Qwen on the Snapdragon NPU and Cactus Needle, and stored in a Relate graph. Nothing goes to the cloud unless you add your own " +
            "cloud key and ask — and then only redacted text, which you see first.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        StepCard("1 · Cactus Needle (35 MB) — routing and phone actions", needle == "ready",
            if (needleProgress in 0f..0.999f) "Downloading… ${(needleProgress * 100).toInt()}%" else needle, needleProgress) {
            OutlinedButton(enabled = needleProgress !in 0f..0.999f, onClick = {
                scope.launch {
                    needleProgress = 0f
                    needle = try { app.brain2.ai.ModelInstaller.install(needleSpec) { needleProgress = it } } catch (e: Exception) { needleProgress = -1f; "failed: ${e.message}" }
                }
            }) { Text("Download") }
        }
        StepCard("2 · Qwen3.5-4B (2.6 GB) — understands your notes on the NPU", llm == "ready" || llm.startsWith("ready"),
            if (llmProgress in 0f..0.999f) "Downloading… ${(llmProgress * 100).toInt()}%" else llm, llmProgress) {
            OutlinedButton(enabled = llmProgress !in 0f..0.999f, onClick = {
                scope.launch {
                    llmProgress = 0f
                    llm = try { app.brain2.ai.ModelInstaller.install(llmSpec) { llmProgress = it } } catch (e: Exception) { llmProgress = -1f; "failed: ${e.message}" }
                    if (llm == "ready") llm = runCatching { "ready · loaded on the ${graph.ai.local.let { l -> l.warmUp(); l.unit.uppercase() }} " }.getOrDefault("ready")
                }
            }) { Text("Download (Wi-Fi)") }
        }
        StepCard("3 · On-device search model (EmbeddingGemma, 184 MB)", embedder == "ready" || embedder.startsWith("verified") || embedder.startsWith("downloaded"),
            if (embedProgress in 0f..0.999f) "Downloading… ${(embedProgress * 100).toInt()}%" else embedder, embedProgress) {
            OutlinedButton(enabled = embedProgress !in 0f..0.999f, onClick = {
                scope.launch {
                    embedProgress = 0f
                    embedder = try { ModelDownloader.download(ctx, onProgress = { embedProgress = it }) } catch (e: Exception) { embedProgress = -1f; "failed: ${e.message}" }
                    app.brain2.pipeline.EmbedWorker.kick(ctx)
                }
            }) { Text("Download") }
        }
        StepCard("4 · Try it with a demo memory (optional)", demo != null, demo ?: "40 synthetic diary notes from “Maya” — clearly marked as demo data", -1f) {
            OutlinedButton(onClick = { scope.launch { val n = DemoMemoryLoader.load(ctx, graph); demo = "Queued $n notes — they'll be organised while Brain2 is open" } }) { Text("Load demo memory") }
        }
        Button(onClick = { Onboarding.markDone(ctx); onDone() }, modifier = Modifier.fillMaxWidth()) { Text("Start") }
    }
}

@Composable
private fun StepCard(title: String, done: Boolean, status: String, progress: Float, action: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                    tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp)); Text(title, style = MaterialTheme.typography.titleSmall)
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (progress in 0f..0.999f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            if (!done) action()
        }
    }
}

// ====================================================================== Settings (R11.5, R20, task 26)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(graph: AppGraph, onBack: () -> Unit, onReview: () -> Unit, onDeleted: () -> Unit, onLedger: () -> Unit = {}, onActions: () -> Unit = {}) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val drainer by graph.drainer.status.collectAsState()
    val policy by graph.policy.policy.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    var exportAsk by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exported by remember { mutableStateOf<app.brain2.graph.BrainExport.Result?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }
    var cloudOn by remember { mutableStateOf(graph.ai.isCloudConfigured) }
    var cloudAsk by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("You", style = MaterialTheme.typography.displaySmall)
        Row(Modifier.fillMaxWidth().softCard(t).padding(start = 10.dp, end = 18.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Mascot(72.dp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Brain2 lives on this phone", style = MaterialTheme.typography.titleMedium)
                Text("Your notes stay in this app's private storage. Backups are off. Only redacted requests can reach the cloud.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
        YouGroup {
            YouRow(Icons.Outlined.Lock, t.link, "What left this phone", "Every cloud request, with its exact payload", onLedger)
            YouRow(Icons.Outlined.TaskAlt, t.amber, "To-dos and activity", "Reminders Brain2 set, and what it did", onActions)
            YouRow(Icons.Outlined.HelpOutline, t.violet, "Review uncertain memories", "Brain2 wasn't sure; you decide", onReview, last = true)
        }
        Text("On this phone", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            YouStatus("Qwen3.5-4B · GenieX", "Notes, questions, answers — on the Snapdragon NPU",
                if (graph.ai.local.isInstalled()) "ready" + graph.ai.local.unit.takeIf { it.isNotEmpty() }?.let { " · ${it.uppercase()}" }.orEmpty() else "not downloaded",
                graph.ai.local.isInstalled())
            YouStatus("Cactus Needle 3", "Routing and phone actions", if (graph.ai.needle.isInstalled()) "ready" else "not downloaded", graph.ai.needle.isInstalled())
            YouStatus("EmbeddingGemma 300M", "Search", if (graph.embedder.isAvailable()) "ready" else "not downloaded", graph.embedder.isAvailable())
            val stt = SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
            YouStatus("Speech to text", "Voice notes", if (stt) "on-device" else "unavailable, type instead", stt)
            YouStatus("ML Kit text recognition", "Photos and receipts", "bundled", true)
            YouStatus("Cloud (optional)", "Fireworks, your own key: redacted text only, when you ask", if (cloudOn) "on · ${graph.ai.cloudModel.substringAfterLast('/')}" else "off", cloudOn)
            YouStatus("Pipeline", "Policy: ${policy.source}", drainer.lastError ?: "no problems", drainer.lastError == null, last = true)
        }
        Text("Your brain, as a file", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        YouGroup {
            YouRow(Icons.Outlined.IosShare, t.link, if (exporting) "Exporting…" else "Export my brain",
                exported?.let { r -> "${r.file.name} · ${"%.1f".format(r.bytes / 1e6)} MB · " +
                    r.counts.entries.joinToString(", ") { "${it.value} ${it.key}" } }
                    ?: exportError
                    ?: "One Relate .rl file you own. Open it on a laptop with Relate — even let Claude Desktop read it, offline.",
                { if (!exporting) exportAsk = true }, last = true)
        }
        YouGroup {
            YouRow(Icons.Outlined.Lock, t.violet, if (cloudOn) "Cloud tier: on (Fireworks)" else "Add a cloud key (optional)",
                if (cloudOn) "Tap to change or remove your key" else "Brain2 works fully on this phone. A Fireworks key lets you ask a bigger model, with names hidden.",
                { cloudAsk = true }, last = true)
        }
        Row(Modifier.fillMaxWidth().softCard(t).clickable { confirm = true }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            IconDisc(Icons.Outlined.DeleteOutline, t.danger, 40.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Delete everything", style = MaterialTheme.typography.titleMedium, color = t.danger)
                Text("Notes, memories and the ledger. Models stay.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
    }
    if (cloudAsk) {
        var key by remember { mutableStateOf("") }
        var model by remember { mutableStateOf(graph.ai.cloud.model) }
        AlertDialog(
            onDismissRequest = { cloudAsk = false },
            title = { Text("Optional cloud tier") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Fireworks AI (OpenAI-compatible), with your own API key. Brain2 sends only redacted text (names become tokens), " +
                        "only when you tap to ask, and lists every request under “What left this phone”. The key is stored in this app's private storage.")
                    OutlinedTextField(key, { key = it }, label = { Text(if (cloudOn) "New API key (leave empty to keep)" else "Fireworks API key") }, singleLine = true)
                    OutlinedTextField(model, { model = it }, label = { Text("Model") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (key.isNotBlank()) graph.ai.cloud.apiKey = key
                    graph.ai.cloud.model = model
                    cloudOn = graph.ai.isCloudConfigured; cloudAsk = false
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    if (cloudOn) TextButton(onClick = { graph.ai.cloud.apiKey = null; cloudOn = false; cloudAsk = false }) { Text("Remove key", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { cloudAsk = false }) { Text("Cancel") }
                }
            },
        )
    }
    if (exportAsk) {
        var withText by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { exportAsk = false },
            title = { Text("Export your brain?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Brain2 writes your memory graph — people, relationships, memories with your quotes, and dates — " +
                        "into one Relate by Neo4j file. Nothing is uploaded: you choose where it goes in the next step.")
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { withText = !withText }) {
                        androidx.compose.material3.Checkbox(withText, { withText = it })
                        Text("Also include the full text of every note", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    exportAsk = false; exporting = true; exportError = null
                    scope.launch {
                        runCatching { app.brain2.graph.BrainExport.export(ctx, graph, withText) }
                            .onSuccess { r -> exported = r; ctx.startActivity(app.brain2.graph.BrainExport.shareIntent(ctx, r.file)) }
                            .onFailure { e -> exportError = "Export failed: ${e.message?.take(120)}"; android.util.Log.w("Brain2Graph", "export failed", e) }
                        exporting = false
                    }
                }) { Text("Export") }
            },
            dismissButton = { TextButton(onClick = { exportAsk = false }) { Text("Cancel") } },
        )
    }
    if (confirm) {
        var typed by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete everything?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("All notes, recordings, photos, memories, to-dos and the ledger will be permanently deleted from this phone. This cannot be undone. Downloaded Models stay.")
                    OutlinedTextField(typed, { typed = it }, label = { Text("Type DELETE to confirm") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = typed == "DELETE", onClick = {
                    confirm = false
                    scope.launch { deleteEverything(ctx, graph); onDeleted() }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun YouGroup(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().softCard(LocalTokens.current).padding(horizontal = 16.dp, vertical = 4.dp)) { content() }
}

@Composable
private fun YouRow(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, title: String, sub: String, onClick: () -> Unit, last: Boolean = false) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(icon, tint, 40.dp); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = t.faint, modifier = Modifier.size(20.dp))
    }
    if (!last) Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(t.line))
}

@Composable
private fun YouStatus(name: String, role: String, value: String, ok: Boolean, last: Boolean = false) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(role, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Row(Modifier.clip(RoundedCornerShape(50)).background(if (ok) t.ok.copy(alpha = 0.10f) else t.fill).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (ok) t.ok else t.faint)); Spacer(Modifier.width(6.dp))
            Text(value.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall, color = if (ok) t.ok else t.muted, maxLines = 1,
                modifier = Modifier.widthIn(max = 160.dp), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
    if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
}

/** R20.1: wipes the database, media and scheduled work. Models stay (they contain no user data). */
suspend fun deleteEverything(ctx: Context, graph: AppGraph) = withContext(Dispatchers.IO) {
    WorkManager.getInstance(ctx).cancelAllWork()
    graph.db.clearAllTables()
    graph.contextGraph.clear()
    app.brain2.graph.BrainExport.clear(ctx)
    listOf("audio", "photos").forEach { File(ctx.filesDir, it).deleteRecursively() }
    ctx.cacheDir.deleteRecursively()
}

// ====================================================================== Review (R5.4, R14.3, task 24.1)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(graph: AppGraph, onBack: () -> Unit, onOpenNote: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    val items by graph.db.graph().observeReview().collectAsState(initial = emptyList())
    Scaffold(topBar = {
        TopAppBar(title = { Text("Review") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } })
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Brain2 wasn't sure about these, so they're not used in answers until you decide. " +
                    "Usually a low-confidence fact or a name that might be someone you already know.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (items.isEmpty()) item { Text("Nothing to review.", style = MaterialTheme.typography.bodyLarge) }
            items(items, key = { it.id }) { f ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(14.dp)) {
                        FactLine(f) { onOpenNote(f.noteId) }
                        Row {
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { graph.notes.setFactState(f.id, Fact.State.REJECTED) } }) { Text("Forget") }
                            OutlinedButton(onClick = { scope.launch { graph.notes.setFactState(f.id, Fact.State.ACCEPTED) } }) { Text("Keep") }
                        }
                    }
                }
            }
        }
    }
}
