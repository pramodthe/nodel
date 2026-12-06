package app.brain2

import android.app.Activity
import android.content.Intent
import kotlinx.coroutines.launch

/**
 * Test hooks for debug builds, driven by adb extras on MainActivity. Results go to logcat (tags Brain2Debug and
 * Brain2Memory). Release builds have an empty version of this object.
 *
 * - `--ez catalog_tour true`: every card of the A2UI catalogue in Ask, for review (never saved).
 * - `--el trash_note <id>` / `--el purge_trashed <id>`: move a note to the trash, then delete it for good.
 * - `--es memory_add "<text>"`, `--ez memory_dump true [--es memory_ask "<question>"]`, `--ez memory_forget true`,
 *   `--el memory_drop_chat_since <epoch ms>`, `--el note_edit <id> --es note_text "<text>"`.
 * - `--es memory_gold nano|cloud`: the extraction gold set, on the phone's model or the cloud model.
 * - `--ez memory_backfill true`: save every note that is not in memory yet.
 * - `--ez demo_fill true`: fills Brain2 with Maya, the demo persona (see [DemoFill]).
 * - `--ez graph_export true`: writes the memory graph page and its data to the app's external files folder.
 * - `--es memory_export only|all`: exports the memory as one `.rl` file (memories only, or with the notes' text) and
 *   copies it to the app's external files folder, as You → Export my memory does before the share sheet.
 * - `--ez loop_plan true`: check-ins look at the records now; `--ez loop_now true` / `--ei loop_in <seconds>`: every
 *   check-in follow-up is due now / then; `--ez loop_reset true`: empty the loop and start it again.
 */
object DebugHooks {
    /** This build has the model lab: benchmarks and model checks (Settings → Model lab, or adb `--es spike <name>`). */
    const val HAS_LAB = true

    /**
     * The model lab screen.
     *
     * @param lines The log shown on the screen; [log] adds to it.
     * @param autoSpike A benchmark to start at once, from adb (e.g. "b14"); null to wait for a tap.
     */
    @androidx.compose.runtime.Composable
    fun Lab(context: android.content.Context, cloud: Boolean, lines: List<String>, log: (String) -> Unit, autoSpike: String?) {
        app.brain2.spike.SpikeLab(androidx.compose.runtime.remember { app.brain2.spike.SpikeRunner(context, AppGraph.get(context).ai, log) },
            androidx.compose.runtime.remember { app.brain2.spike.Day1Spikes(context, log) }, cloud, lines, autoSpike)
    }

    /** Runs the hooks named in [intent], removing their extras so they run once. */
    fun handle(activity: Activity, intent: Intent, graph: AppGraph) {
        // --ez graph_export true: the memory graph viewer page (Brain2's look) and its data, to <external files>/graph-export.*,
        // for publishing the demo graph.
        intent.getStringExtra("memory_export")?.let { how ->
            intent.removeExtra("memory_export")
            graph.scope.launch {
                runCatching { app.brain2.memory.MemoryExport.export(activity, graph.memory, how == "all", graph.ai.onDeviceModelName()) }
                    .onSuccess { r ->
                        val dir = activity.getExternalFilesDir(null) ?: return@onSuccess
                        r.file.copyTo(java.io.File(dir, r.file.name), overwrite = true)
                        android.util.Log.i("Brain2Debug", "memory export (${if (r.withNoteText) "with" else "without"} note text): " +
                            "${r.file.name} ${r.bytes} bytes ${r.counts} → ${dir}/${r.file.name}")
                    }
                    .onFailure { android.util.Log.w("Brain2Debug", "memory export failed", it) }
            }
        }
        if (intent.getBooleanExtra("graph_export", false)) {
            intent.removeExtra("graph_export")
            graph.scope.launch {
                val dir = activity.getExternalFilesDir(null)
                val (html, data) = graph.memory.use { m ->
                    m.graphHtml(app.brain2.memory.Brain2Memory.USER, title = "Maya's memory", theme = "light", embedded = true) to
                        m.graphData(app.brain2.memory.Brain2Memory.USER).toString()
                }
                java.io.File(dir, "graph-export.html").writeText(app.brain2.graph.GraphSkin.apply(html))
                java.io.File(dir, "graph-export.json").writeText(data)
                android.util.Log.i("Brain2Debug", "graph exported: ${html.length} + ${data.length} chars")
            }
        }
        // --ez wipe_for_test true: memory stops reading the calendar and contacts, then Settings' Delete everything runs
        // (memory, chat, notes, ledger, check-ins). For testing memory from scratch. Restart Brain2 afterwards.
        if (intent.getBooleanExtra("wipe_for_test", false)) {
            intent.removeExtra("wipe_for_test")
            graph.scope.launch {
                app.brain2.memory.MemoryPrefs.setCalendar(activity, false)
                app.brain2.memory.MemoryPrefs.setContacts(activity, false)
                runCatching { app.brain2.settings.deleteEverything(activity.applicationContext, graph) }
                    .onSuccess { android.util.Log.i("Brain2Debug", "wipe_for_test: everything deleted; calendar and contacts off") }
                    .onFailure { android.util.Log.w("Brain2Debug", "wipe_for_test failed", it) }
            }
        }
        // --ez one_agent true|false: the chat as one memory agent, or the router with Brain2's agents (the default).
        if (intent.hasExtra("one_agent")) {
            val on = intent.getBooleanExtra("one_agent", false)
            intent.removeExtra("one_agent")
            app.brain2.memory.MemoryPrefs.setOneAgent(graph.context, on)
            android.util.Log.i("Brain2Eval", "chat: ${if (on) "one memory agent" else "router with Brain2's agents"}")
        }
        // --ez value_facts true|false: memory stores times, dates and counts as facts or not; applies after a restart.
        if (intent.hasExtra("value_facts")) {
            val on = intent.getBooleanExtra("value_facts", false)
            intent.removeExtra("value_facts")
            app.brain2.memory.MemoryPrefs.setValueFacts(graph.context, on)
            android.util.Log.i("Brain2Eval", "value facts ${if (on) "on" else "off"} (restart Nodel to apply)")
        }
        // --es eval_file <scenarios.json> [--es eval_only a,b]: relate-memory's evaluation scenarios (see ScenarioEval).
        intent.getStringExtra("eval_file")?.let { path ->
            val only = intent.getStringExtra("eval_only").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            intent.removeExtra("eval_file"); intent.removeExtra("eval_only")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { app.brain2.memory.ScenarioEval.run(graph, path, only) }.onFailure { android.util.Log.w("Brain2Eval", "eval failed", it) }
            }
        }
        // --ez merge_check true: duplicate merging in a scratch memory (see MergeCheck).
        if (intent.getBooleanExtra("merge_check", false)) {
            intent.removeExtra("merge_check")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { app.brain2.memory.MergeCheck.run(graph) }
        }
        // --ez memory_longterm true: entities, facts, provenance, mentions, preferences (see ShortTermCheck.longTerm).
        if (intent.getBooleanExtra("memory_longterm", false)) {
            intent.removeExtra("memory_longterm")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.brain2.memory.ShortTermCheck.longTerm(graph) }.onFailure { android.util.Log.w("Brain2STM", "longterm failed", it) } }
        }
        // --es memory_query "MATCH …": one read-only query's rows (see ShortTermCheck.query).
        intent.getStringExtra("memory_query")?.let { cy ->
            intent.removeExtra("memory_query")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.brain2.memory.ShortTermCheck.query(graph, cy) }.onFailure { android.util.Log.w("Brain2STM", "query failed", it) } }
        }
        // --es memory_drop_turn "<question>" [--es memory_drop_prefs "a|b"]: removes one test turn (see ShortTermCheck.dropTurn).
        intent.getStringExtra("memory_drop_turn")?.let { q ->
            val prefs = intent.getStringExtra("memory_drop_prefs").orEmpty().split('|')
            intent.removeExtra("memory_drop_turn"); intent.removeExtra("memory_drop_prefs")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.brain2.memory.ShortTermCheck.dropTurn(graph, q, prefs) }.onFailure { android.util.Log.w("Brain2STM", "drop failed", it) } }
        }
        // --ez memory_embeddings true: the current chat's vectors, chunks and vector indexes (see ShortTermCheck.embeddings).
        if (intent.getBooleanExtra("memory_embeddings", false)) {
            intent.removeExtra("memory_embeddings")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.brain2.memory.ShortTermCheck.embeddings(graph) }.onFailure { android.util.Log.w("Brain2STM", "embeddings failed", it) } }
        }
        // --ez memory_recent true: the recent conversation block the chat agent gets now (see ShortTermCheck.recent).
        if (intent.getBooleanExtra("memory_recent", false)) {
            intent.removeExtra("memory_recent")
            val q = intent.getStringExtra("memory_q").orEmpty().also { intent.removeExtra("memory_q") }
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.brain2.memory.ShortTermCheck.recent(graph, q) }.onFailure { android.util.Log.w("Brain2STM", "recent failed", it) } }
        }
        // --ez memory_inspect true: what the real memory holds, read only (see ShortTermCheck.inspect); tag Brain2STM.
        if (intent.getBooleanExtra("memory_inspect", false)) {
            intent.removeExtra("memory_inspect")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.brain2.memory.ShortTermCheck.inspect(graph) }.onFailure { android.util.Log.w("Brain2STM", "inspect failed", it) } }
        }
        // --ez stm_check true: short-term memory checked in a scratch file (see ShortTermCheck); tag Brain2STM.
        if (intent.getBooleanExtra("stm_check", false)) {
            intent.removeExtra("stm_check")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { app.brain2.memory.ShortTermCheck.run(graph) }
        }
        // --es forget_source <id>: memory forgets one source and what was learned only from it (e.g. a "said-…" chat message).
        intent.getStringExtra("forget_source")?.let { id ->
            intent.removeExtra("forget_source")
            graph.scope.launch { runCatching { graph.sources.remove(id) }.onFailure { android.util.Log.w("Brain2Debug", "forget_source failed", it) } }
        }
        // --ez demo_fill true: Maya's notes and documents, for a demo.
        if (intent.getBooleanExtra("demo_fill", false)) {
            intent.removeExtra("demo_fill")
            graph.scope.launch { DemoFill.run(activity.applicationContext, graph) }
        }
        // --ez catalog_tour true shows every A2UI catalogue component in Ask, for review (never saved).
        if (intent.getBooleanExtra("catalog_tour", false)) {
            intent.removeExtra("catalog_tour")
            graph.scope.launch { app.brain2.genui.CatalogTour.run(graph, activity.applicationContext) }
        }
        // For cleaning up after on-phone tests: --el purge_trashed <note id> deletes that note for good
        // with what was learned only from it. Refuses any note that isn't already in the trash.
        intent.getLongExtra("purge_trashed", -1L).takeIf { it > 0 }?.let { id ->
            intent.removeExtra("purge_trashed")
            graph.scope.launch {
                val n = graph.db.notes().get(id)
                if (n?.trashedAt != null) { graph.notes.discard(id); android.util.Log.i("Brain2Debug", "purged trashed note $id") }
                else android.util.Log.w("Brain2Debug", "not purged: note $id is not in the trash")
            }
        }
        // --el trash_note <note id> moves that note to the trash, as the app's button does.
        intent.getLongExtra("trash_note", -1L).takeIf { it > 0 }?.let { id ->
            intent.removeExtra("trash_note")
            graph.scope.launch { graph.notes.trash(id); android.util.Log.i("Brain2Debug", "trashed note $id") }
        }
        // On-phone checks of the memory file (results in logcat, tag Brain2Memory):
        // --es memory_add "<text>" saves and extracts one message; --ez memory_dump true [--es memory_ask "<question>"]
        // logs what memory holds; --ez memory_forget true empties it.
        run {
            val add = intent.getStringExtra("memory_add"); val dump = intent.getBooleanExtra("memory_dump", false)
            val question = intent.getStringExtra("memory_ask"); val forget = intent.getBooleanExtra("memory_forget", false)
            listOf("memory_add", "memory_dump", "memory_ask", "memory_forget").forEach(intent::removeExtra)
            // --es memory_gold nano|cloud: the extraction gold set (gold.json in the app's external files folder) through
            // Gemini Nano, or through cloud Gemini with the names hidden on the phone first.
            intent.getStringExtra("memory_gold")?.let { how ->
                intent.removeExtra("memory_gold")
                activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)   // the gold set takes a while
                val dir = activity.getExternalFilesDir(null) ?: return@let
                val where = if (how == "cloud") app.brain2.memory.Brain2ChatModel.Where.CLOUD else app.brain2.memory.Brain2ChatModel.Where.ON_DEVICE
                graph.scope.launch {
                    app.brain2.memory.MemoryDebug.gold(java.io.File(dir, "gold.json"), java.io.File(dir, "brain2_${how}_results.json"), "brain2-$how") {
                        app.brain2.memory.Brain2ChatModel(app.brain2.memory.AiMemoryModels(graph.ai), graph.db.ledger(), scope = { emptyList() }, where = { where }, patience = 6, trace = true)
                    }
                }
            }
            // --el note_edit <id> --es note_text "<text>": edits a note's text as the note page does (memory learns again).
            intent.getLongExtra("note_edit", -1L).takeIf { it >= 0 }?.let { id ->
                val text = intent.getStringExtra("note_text").orEmpty()
                listOf("note_edit", "note_text").forEach(intent::removeExtra)
                if (text.isNotBlank()) graph.scope.launch { graph.notes.updateText(id, text); android.util.Log.i("Brain2Debug", "edited note $id") }
            }
            // --ez loop_plan true: check-ins look at the records now. --ez loop_now true: every follow-up is due now.
            if (intent.getBooleanExtra("loop_plan", false)) {
                intent.removeExtra("loop_plan")
                graph.scope.launch { app.brain2.agent.loop.Loop.offer(activity, "debug", "plan:${System.currentTimeMillis()}", app.brain2.agent.loop.Loop.PLAN) }
            }
            if (intent.getBooleanExtra("loop_now", false)) {
                intent.removeExtra("loop_now")
                graph.scope.launch { app.brain2.agent.loop.Loop.followUpsIn(activity) }
            }
            // --ei loop_in <seconds>: every follow-up is due then (close Brain2 to see it wake by itself).
            intent.getIntExtra("loop_in", -1).takeIf { it >= 0 }?.let { s ->
                intent.removeExtra("loop_in")
                graph.scope.launch { app.brain2.agent.loop.Loop.followUpsIn(activity, s * 1000L) }
            }
            // --ez loop_look true [--es loop_look_date yyyy-MM-dd]: the evening look-ahead now (at that day; tomorrow by default).
            if (intent.getBooleanExtra("loop_look", false)) {
                val day = intent.getStringExtra("loop_look_date").orEmpty()
                listOf("loop_look", "loop_look_date").forEach(intent::removeExtra)
                graph.scope.launch { app.brain2.agent.loop.Loop.offer(activity, "debug", "look:${System.currentTimeMillis()}", app.brain2.agent.loop.Loop.LOOK, day) }
            }
            // --ez loop_post_now true: posts the newest queued check-in now, ignoring quiet hours and the budget (tests only).
            if (intent.getBooleanExtra("loop_post_now", false)) {
                intent.removeExtra("loop_post_now")
                graph.scope.launch {
                    val dao = app.brain2.agent.loop.Loop.db(activity)
                    val m = dao.queued().lastOrNull() ?: return@launch
                    app.brain2.agent.loop.LoopNotifier.post(activity, listOf(m))?.let { dao.sent(listOf(m.id), System.currentTimeMillis(), it) }
                }
            }
            // --ez loop_reset true: empties the loop (events, timers, messages, runs, budget) and starts it again.
            if (intent.getBooleanExtra("loop_reset", false)) {
                intent.removeExtra("loop_reset")
                graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { app.brain2.agent.loop.Loop.clear(activity); app.brain2.agent.loop.Loop.start(activity) }
            }
            // --el memory_drop_chat_since <epoch ms>: removes the chat messages saved to memory from then on (after a test).
            intent.getLongExtra("memory_drop_chat_since", -1L).takeIf { it >= 0 }?.let { since ->
                intent.removeExtra("memory_drop_chat_since")
                graph.scope.launch { app.brain2.memory.MemoryDebug.dropChatSince(graph.memory, graph.memoryIndex, since) }
            }
            // --ez memory_backfill true: brings memory's sources up to date with every connector (notes, documents…), then
            // learns from them in the foreground. Progress is logged as counts only.
            if (intent.getBooleanExtra("memory_backfill", false)) {
                intent.removeExtra("memory_backfill")
                activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                graph.scope.launch {
                    val (saved, forgotten) = runCatching { graph.sources.sync() }
                        .onFailure { android.util.Log.e("Brain2Memory", "sync failed", it) }.getOrDefault(0 to 0)
                    android.util.Log.i("Brain2Memory", "backfill: $saved source(s) saved, $forgotten forgotten")
                    while (true) {
                        val waiting = runCatching { graph.sources.pending() }.getOrDefault(0)
                        android.util.Log.i("Brain2Memory", "backfill progress: $waiting part(s) waiting")
                        if (waiting == 0) break
                        kotlinx.coroutines.delay(20_000)
                    }
                }
            }
            if (add != null || dump || forget) graph.scope.launch {
                if (forget) app.brain2.memory.MemoryDebug.forget { graph.forgetMemory() }
                if (add != null) app.brain2.memory.MemoryDebug.add(graph.memory, graph.memoryModel, add)
                if (dump) app.brain2.memory.MemoryDebug.dump(graph.memory, graph.memoryIndex, graph.sources, question, scope = { graph.cloudScope() })
            }
        }
    }
}
