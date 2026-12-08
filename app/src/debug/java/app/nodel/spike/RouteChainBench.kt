package app.nodel.spike

import android.content.Context
import android.os.SystemClock
import app.nodel.AppGraph
import app.nodel.agent.Intent
import app.nodel.health.LabRules
import app.nodel.health.MedRules
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Debug builds only: which agent answers each message today, for the router's measurements (`--es spike route-chain`).
 *
 * Every labelled message (`testdata/maya/route_labels.jsonl`, or `route_questions_heldout.jsonl` with `route-chain-heldout`) is
 * given to each graph agent on its own (Health, Finance, Personal), then to the rest of Ask's chain in order (a stored
 * document's detail, the agenda, who-is, a form, medicines, lab reports) and to the router. Logged per message: the
 * agent that answers first (what Ask shows), every graph agent that answers, and each graph agent's reply; for a
 * message that asks two things, each part's agent and what it found; tag Nodel. It follows Ask's chain as it is now:
 * d1's check on messages that name no one and aren't in the first person, then the two parts, then the agents in order. Nothing is asked through Ask and nothing is saved. The labels are the author's judgement.
 */
class RouteChainBench(private val context: Context, private val log: (String) -> Unit, private val file: String = "route_labels") {
    @Serializable private data class Row(val id: String, val text: String? = null, val question: String? = null, val agents: List<String>,
                                         val also_ok: List<String> = emptyList())

    suspend fun run() {
        val g = AppGraph.get(context)
        val rows = context.assets.open("spike/$file.jsonl").bufferedReader().readLines().filter { it.isNotBlank() }
            .map { Json { ignoreUnknownKeys = true }.decodeFromString(Row.serializer(), it) }
        log("[route] Finance's graph: ${g.financeGraph.sync() ?: "couldn't be built"}; Personal's: ${g.personalGraph.sync() ?: "couldn't be built"}")
        g.ai.decider.warmUp()
        val people = g.noteMemory.people()
        var right = 0; var single = 0; var bothRight = 0; var two = 0; var extra = 0
        for (r in rows) {
            val q = r.text ?: r.question!!
            val t0 = SystemClock.elapsedRealtime()
            // As Ask does (ChatViewModel.ask): d1 checks a message that names no one and isn't in the first person.
            val records = g.router.mayBeAboutUser(q)
            // Each graph agent on its own: what would it say if it were asked?
            val graphs = if (!records) emptyMap() else linkedMapOf(
                "health" to runCatching { g.healthAsk.answer(q)?.let { "${it.fn}: ${it.text}" } }.getOrNull(),
                "finance" to runCatching { g.financeAsk.answer(q)?.let { "${it.fn}: ${it.text}" } }.getOrNull(),
                "personal" to runCatching { g.personalAsk.answer(q)?.let { "${it.kind}: ${it.text}" } }.getOrNull(),
            ).filterValues { it != null }
            // A message that asks two things, each part to the agent that answers it alone (ChatViewModel.twoParts).
            val parts = if (records) app.nodel.agent.Parts.of(q, people) else null
            val partsBy = parts?.mapIndexed { i, part -> part(g, r.id, i, part) }?.takeIf { b -> b.none { it == null } && b[0] != b[1] }
            // The rest of Ask's chain, in its order, then the router.
            val first = partsBy?.joinToString("+") ?: graphs.keys.firstOrNull() ?: rest(g, q)
            val ms = SystemClock.elapsedRealtime() - t0
            // "notes(rules)": the router's agent and who chose it.
            val agent = first.substringBefore('(')
            val ok = if (r.agents.size == 1) agent in r.agents + r.also_ok else agent.split('+').toSet() == r.agents.toSet()
            if (r.agents.size == 1) { single++; if (ok) right++; if (graphs.size > 1) extra++ } else { two++; if (ok) bothRight++ }
            log("  [route] ${r.id} ${if (ok) "✓" else "✗"} want ${r.agents.joinToString("+")} · first $first · graph agents " +
                "${if (!records) "not asked (d1)" else graphs.keys.joinToString(",").ifEmpty { "none" }} · $ms ms · \"$q\"")
            graphs.forEach { (k, v) -> log("  [route] ${r.id}   $k said: ${v!!.replace("\n", " ").take(160)}") }
        }
        log("[route] one agent wanted: right in $right/$single; more than one graph agent answered in $extra. " +
            "Two wanted: both agents chosen in $bothRight/$two.")
        log("[route] done")
    }

    // Who answers [part] alone, as Ask's two-part step asks: a graph agent, or "notes" when the router sends it to
    // memory; null otherwise. Logs what the agent found.
    private suspend fun part(g: AppGraph, id: String, i: Int, part: String): String? {
        val h = runCatching { g.healthAsk.answer(part) }.getOrNull()
        val f = if (h == null) runCatching { g.financeAsk.answer(part) }.getOrNull() else null
        val p = if (h == null && f == null) runCatching { g.personalAsk.answer(part) }.getOrNull() else null
        val who = when {
            h != null -> "health"; f != null -> "finance"; p != null -> "personal"
            g.router.route(part).intent == Intent.MEMORY -> "notes"
            else -> null
        }
        log("  [part] $id.${i + 1} $who · \"$part\"")
        (h?.text ?: f?.text ?: p?.text)?.let { log("  [part] $id.${i + 1}   own: ${it.replace("\n", " | ")}") }
        (f?.facts ?: p?.facts)?.let { log("  [part] $id.${i + 1}   facts: ${it.replace("\n", " | ")}") }
        return who
    }

    // What answers when no graph agent does: a stored document's detail, the agenda, who-is, a form, medicines, lab
    // reports, then the router's agent. Named as in the labels.
    private suspend fun rest(g: AppGraph, q: String): String {
        if (app.nodel.retrieval.DocFacts.asks(q) != null && docFound(g, q)) return "notes"   // a stored document's detail
        if (app.nodel.agent.Agenda.asks(q)) return "tasks"
        if (app.nodel.memory.WhoIs.asks(q)?.let { g.noteMemory.whoIs(it) } != null) return "notes"
        app.nodel.genui.Drafts.of(q, null, java.time.LocalDateTime.now())?.takeIf { "reminder" !in it }?.let { return "form" }
        val meds = runCatching { g.medicines.current() }.getOrDefault(emptyList())
        if (meds.isNotEmpty() && MedRules.asks(q, meds.map { it.med.name })) return "health"
        val reports = runCatching { g.labs.all() }.getOrDefault(emptyList())
        val tests = reports.flatMap { it.results }.distinctBy { it.key }.map { it.key to LabRules.names(it) }
        if (reports.isNotEmpty() && LabRules.parse(q, tests) != null) return "health"
        val d = g.router.route(q)
        return when (d.intent) {
            Intent.DEVICE -> "phone"; Intent.NODEL_ACTION -> "tasks"; Intent.GENERAL -> "general"; Intent.HEALTH -> "fitness"
            Intent.SAVE, Intent.MEMORY -> "notes"
        } + "(${d.by})"
    }

    private suspend fun docFound(g: AppGraph, q: String): Boolean {
        val ask = app.nodel.retrieval.DocFacts.asks(q) ?: return false
        val d = runCatching { app.nodel.retrieval.DocFinder(g.db).find(ask.query, emptyList(), limit = 1) }.getOrDefault(emptyList()).firstOrNull()
            ?: return false
        return ask.query.types.isEmpty() || ask.query.types.any { it.equals(d.type, ignoreCase = true) }
    }
}
