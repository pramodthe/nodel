package app.nodel

import android.app.Activity
import android.content.Intent
import kotlinx.coroutines.launch

/**
 * Test hooks for debug builds, driven by adb extras on MainActivity. Results go to logcat (tags NodelDebug and
 * NodelMemory). Release builds have an empty version of this object.
 *
 * - `--ez catalog_tour true`: every card of the A2UI catalogue in Ask, for review (never saved).
 * - `--el trash_note <id>` / `--el purge_trashed <id>`: move a note to the trash, then delete it for good.
 * - `--es memory_add "<text>"`, `--ez memory_dump true [--es memory_ask "<question>"]`, `--ez memory_forget true`,
 *   `--el memory_drop_chat_since <epoch ms>`, `--el note_edit <id> --es note_text "<text>"`, `--el note_trash <id>`, `--el note_date <id> --es date <day>`, `--es place_add "<name>|<lat>,<lon>"`,
 *   `--es place_enter "<name>"`, `--ez places_dump true`.
 * - `--es memory_gold phone`: the extraction gold set, on the phone's models.
 * - `--ez memory_backfill true`: save every note that is not in memory yet.
 * - `--es source_relearn "note-66,note-67"`: forget what those sources taught and learn them again.
 * - `--ez memory_drop_unstated true [--ez apply true]`: list (or remove) facts no message states.
 * - `--ez tidy_now true [--ez dry_run true]`: run the memory tidy now, or say what it would do.
 * - `--es hub_link "ws://<computer>:8765/phone|<code>"`: link to the Nodel device's hub (link/LinkService); `off` unlinks.
 * - `--es shop_store "http://localhost:8000/shop.html?q={q}"`: the shopping agent searches this test shop (in Chrome) instead of the real one; `off` goes back.
 * - `--es gui_task "<task>" [--es gui_url <page>] [--ei gui_steps 12] [--ei gui_side 1280] [--ei gui_delay 4] [--es gui_unit cpu|npu|auto]`: the on-device screen agent
 *   (agent/screen/ScreenAgent, GUI-Owl 2B) does the task on the screen, after opening the page in Chrome or waiting; log tag NodelScreen.
 *   `--ez gui_stop true` stops it. Only on test pages and system apps: its log names what is on the screen.
 * - `--ez health_demo true|false`: today's Health for Maya, steps as a stand-in (see [DemoHealth]).
 * - `--ez demo_fill true`: fills Nodel with Maya, the demo persona (see [DemoFill]); `--es notes_add <file>`: adds the
 *   notes in `<external files>/<file>` (one `{"date", "kind", "text"}` a line) that aren't in Nodel yet; `--es
 *   notes_remove <file>` deletes them again, with what was learned only from them.
 * - `--ez graph_export true`: writes the memory graph page and its data to the app's external files folder.
 * - `--es your_name "Maya Hart"`: saves the user's name and folds the people memory knows by it into the user.
 * - `--es memory_export only|all`: exports the memory as one `.rl` file (memories only, or with the notes' text) and
 *   copies it to the app's external files folder, as You → Export my memory does before the share sheet.
 * - `--ez loop_plan true`: check-ins look at the records now; `--ez loop_now true` / `--ei loop_in <seconds>`: every
 *   check-in follow-up is due now / then; `--ez loop_post_now true`: post the newest queued check-in now, ignoring quiet
 *   hours and the budget; `--ez loop_reset true`: empty the loop and start it again; `--ez loop_on true|false`: check-ins
 *   on or off; `--ez outcomes_dump true`: every follow-up question's outcome; `--es loop_answer ignored|later|acted|kept|
 *   not_yet|dropped`: answer the newest sent check-in as its notification would (`ignored` is a swipe);
 *   `--es todo_done "Return Priya's Overstory"`: add that to-do and tick it off as the To-dos screen does
 *   (`--es todo_open "…"` opens it again, `--es todo_remove "…"` deletes it).
 * - `--ei model_bg_check <seconds>`: close LFM3, then try it from a background job after that many seconds (send Nodel
 *   to the background meanwhile) and log what Android allowed ([app.nodel.spike.BackgroundModelCheck]).
 */
object DebugHooks {
    /** This build has the model lab: benchmarks and model checks (Settings → Model lab, or adb `--es spike <name>`). */
    const val HAS_LAB = true

    /** Debug builds have demo mode ([DemoMode]): You → Demo mode, `--ez demo_mode true|false`. */
    const val HAS_DEMO_MODE = true

    /** True while demo mode is on ([DemoMode.on]). */
    fun demoMode(context: android.content.Context): Boolean = DemoMode.on(context)

    /** Turns demo mode on or off ([DemoMode.set]); returns what changed. */
    suspend fun setDemoMode(context: android.content.Context, graph: AppGraph, on: Boolean): String = DemoMode.set(context, graph, on)

    /**
     * The model lab screen.
     *
     * @param lines The log shown on the screen; [log] adds to it.
     * @param autoSpike A benchmark to start at once, from adb (e.g. "b14"); null to wait for a tap.
     */
    @androidx.compose.runtime.Composable
    fun Lab(context: android.content.Context, lines: List<String>, log: (String) -> Unit, autoSpike: String?) {
        app.nodel.spike.SpikeLab(androidx.compose.runtime.remember { app.nodel.spike.SpikeRunner(context, AppGraph.get(context).ai, log) },
            context, log, lines, autoSpike)
    }

    /** Runs the hooks named in [intent], removing their extras so they run once. */
    fun handle(activity: Activity, intent: Intent, graph: AppGraph) {
        intent.getStringExtra("gui_task")?.let { task ->
            intent.removeExtra("gui_task")
            val url = intent.getStringExtra("gui_url")
            val steps = intent.getIntExtra("gui_steps", 12)
            val side = intent.getIntExtra("gui_side", app.nodel.core.ai.LocalGuiAgent.SCREEN_SIDE)
            val wait = intent.getIntExtra("gui_delay", 4)
            val unit = intent.getStringExtra("gui_unit")
            graph.scope.launch {
                if (unit != null) app.nodel.agent.screen.ScreenAgent.useUnit(activity.applicationContext, unit.takeUnless { it == "auto" })
                if (url != null) app.nodel.agent.screen.ScreenAgent.openPage(activity.applicationContext, url)
                kotlinx.coroutines.delay(wait * 1000L)
                app.nodel.agent.screen.ScreenAgent.run(activity.applicationContext, task, steps, side)
            }
        }
        if (intent.getBooleanExtra("gui_stop", false)) { intent.removeExtra("gui_stop"); app.nodel.agent.screen.ScreenAgent.stop() }
        intent.getStringExtra("shop_store")?.let { v ->
            intent.removeExtra("shop_store")
            app.nodel.shop.Shopping.debugSearch = v.takeUnless { it == "off" }
            android.util.Log.i("NodelDebug", "shop store: $v")
        }
        intent.getStringExtra("hub_link")?.let { v ->
            intent.removeExtra("hub_link")
            if (v == "off") app.nodel.link.Link.clear(activity)
            else v.split('|', limit = 2).let { app.nodel.link.Link.set(activity, it[0], it.getOrElse(1) { "" }) }
            // Android 17: the user allows Nodel onto the home network (the link connects once Nodel is back on screen).
            if (v != "off" && !app.nodel.link.Link.canReach(activity)) activity.requestPermissions(arrayOf(app.nodel.link.Link.LOCAL_NETWORK), 4410)
            // The address only: the code stays out of the log.
            android.util.Log.i("NodelDebug", "hub link: ${if (v == "off") "off" else v.substringBefore('|')}")
        }
        // --ez graph_export true: the memory graph viewer page (Nodel's look) and its data, to <external files>/graph-export.*,
        // for publishing the demo graph.
        intent.getStringExtra("memory_export")?.let { how ->
            intent.removeExtra("memory_export")
            graph.scope.launch {
                // --es parts HEALTH,MONEY,PLANS,PERSONAL: the agents' parts to include (default: all but PERSONAL).
                val parts = intent.getStringExtra("parts")?.split(',')?.mapNotNull { n -> app.nodel.memory.MemoryExport.Part.entries.firstOrNull { it.name == n.trim() } }?.toSet()
                    ?: app.nodel.memory.MemoryExport.DEFAULT_PARTS
                runCatching { app.nodel.memory.MemoryExport.export(activity, graph.memory, how == "all", graph.ai.onDeviceModelName(), parts) }
                    .onSuccess { r ->
                        val dir = activity.getExternalFilesDir(null) ?: return@onSuccess
                        r.file.copyTo(java.io.File(dir, r.file.name), overwrite = true)
                        android.util.Log.i("NodelDebug", "memory export (${if (r.withNoteText) "with" else "without"} note text): " +
                            "${r.file.name} ${r.bytes} bytes ${r.counts} → ${dir}/${r.file.name}")
                    }
                    .onFailure { android.util.Log.w("NodelDebug", "memory export failed", it) }
            }
        }
        // --es your_name "Maya Hart": save the user's name and fold the people memory knows by it into the user.
        intent.getStringExtra("your_name")?.let { name ->
            intent.removeExtra("your_name")
            app.nodel.memory.MemoryPrefs.setYourName(activity, name)
            graph.scope.launch {
                val folded = runCatching { graph.memory.use { app.nodel.memory.YourName.fold(it, name) } }
                android.util.Log.i("NodelDebug", "your name \"$name\": folded ${folded.getOrNull() ?: folded.exceptionOrNull()}")
            }
        }
        if (intent.getBooleanExtra("graph_export", false)) {
            intent.removeExtra("graph_export")
            graph.scope.launch {
                val dir = activity.getExternalFilesDir(null)
                val html = app.nodel.graph.viewerPage(graph, "Maya's memory")
                val data = graph.memory.use { m -> m.graphData(app.nodel.memory.NodelMemory.USER).toString() }
                java.io.File(dir, "graph-export.html").writeText(app.nodel.graph.GraphSkin.apply(html))
                java.io.File(dir, "graph-export.json").writeText(data)
                android.util.Log.i("NodelDebug", "graph exported: ${html.length} + ${data.length} chars")
            }
        }
        // --ez wipe_for_test true: memory stops reading the calendar and contacts, then Settings' Delete everything runs
        // (memory, chat, notes, ledger, check-ins). For testing memory from scratch. Restart Nodel afterwards.
        if (intent.getBooleanExtra("wipe_for_test", false)) {
            intent.removeExtra("wipe_for_test")
            graph.scope.launch {
                app.nodel.memory.MemoryPrefs.setCalendar(activity, false)
                app.nodel.memory.MemoryPrefs.setContacts(activity, false)
                runCatching { app.nodel.settings.deleteEverything(activity.applicationContext, graph) }
                    .onSuccess { android.util.Log.i("NodelDebug", "wipe_for_test: everything deleted; calendar and contacts off") }
                    .onFailure { android.util.Log.w("NodelDebug", "wipe_for_test failed", it) }
            }
        }
        // --ez value_facts true|false: memory stores times, dates and counts as facts or not; applies after a restart.
        if (intent.hasExtra("value_facts")) {
            val on = intent.getBooleanExtra("value_facts", false)
            intent.removeExtra("value_facts")
            app.nodel.memory.MemoryPrefs.setValueFacts(graph.context, on)
            android.util.Log.i("NodelEval", "value facts ${if (on) "on" else "off"} (restart Nodel to apply)")
        }
        // --ez health_ontology_check true: does Relate on the phone enforce Health's ontology, in a scratch file (see HealthOntologyCheck).
        if (intent.getBooleanExtra("health_ontology_check", false)) {
            intent.removeExtra("health_ontology_check")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { app.nodel.memory.HealthOntologyCheck.run(graph) }
        }
        // --ez merge_check true: duplicate merging in a scratch memory (see MergeCheck).
        if (intent.getBooleanExtra("merge_check", false)) {
            intent.removeExtra("merge_check")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { app.nodel.memory.MergeCheck.run(graph) }
        }
        // --ez memory_longterm true: entities, facts, provenance, mentions, preferences (see ShortTermCheck.longTerm).
        if (intent.getBooleanExtra("memory_longterm", false)) {
            intent.removeExtra("memory_longterm")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.nodel.memory.ShortTermCheck.longTerm(graph) }.onFailure { android.util.Log.w("NodelSTM", "longterm failed", it) } }
        }
        // --es memory_query "MATCH …": one read-only query's rows (see ShortTermCheck.query).
        intent.getStringExtra("memory_query")?.let { cy ->
            intent.removeExtra("memory_query")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.nodel.memory.ShortTermCheck.query(graph, cy) }.onFailure { android.util.Log.w("NodelSTM", "query failed", it) } }
        }
        // --es memory_drop_turn "<question>" [--es memory_drop_prefs "a|b"]: removes one test turn (see ShortTermCheck.dropTurn).
        intent.getStringExtra("memory_drop_turn")?.let { q ->
            val prefs = intent.getStringExtra("memory_drop_prefs").orEmpty().split('|')
            intent.removeExtra("memory_drop_turn"); intent.removeExtra("memory_drop_prefs")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.nodel.memory.ShortTermCheck.dropTurn(graph, q, prefs) }.onFailure { android.util.Log.w("NodelSTM", "drop failed", it) } }
        }
        // --ez memory_drop_question_facts true [--ez apply true]: what memory learned from questions asked in the chat;
        // listed, or removed with apply (see ShortTermCheck.dropQuestionFacts).
        if (intent.getBooleanExtra("memory_drop_question_facts", false)) {
            val apply = intent.getBooleanExtra("apply", false)
            intent.removeExtra("memory_drop_question_facts"); intent.removeExtra("apply")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { app.nodel.memory.ShortTermCheck.dropQuestionFacts(graph, apply) }.onFailure { android.util.Log.w("NodelSTM", "drop failed", it) }
            }
        }
        // --es place_add "Boots Pharmacy|50.8226,-0.1406": saves a place with a given location (Maya's demo places are
        // synthetic); --es place_enter "Boots Pharmacy": as if the user arrived there (a geofence's event); --ez places_dump.
        intent.getStringExtra("place_add")?.let { arg ->
            intent.removeExtra("place_add")
            graph.scope.launch {
                val name = arg.substringBefore('|').trim()
                val (lat, lon) = arg.substringAfter('|').split(',').map { it.trim().toDouble() }
                graph.db.places().put(app.nodel.core.data.Place(name = name, lat = lat, lon = lon, source = "demo", createdAt = System.currentTimeMillis()))
                android.util.Log.i("NodelPlaces", "place added: $name ($lat, $lon); watching ${app.nodel.places.PlaceFences.sync(activity.applicationContext)}")
            }
        }
        intent.getStringExtra("place_enter")?.let { name ->
            intent.removeExtra("place_enter")
            graph.scope.launch {
                val p = graph.db.places().named(name)
                if (p == null) android.util.Log.i("NodelPlaces", "no place named $name")
                else { app.nodel.places.PlaceFences.arrived(activity.applicationContext, p.id); android.util.Log.i("NodelPlaces", "arrived at ${p.name}") }
            }
        }
        // --ez places_on true|false: place reminders on or off, as the switch in You → Places does (asks no permission).
        if (intent.hasExtra("places_on")) {
            val on = intent.getBooleanExtra("places_on", false); intent.removeExtra("places_on")
            graph.scope.launch { app.nodel.places.PlaceFences.setOn(activity.applicationContext, on); android.util.Log.i("NodelPlaces", "place reminders ${if (on) "on" else "off"}") }
        }
        if (intent.getBooleanExtra("places_dump", false)) {
            intent.removeExtra("places_dump")
            graph.scope.launch {
                graph.db.places().all().forEach { android.util.Log.i("NodelPlaces", "place ${it.id}: ${it.name} (${it.lat}, ${it.lon}) r=${it.radiusM} ${it.source}") }
                android.util.Log.i("NodelPlaces", "places on=${app.nodel.places.PlaceFences.on(activity.applicationContext)} permitted=${app.nodel.places.PlaceFences.permitted(activity.applicationContext)}")
            }
        }
        // --ez map_grow true: grows the map of the user's places now (maps/Maps), on or off, Wi-Fi or not; --ez map_delete true
        // deletes it; --ez maps_auto true|false sets "Download maps for my places".
        if (intent.hasExtra("maps_auto")) {
            graph.maps.auto = intent.getBooleanExtra("maps_auto", false); intent.removeExtra("maps_auto")
            android.util.Log.i("NodelMaps", "maps for my places: ${graph.maps.auto}")
        }
        if (intent.getBooleanExtra("map_grow", false)) {
            intent.removeExtra("map_grow")
            graph.scope.launch {
                runCatching { graph.maps.growToPlaces(force = true) }.onSuccess { android.util.Log.i("NodelMaps", "map: $it; ${graph.maps.status()}") }
                    .onFailure { android.util.Log.w("NodelMaps", "map didn't grow", it) }
            }
        }
        if (intent.getBooleanExtra("map_delete", false)) {
            intent.removeExtra("map_delete")
            graph.scope.launch { graph.maps.delete(); android.util.Log.i("NodelMaps", "map deleted") }
        }
        // --es map_query "<cypher>": runs Cypher on the map of the user's places; rows to logcat.
        intent.getStringExtra("map_query")?.let { q ->
            intent.removeExtra("map_query")
            graph.scope.launch {
                val t0 = System.nanoTime()
                runCatching { graph.maps.use { db -> val t1 = System.nanoTime(); db.runRaw(q).also { android.util.Log.i("NodelMaps", "query ran in ${(System.nanoTime() - t1) / 1_000_000} ms") } } }
                    .onSuccess { rows -> android.util.Log.i("NodelMaps", "query: ${rows.size} rows (${(System.nanoTime() - t0) / 1_000_000} ms with opening)"); rows.take(40).forEach { android.util.Log.i("NodelMaps", "  $it") } }
                    .onFailure { android.util.Log.w("NodelMaps", "query failed", it) }
            }
        }
        // --es here "<lat>,<lon>" | off: a made-up "where you are" for "near me" (maps/Maps.here), so tests never read the
        // phone's real location; "off" goes back to the phone's.
        intent.getStringExtra("here")?.let { v ->
            intent.removeExtra("here")
            graph.maps.debugHere = v.takeUnless { it == "off" }
            android.util.Log.i("NodelMaps", "here: ${graph.maps.debugHere ?: "the phone's location"}")
        }
        // --es calendar maya | off: a made-up calendar for answers (core/time/PhoneCalendar: Plans' and the phone agent's), Maya's events from
        // testdata/maya/calendar.jsonl (copied to the debug assets), so tests never read the phone's real calendar; "off"
        // goes back to the phone's. While it is set, the phone agent doesn't change the phone's calendar either.
        intent.getStringExtra("calendar")?.let { v ->
            intent.removeExtra("calendar")
            graph.phoneCalendar.debugEvents = if (v == "off") null
                else graph.context.assets.open("${v}_calendar.jsonl").bufferedReader().use { it.readText() }
            android.util.Log.i("NodelPlansAsk", "calendar: ${if (v == "off") "the phone's" else "$v's, ${app.nodel.core.time.PhoneCalendar.parse(graph.phoneCalendar.debugEvents!!).size} events"}")
        }
        // --es interests "todos,health,documents,places,voice" | all: what Nodel helps with (settings/Onboarding.interests),
        // as picked in onboarding; "all" clears the pick, so Home shows everything.
        intent.getStringExtra("interests")?.let { v ->
            intent.removeExtra("interests")
            app.nodel.settings.Onboarding.setInterests(activity, if (v == "all") null else v.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet())
            android.util.Log.i("NodelDebug", "interests: ${app.nodel.settings.Onboarding.interests(activity) ?: "all"}")
        }
        // --ez patterns_dump true: the patterns in the notes (patterns/PatternRules), each with its card's lines, to logcat.
        if (intent.getBooleanExtra("patterns_dump", false)) {
            intent.removeExtra("patterns_dump")
            graph.scope.launch {
                runCatching { app.nodel.patterns.Patterns(graph).find() }.onSuccess { list ->
                    android.util.Log.i("NodelPatterns", "${list.size} patterns")
                    list.forEach { p -> app.nodel.patterns.PatternRules.lines(p, java.time.LocalDate.now()).forEach { android.util.Log.i("NodelPatterns", "  ${it.kind}: ${it.text}") } }
                }.onFailure { android.util.Log.w("NodelPatterns", "patterns failed", it) }
            }
        }
        // --ez web_map true: only Maya's map for the web demo (memory/WebExport.mapJson), to <external files>/nodel-map-web.json.
        if (intent.getBooleanExtra("web_map", false)) {
            intent.removeExtra("web_map")
            graph.scope.launch {
                runCatching { app.nodel.memory.WebExport.mapJson(activity.applicationContext, graph) }
                    .onSuccess { (f, n) -> android.util.Log.i("NodelDebug", "web map: $n streets, ${f.length()} bytes → $f") }
                    .onFailure { android.util.Log.w("NodelDebug", "web map failed", it) }
            }
        }
        // --ez web_export true: Maya's memory graph as JSON for the web demo, and its graph page (memory/WebExport), to <external files>.
        if (intent.getBooleanExtra("web_export", false)) {
            intent.removeExtra("web_export")
            // The web demo is Maya's made-up memory: with Nodel learning from the phone's calendar or starred contacts,
            // memory holds the owner's real events and people, so the export would publish them. Refused until both are off.
            if (app.nodel.memory.MemoryPrefs.calendar(activity) || app.nodel.memory.MemoryPrefs.contacts(activity)) {
                android.util.Log.w("NodelDebug", "web export refused: turn off Learn from my calendar and Learn from my starred contacts first, " +
                    "or the owner's real events and contacts would be in the published demo")
            } else graph.scope.launch {
                runCatching { app.nodel.memory.WebExport.export(activity.applicationContext, graph.memory) }
                    .onSuccess { (f, n, r) -> android.util.Log.i("NodelDebug", "web export: $n nodes, $r relationships, ${f.length()} bytes → $f") }
                    .onFailure { android.util.Log.w("NodelDebug", "web export failed", it) }
                runCatching { app.nodel.memory.WebExport.graphPage(activity.applicationContext, graph) }
                    .onSuccess { (f, n) -> android.util.Log.i("NodelDebug", "web graph: $n shown, ${f.length()} bytes → $f") }
                    .onFailure { android.util.Log.w("NodelDebug", "web graph failed", it) }
                runCatching { app.nodel.memory.WebExport.mapJson(activity.applicationContext, graph) }
                    .onSuccess { (f, n) -> android.util.Log.i("NodelDebug", "web map: $n streets, ${f.length()} bytes → $f") }
                    .onFailure { android.util.Log.w("NodelDebug", "web map failed", it) }
            }
        }
        // --ez answers_clear true: removes every verdict on Nodel's answers (memory/AnswerMemory), e.g. a test's.
        if (intent.getBooleanExtra("answers_clear", false)) {
            intent.removeExtra("answers_clear")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { android.util.Log.i("NodelDebug", "answers cleared: ${graph.answers.clearAll()} verdict(s)") }
        }
        // --ez tidy_now true [--ez dry_run true]: runs the memory tidy now (see MemoryTidy), or only says what it would do.
        if (intent.getBooleanExtra("tidy_now", false)) {
            val dry = intent.getBooleanExtra("dry_run", false)
            intent.removeExtra("tidy_now"); intent.removeExtra("dry_run")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { app.nodel.memory.MemoryTidy(graph, activity.applicationContext).run(dryRun = dry) }
                    .onFailure { android.util.Log.w(app.nodel.memory.MemoryTidy.TAG, "tidy failed", it) }
            }
        }
        // --ez memory_drop_unstated true [--ez apply true]: facts no message states (left by deleted test chats); listed,
        // or removed with apply (see ShortTermCheck.dropUnstated).
        if (intent.getBooleanExtra("memory_drop_unstated", false)) {
            val apply = intent.getBooleanExtra("apply", false)
            intent.removeExtra("memory_drop_unstated"); intent.removeExtra("apply")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { app.nodel.memory.ShortTermCheck.dropUnstated(graph, apply) }.onFailure { android.util.Log.w("NodelSTM", "drop failed", it) }
            }
        }
        // --ez memory_cue_check true [--ez apply true]: current facts their own messages don't support (FactCues);
        // listed, or removed with apply (see CueCheck). Back up memory first.
        if (intent.getBooleanExtra("memory_cue_check", false)) {
            val apply = intent.getBooleanExtra("apply", false)
            intent.removeExtra("memory_cue_check"); intent.removeExtra("apply")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { app.nodel.memory.CueCheck.run(graph, apply) }.onFailure { android.util.Log.w("NodelCues", "cue check failed", it) }
            }
        }
        // --ez memory_embeddings true: the current chat's vectors, chunks and vector indexes (see ShortTermCheck.embeddings).
        if (intent.getBooleanExtra("memory_embeddings", false)) {
            intent.removeExtra("memory_embeddings")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.nodel.memory.ShortTermCheck.embeddings(graph) }.onFailure { android.util.Log.w("NodelSTM", "embeddings failed", it) } }
        }
        // --ez memory_recent true: the recent conversation block the chat agent gets now (see ShortTermCheck.recent).
        if (intent.getBooleanExtra("memory_recent", false)) {
            intent.removeExtra("memory_recent")
            val q = intent.getStringExtra("memory_q").orEmpty().also { intent.removeExtra("memory_q") }
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.nodel.memory.ShortTermCheck.recent(graph, q) }.onFailure { android.util.Log.w("NodelSTM", "recent failed", it) } }
        }
        // --ez memory_inspect true: what the real memory holds, read only (see ShortTermCheck.inspect); tag NodelSTM.
        if (intent.getBooleanExtra("memory_inspect", false)) {
            intent.removeExtra("memory_inspect")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.nodel.memory.ShortTermCheck.inspect(graph) }.onFailure { android.util.Log.w("NodelSTM", "inspect failed", it) } }
        }
        // --ez stm_check true: short-term memory checked in a scratch file (see ShortTermCheck); tag NodelSTM.
        if (intent.getBooleanExtra("stm_check", false)) {
            intent.removeExtra("stm_check")
            graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { app.nodel.memory.ShortTermCheck.run(graph) }
        }
        // --es forget_source <id>: memory forgets one source and what was learned only from it (e.g. a "said-…" chat message).
        intent.getStringExtra("forget_source")?.let { id ->
            intent.removeExtra("forget_source")
            graph.scope.launch { runCatching { graph.sources.remove(id) }.onFailure { android.util.Log.w("NodelDebug", "forget_source failed", it) } }
        }
        // --es source_break "note-42:parts" (or ":marks"): leaves a source as a kill mid-save would, to test that the next
        // start saves it again: "parts" removes its parts, "marks" clears whether each part waits to be learned.
        intent.getStringExtra("source_break")?.let { arg ->
            intent.removeExtra("source_break")
            val (id, how) = arg.split(':').let { it[0] to it.getOrElse(1) { "parts" } }
            graph.scope.launch {
                val cy = if (how == "marks") "MATCH (c:Source {source_id: \$id})-[:HAS_MESSAGE]->(m:Message) SET m.extracted = null RETURN count(m) AS n"
                    else "MATCH (c:Source {source_id: \$id})-[:HAS_MESSAGE]->(m:Message) DETACH DELETE m RETURN count(*) AS n"
                val r = runCatching { graph.memory.use { m -> m.client.db.runRaw(cy, mapOf("id" to id)) } }
                android.util.Log.i("NodelDebug", "source_break $id ($how): ${r.getOrNull()?.firstOrNull()?.get("n") ?: r.exceptionOrNull()}")
            }
        }
        // --es source_relearn "note-66,note-67": forgets what those sources taught and learns them again (as if new), e.g.
        // after a change to how memory learns; the sync puts them back and the drainer learns them.
        intent.getStringExtra("source_relearn")?.let { arg ->
            intent.removeExtra("source_relearn")
            graph.scope.launch {
                val ids = arg.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                ids.forEach { id -> runCatching { graph.sources.remove(id) } }
                val (saved, _) = graph.sources.sync()
                android.util.Log.i("NodelDebug", "source_relearn: ${ids.size} forgotten, $saved saved again to learn")
            }
        }
        // --es notes_add <file>: adds the notes in <external files>/<file>, one JSON object a line ({"date", "kind", "text"}),
        // that aren't in Nodel yet, as typed notes on their dates (e.g. a held-out set's synthetic notes).
        intent.getStringExtra("notes_add")?.let { name ->
            intent.removeExtra("notes_add")
            graph.scope.launch {
                val file = java.io.File(activity.getExternalFilesDir(null), name)
                var added = 0
                file.takeIf { it.exists() }?.readLines().orEmpty().filter { it.isNotBlank() }.forEach { line ->
                    val o = kotlinx.serialization.json.Json.parseToJsonElement(line) as kotlinx.serialization.json.JsonObject
                    val text = (o["text"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim() ?: return@forEach
                    val date = java.time.LocalDate.parse((o["date"] as kotlinx.serialization.json.JsonPrimitive).content)
                    val kind = if ((o["kind"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "voice") app.nodel.core.data.Note.Kind.VOICE else app.nodel.core.data.Note.Kind.TEXT
                    if (graph.db.notes().idWithText(text) == null) { graph.notes.addText(text, date, kind = kind); added++ }
                }
                android.util.Log.i("NodelDebug", "notes_add: $added note(s) added from $name")
            }
        }
        // --es notes_remove <file>: deletes the notes whose text is a line of <external files>/<file> (as notes_add reads
        // it), with what was learned only from them: to take a test's notes out again.
        intent.getStringExtra("notes_remove")?.let { name ->
            intent.removeExtra("notes_remove")
            graph.scope.launch {
                var removed = 0
                java.io.File(activity.getExternalFilesDir(null), name).takeIf { it.exists() }?.readLines().orEmpty().filter { it.isNotBlank() }.forEach { line ->
                    val o = kotlinx.serialization.json.Json.parseToJsonElement(line) as kotlinx.serialization.json.JsonObject
                    val text = (o["text"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim() ?: return@forEach
                    graph.db.notes().idWithText(text)?.let { id -> graph.notes.discard(id); removed++ }
                }
                android.util.Log.i("NodelDebug", "notes_remove: $removed note(s) removed from $name")
            }
        }
        // --ez demo_mode true | false: Maya's calendar, place and Health in place of the owner's, and learning from the
        // phone's calendar and contacts paused; false puts back what was there (DemoMode).
        if (intent.hasExtra("demo_mode")) {
            val on = intent.getBooleanExtra("demo_mode", false); intent.removeExtra("demo_mode")
            graph.scope.launch { runCatching { DemoMode.set(activity.applicationContext, graph, on) }.onFailure { android.util.Log.w("NodelDebug", "demo mode failed", it) } }
        }
        // --ez health_demo true | false: today's meals, weights, a week of steps and a profile for Maya, so Health isn't empty
        // in a demo; the steps are a stand-in, so Health Connect and the step counter aren't read while it's on (DemoHealth).
        if (intent.hasExtra("health_demo")) {
            val on = intent.getBooleanExtra("health_demo", false); intent.removeExtra("health_demo")
            graph.scope.launch {
                runCatching { if (on) "added " + DemoHealth.fill(graph) else DemoHealth.clear(graph) }
                    .onSuccess { android.util.Log.i("Nodel", "health demo: $it") }.onFailure { android.util.Log.w("Nodel", "health demo failed", it) }
            }
        }
        // --ez demo_fill true: Maya's notes and documents, for a demo.
        if (intent.getBooleanExtra("demo_fill", false)) {
            intent.removeExtra("demo_fill")
            graph.scope.launch { DemoFill.run(activity.applicationContext, graph) }
        }
        // --ez catalog_tour true shows every A2UI catalogue component in Ask, for review (never saved).
        if (intent.getBooleanExtra("catalog_tour", false)) {
            intent.removeExtra("catalog_tour")
            graph.scope.launch { app.nodel.genui.CatalogTour.run(graph, activity.applicationContext) }
        }
        // For cleaning up after on-phone tests: --el purge_trashed <note id> deletes that note for good
        // with what was learned only from it. Refuses any note that isn't already in the trash.
        intent.getLongExtra("purge_trashed", -1L).takeIf { it > 0 }?.let { id ->
            intent.removeExtra("purge_trashed")
            graph.scope.launch {
                val n = graph.db.notes().get(id)
                if (n?.trashedAt != null) { graph.notes.discard(id); android.util.Log.i("NodelDebug", "purged trashed note $id") }
                else android.util.Log.w("NodelDebug", "not purged: note $id is not in the trash")
            }
        }
        // --el trash_note <note id> moves that note to the trash, as the app's button does.
        intent.getLongExtra("trash_note", -1L).takeIf { it > 0 }?.let { id ->
            intent.removeExtra("trash_note")
            graph.scope.launch { graph.notes.trash(id); android.util.Log.i("NodelDebug", "trashed note $id") }
        }
        // On-phone checks of the memory file (results in logcat, tag NodelMemory):
        // --es memory_add "<text>" saves and extracts one message; --ez memory_dump true [--es memory_ask "<question>"]
        // logs what memory holds; --ez memory_forget true empties it.
        run {
            val add = intent.getStringExtra("memory_add"); val dump = intent.getBooleanExtra("memory_dump", false)
            val question = intent.getStringExtra("memory_ask"); val forget = intent.getBooleanExtra("memory_forget", false)
            listOf("memory_add", "memory_dump", "memory_ask", "memory_forget").forEach(intent::removeExtra)
            // --es memory_gold phone: the extraction gold set (gold.json in the app's external files folder) through the
            // phone's model; the results go to nodel_phone_results.json, every prompt and raw answer to nodel_phone_trace.jsonl.
            intent.getStringExtra("memory_gold")?.let { how ->
                intent.removeExtra("memory_gold")
                activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)   // the gold set takes a while
                val dir = activity.getExternalFilesDir(null) ?: return@let
                graph.scope.launch {
                    app.nodel.memory.MemoryDebug.gold(java.io.File(dir, "gold.json"), java.io.File(dir, "nodel_${how}_results.json"), "nodel-$how") {
                        // Every extraction prompt and raw answer, for study (see RecordingModels).
                        app.nodel.memory.NodelChatModel(app.nodel.memory.RecordingModels(app.nodel.memory.AiMemoryModels(graph.ai),
                            java.io.File(dir, "nodel_${how}_trace.jsonl")), patience = 6)
                    }
                }
            }
            // --el note_date <id> --es date 2026-11-22: changes a note's day, and memory learns it again with that day.
            intent.getLongExtra("note_date", -1L).takeIf { it >= 0 }?.let { id ->
                val date = intent.getStringExtra("date").orEmpty()
                listOf("note_date", "date").forEach(intent::removeExtra)
                if (runCatching { java.time.LocalDate.parse(date) }.isSuccess) graph.scope.launch {
                    graph.db.notes().setDate(id, date)
                    runCatching { graph.sources.remove("note-$id") }
                    val (saved, _) = graph.sources.sync()
                    android.util.Log.i("NodelDebug", "note $id dated $date; $saved saved again to learn")
                }
            }
            // --el note_trash <id>: moves a note to the trash as the app does (memory forgets what only it taught).
            intent.getLongExtra("note_trash", -1L).takeIf { it >= 0 }?.let { id ->
                intent.removeExtra("note_trash")
                graph.scope.launch { graph.notes.trash(id); android.util.Log.i("NodelDebug", "trashed note $id") }
            }
            // --el note_edit <id> --es note_text "<text>": edits a note's text as the note page does (memory learns again).
            intent.getLongExtra("note_edit", -1L).takeIf { it >= 0 }?.let { id ->
                val text = intent.getStringExtra("note_text").orEmpty()
                listOf("note_edit", "note_text").forEach(intent::removeExtra)
                if (text.isNotBlank()) graph.scope.launch { graph.notes.updateText(id, text); android.util.Log.i("NodelDebug", "edited note $id") }
            }
            // --ei model_bg_check <seconds>: can a background job start LFM3? (see BackgroundModelCheck)
            intent.getIntExtra("model_bg_check", -1).takeIf { it >= 0 }?.let { s ->
                intent.removeExtra("model_bg_check")
                graph.scope.launch { app.nodel.spike.BackgroundModelCheck.schedule(activity.applicationContext, s) }
            }
            // --ez loop_on true|false: turns check-ins on or off, as the switch in You does (asks no permission).
            if (intent.hasExtra("loop_on")) {
                val on = intent.getBooleanExtra("loop_on", false); intent.removeExtra("loop_on")
                graph.scope.launch { app.nodel.agent.loop.Loop.setEnabled(activity, on); android.util.Log.i("NodelDebug", "check-ins ${if (on) "on" else "off"}") }
            }
            // --es outcomes_load <file>: answers follow-ups as <external files>/<file> says (one {"sentence", "what", "answer",
            // "how", "answer_at"} a line, e.g. testdata/maya/outcomes.jsonl), for the kept-question sets. Run --ez loop_plan
            // true first, so the outcomes exist.
            intent.getStringExtra("outcomes_load")?.let { name ->
                intent.removeExtra("outcomes_load")
                graph.scope.launch {
                    val read = app.nodel.agent.loop.FollowUpSource.read(graph)
                    val decided = app.nodel.agent.loop.FollowUpRules.decide(read.items, read.said, java.time.LocalDate.now())
                    fun norm(s: String) = s.lowercase().replace('’', '\'').replace(Regex("\\s+"), " ").trim()
                    var loaded = 0
                    java.io.File(activity.getExternalFilesDir(null), name).takeIf { it.exists() }?.readLines().orEmpty().filter { it.isNotBlank() }.forEach { line ->
                        val o = kotlinx.serialization.json.Json.parseToJsonElement(line) as kotlinx.serialization.json.JsonObject
                        fun f(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                        val words = Regex("[a-z]+").findAll(f("what").lowercase()).map { it.value }.toSet()
                        val item = read.items.filter { norm(it.sentence) == norm(f("sentence")) }
                            .maxByOrNull { (Regex("[a-z]+").findAll(it.what.lowercase()).map { m -> m.value }.toSet() intersect words).size }
                        val key = item?.let { (decided[it.id] as? app.nodel.agent.loop.FollowUpRules.Decision.Same)?.primary ?: it.id }
                        val row = key?.let { graph.db.outcomes().get(it) }
                        if (row == null) { android.util.Log.w("NodelDebug", "outcomes_load: no outcome for \"${f("what")}\" (run --ez loop_plan true first)"); return@forEach }
                        val at = java.time.LocalDateTime.parse(f("answer_at")).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                        if (row.asks == 0) graph.db.outcomes().asked(row.key, at)
                        graph.db.outcomes().answer(row.key, f("answer"), at, f("how"), null, null)
                        loaded++
                    }
                    android.util.Log.i("NodelDebug", "outcomes_load: $loaded answer(s) loaded from $name")
                }
            }
            // --ez outcomes_clear true: forgets every follow-up's outcome (tests only; the next check-in works them out again).
            if (intent.getBooleanExtra("outcomes_clear", false)) {
                intent.removeExtra("outcomes_clear")
                graph.scope.launch { graph.db.outcomes().clear(); android.util.Log.i("NodelDebug", "outcomes cleared") }
            }
            // --ez outcomes_dump true: logs every follow-up's outcome (question, day, asks, answer and how).
            if (intent.getBooleanExtra("outcomes_dump", false)) {
                intent.removeExtra("outcomes_dump")
                graph.scope.launch {
                    graph.db.outcomes().all().sortedBy { it.askOn }.forEach { o ->
                        android.util.Log.i("NodelDebug", "outcome ${o.askOn} asks=${o.asks} answer=${o.answer ?: "-"} how=${o.how ?: "-"} \"${o.question}\"" +
                            (o.evidence?.let { " · \"${it.take(60)}\"" } ?: ""))
                    }
                    android.util.Log.i("NodelDebug", "outcomes: done")
                }
            }
            // --ez loop_plan true: check-ins look at the records now. --ez loop_now true: every follow-up is due now.
            if (intent.getBooleanExtra("loop_plan", false)) {
                intent.removeExtra("loop_plan")
                graph.scope.launch { app.nodel.agent.loop.Loop.offer(activity, "debug", "plan:${System.currentTimeMillis()}", app.nodel.agent.loop.Loop.PLAN) }
            }
            if (intent.getBooleanExtra("loop_now", false)) {
                intent.removeExtra("loop_now")
                graph.scope.launch { app.nodel.agent.loop.Loop.followUpsIn(activity) }
            }
            // --ei loop_in <seconds>: every follow-up is due then (close Nodel to see it wake by itself).
            intent.getIntExtra("loop_in", -1).takeIf { it >= 0 }?.let { s ->
                intent.removeExtra("loop_in")
                graph.scope.launch { app.nodel.agent.loop.Loop.followUpsIn(activity, s * 1000L) }
            }
            // --ez loop_post_now true: posts the newest queued check-in now, ignoring quiet hours and the budget (tests only).
            if (intent.getBooleanExtra("loop_post_now", false)) {
                intent.removeExtra("loop_post_now")
                graph.scope.launch {
                    val dao = app.nodel.agent.loop.Loop.db(activity)
                    val m = dao.queued().lastOrNull() ?: return@launch
                    app.nodel.agent.loop.LoopNotifier.post(activity, listOf(m))?.let { dao.sent(listOf(m.id), System.currentTimeMillis(), it) }
                    // As the outbox does: a follow-up question posted is a question asked.
                    app.nodel.agent.loop.LoopRules.outcomeKey(m.key)?.let { graph.db.outcomes().asked(it, System.currentTimeMillis()) }
                }
            }
            // --es goal_week 2026-12-14: Nodel's weekly look at its own goal as on that day (its score, and the change it
            // makes); --ez goal_reset true forgets every change.
            intent.getStringExtra("goal_week")?.let { day ->
                intent.removeExtra("goal_week")
                graph.scope.launch {
                    val today = java.time.LocalDate.parse(day)
                    val promises = app.nodel.agent.loop.LoopGoalStore.promises(graph.db.outcomes().all())
                    val s = app.nodel.agent.loop.LoopGoal.current(promises, today)
                    val (state, change) = app.nodel.agent.loop.LoopGoal.weekly(app.nodel.agent.loop.LoopGoalStore.load(activity).copy(lastWeek = null), promises, today)
                    app.nodel.agent.loop.LoopGoalStore.save(activity, state)
                    android.util.Log.i("NodelDebug", "goal_week $day: ${s.closed} of ${s.total} closed in time (${s.pct}%), misses ${s.misses} → " +
                        (change?.let { "${it.action} ${it.lever}: ${it.why}" } ?: "no change") + "; in force: ${state.on}")
                }
            }
            if (intent.getBooleanExtra("goal_reset", false)) {
                intent.removeExtra("goal_reset")
                app.nodel.agent.loop.LoopGoalStore.save(activity, app.nodel.agent.loop.LoopGoal.State())
                android.util.Log.i("NodelDebug", "goal_reset: done")
            }
            // --es brief_today 2026-12-06: Home's brief as on that day (a Sunday shows that week's review); "" for today.
            // --es week_review 2026-11-30: logs the review of the week starting that Monday.
            intent.getStringExtra("brief_today")?.let { day ->
                intent.removeExtra("brief_today")
                activity.getSharedPreferences("brief", android.content.Context.MODE_PRIVATE).edit().apply {
                    if (day.isBlank()) remove("debug_today") else putString("debug_today", day)
                }.apply()
                android.util.Log.i("NodelDebug", "brief_today: ${day.ifBlank { "today" }}")
            }
            intent.getStringExtra("week_review")?.let { day ->
                intent.removeExtra("week_review")
                graph.scope.launch {
                    val r = app.nodel.genui.WeekReview(graph).review(java.time.LocalDate.parse(day))
                    android.util.Log.i("NodelDebug", "week_review ${r?.title ?: "(nothing that week)"}")
                    r?.lines?.forEach { android.util.Log.i("NodelDebug", "  ${it.kind}: ${it.text}") }
                }
            }
            // --es todo_done "<text>": adds a to-do and ticks it off as the app does; --es todo_open "<text>" opens it again;
            // --es todo_remove "<text>" deletes it.
            intent.getStringExtra("todo_remove")?.let { text ->
                intent.removeExtra("todo_remove")
                graph.scope.launch {
                    graph.db.actions().all().filter { it.text == text }.forEach { graph.reminders.cancel(it.id); graph.db.actions().delete(it.id) }
                    android.util.Log.i("NodelDebug", "todo_remove: \"$text\"")
                }
            }
            for (extra in listOf("todo_done", "todo_open")) intent.getStringExtra(extra)?.let { text ->
                intent.removeExtra(extra)
                graph.scope.launch {
                    val actions = graph.db.actions()
                    val a = actions.all().firstOrNull { it.text == text }
                        ?: actions.get(actions.insert(app.nodel.core.data.ActionItem(text = text, createdAt = System.currentTimeMillis())))!!
                    graph.reminders.tick(graph.db, a, extra == "todo_done")
                    android.util.Log.i("NodelDebug", "$extra: \"$text\" (to-do ${a.id})")
                }
            }
            // --es loop_answer ignored: answers the newest sent check-in with no answer, as its notification would (tests only).
            intent.getStringExtra("loop_answer")?.let { outcome ->
                intent.removeExtra("loop_answer")
                graph.scope.launch {
                    val m = app.nodel.agent.loop.Loop.db(activity).newestUnanswered()
                    if (m == null) { android.util.Log.i("NodelDebug", "loop_answer: nothing sent waits for an answer"); return@launch }
                    app.nodel.agent.loop.Loop.offer(activity, "debug", "${m.id}:$outcome", app.nodel.agent.loop.Loop.REPLY, "${m.id}|$outcome")
                    android.util.Log.i("NodelDebug", "loop_answer: ${m.job} \"${m.title}\" → $outcome")
                }
            }
            // --ez loop_reset true: empties the loop (events, timers, messages, runs, budget) and starts it again.
            if (intent.getBooleanExtra("loop_reset", false)) {
                intent.removeExtra("loop_reset")
                graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { app.nodel.agent.loop.Loop.clear(activity); app.nodel.agent.loop.Loop.start(activity) }
            }
            // --el memory_drop_chat_since <epoch ms>: removes the chat messages saved to memory from then on (after a test).
            intent.getLongExtra("memory_drop_chat_since", -1L).takeIf { it >= 0 }?.let { since ->
                intent.removeExtra("memory_drop_chat_since")
                graph.scope.launch { app.nodel.memory.MemoryDebug.dropChatSince(graph.memory, graph.memoryIndex, since) }
            }
            // --ez memory_backfill true: brings memory's sources up to date with every connector (notes, documents…), then
            // learns from them in the foreground. Progress is logged as counts only.
            if (intent.getBooleanExtra("memory_backfill", false)) {
                intent.removeExtra("memory_backfill")
                activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                graph.scope.launch {
                    val (saved, forgotten) = runCatching { graph.sources.sync() }
                        .onFailure { android.util.Log.e("NodelMemory", "sync failed", it) }.getOrDefault(0 to 0)
                    android.util.Log.i("NodelMemory", "backfill: $saved source(s) saved, $forgotten forgotten")
                    while (true) {
                        val waiting = runCatching { graph.sources.pending() }.getOrDefault(0)
                        android.util.Log.i("NodelMemory", "backfill progress: $waiting part(s) waiting")
                        if (waiting == 0) break
                        kotlinx.coroutines.delay(20_000)
                    }
                }
            }
            if (add != null || dump || forget) graph.scope.launch {
                if (forget) app.nodel.memory.MemoryDebug.forget { graph.forgetMemory() }
                if (add != null) app.nodel.memory.MemoryDebug.add(graph.memory, graph.memoryModel, add)
                if (dump) app.nodel.memory.MemoryDebug.dump(graph.memory, graph.sources, question)
            }
        }
    }
}
