package app.brain2.genui

import android.util.Log
import app.brain2.AppGraph
import app.brain2.agent.AgentOutcome
import app.brain2.ai.AiException
import app.brain2.data.LedgerItem
import app.brain2.privacy.CloudPayload
import app.brain2.privacy.ConsentLevel
import app.brain2.privacy.Redactor
import app.brain2.privacy.Rehydrator
import app.brain2.retrieval.Query
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Generative UI (R30, design.md §14.1) — the model writes the screen, the phone owns the data:
 *  1. GATHER (on-device)  [Gatherer] collects records from the context graph into a [Dataset].
 *  2. WRITE (cloud)       the writer sees the redacted request + the dataset's *shape* only, and writes statements
 *                         like `who = PersonCard(d.person)` — data is always a reference, never a value.
 *  3. GATE (on-device)    every statement is parsed and checked against the catalog contract; one repair round;
 *                         anything still missing falls back to a deterministic default.
 *  4. RENDER              statements + dataset compile to A2UI v0.9 and render with the native Brain2 catalog.
 */
object GenCatalog {
    data class Spec(val name: String, val accepts: Set<String>, val useWhen: String, val form: Boolean = false)

    val specs = listOf(
        Spec("PersonCard", setOf("person"), "everything about one person: who they are to you, stats, relationships, recent memories, activity chart. Use for 'who is X', 'tell me about X'. It already contains that person's stats, relations, recent and activity — never add those parts for the same person"),
        Spec("PersonHeader", setOf("person"), "a compact header naming one person; use above other parts about them (forms, promises) instead of the full card"),
        Spec("RelationChips", setOf("relations"), "how a person is related to others, as pills"),
        Spec("StatTiles", setOf("stats"), "a few headline numbers as tiles"),
        Spec("FactList", setOf("facts"), "dated memories as a list"),
        Spec("Timeline", setOf("facts"), "dated memories on a vertical timeline; use for 'what happened' over a period"),
        Spec("QuoteCard", setOf("quotes"), "the user's own words from their notes, as evidence; use for 'why', 'what did I say', 'how do I know'"),
        Spec("PathView", setOf("path"), "how two people are connected, step by step"),
        Spec("DecisionCard", setOf("decision"), "a decision with the reason the user recorded, what it led to, and whether it later changed; use for 'why did I…', 'what made me…'"),
        Spec("PromiseList", setOf("promises"), "open promises / to-dos, each with a remind button"),
        Spec("MoneySummary", setOf("money"), "total spent with stats, weekly chart and the purchases"),
        Spec("BarChart", setOf("series"), "a bar chart of a series"),
        Spec("PurchaseList", setOf("purchases"), "purchases with amounts"),
        Spec("PeopleTable", setOf("people"), "a table of people with relationship and last seen"),
        Spec("ReminderForm", setOf("draft.reminder"), "an editable reminder (what + when) the user confirms", form = true),
        Spec("EventForm", setOf("draft.event"), "an editable calendar event (title, date, time, place, who) the user adds to their calendar", form = true),
        Spec("NoteForm", setOf("draft.note"), "an editable new note the user saves", form = true),
        Spec("ExpenseForm", setOf("draft.expense"), "an editable expense (amount, what, date) the user logs", form = true),
    )
    val byName = specs.associateBy { it.name }

    fun menu() = specs.joinToString("\n") { "${it.name}(d.<${it.accepts.joinToString("|")}>${if (it.form) "" else ", \"title\"?"}) — ${it.useWhen}" } +
        "\nHeading(\"text\") — a short section heading (at most 6 words)"
}

/** One admitted part of the screen. */
data class Part(val id: String, val component: String, val path: String?, val title: String?)

/** Step 3: parse + validate statements against the catalog and the dataset. */
object Gate {
    // Labels are optional and any case ("who = PersonCard(...)", "PersonCard = PersonCard(...)", "PersonCard(...)").
    private val STATEMENT = Regex("^\\s*(?:([A-Za-z][A-Za-z0-9_]{0,24})\\s*=\\s*)?([A-Z][A-Za-z]{2,24})\\((.*)\\)\\s*;?\\s*$")
    private val ARGS = Regex("^\\s*(d(?:\\.[A-Za-z0-9_]+)+)?\\s*(?:,?\\s*\"([^\"]{0,60})\")?\\s*$")

    data class Result(val parts: List<Part>, val errors: List<String>)

    fun check(text: String, d: Dataset, maxParts: Int = 6): Result {
        val parts = mutableListOf<Part>(); val errors = mutableListOf<String>()
        val seen = HashSet<String>()
        text.lines().map { it.trim().removePrefix("-").trim() }.filter { it.isNotEmpty() && !it.startsWith("```") }.forEach { line ->
            val m = STATEMENT.find(line) ?: run { errors += "Not a statement (write `name = Component(d.path)`): $line"; return@forEach }
            val (rawId, comp, rawArgs) = m.destructured
            val id = (rawId.ifEmpty { comp }.replaceFirstChar { it.lowercase() }) + "_" + parts.size
            val args = ARGS.find(rawArgs) ?: run { errors += "$id: arguments must be one data reference d.<path> and an optional \"title\": $line"; return@forEach }
            val path = args.groupValues[1].ifEmpty { null }; val title = args.groupValues[2].ifEmpty { null }
            if (comp == "Heading") {
                if (title.isNullOrBlank() || path != null) { errors += "$id: Heading takes only a \"text\" literal"; return@forEach }
                parts += Part(id, comp, null, title.take(50)); return@forEach
            }
            val spec = GenCatalog.byName[comp] ?: run { errors += "$id: unknown component $comp — use only the listed components"; return@forEach }
            if (path == null) { errors += "$id: $comp needs a data reference d.<path>; never write values yourself"; return@forEach }
            val kind = d.kindAt(path) ?: run { errors += "$id: $path does not exist in DATA"; return@forEach }
            if (kind !in spec.accepts) { errors += "$id: $comp accepts ${spec.accepts.joinToString("|")}, but $path is $kind"; return@forEach }
            if (!seen.add("$comp|$path")) return@forEach   // duplicate part: drop silently
            // A PersonCard already shows its person's stats, relations, recent memories and activity: drop repeats.
            if (parts.any { it.component == "PersonCard" && it.path != null && path.startsWith(it.path + ".") }) return@forEach
            parts += Part(id, comp, path, title?.take(40))
        }
        if (parts.size > maxParts) errors += "Too many parts (${parts.size}); keep at most $maxParts"
        return Result(parts.take(maxParts), errors)
    }
}

/** Steps 2–4 orchestrated; the result is ready-to-render A2UI messages. */
class GenUiEngine(private val g: AppGraph) {
    data class Screen(val messages: List<String>, val parts: List<Part>, val source: String, val latencyMs: Long,
                      val repaired: Boolean, val errors: List<String>, val shape: String) {
        val hasForm get() = parts.any { GenCatalog.byName[it.component]?.form == true }
    }

    suspend fun screen(q: Query, preview: AgentOutcome.Preview? = null, useCloud: Boolean = true): Screen? {
        val t0 = System.currentTimeMillis()
        val (d, sig) = Gatherer(g).gather(q, preview)
        if (d.records().isEmpty()) return null
        var source = "fallback"; var repaired = false; var errors = emptyList<String>()
        var parts: List<Part> = emptyList()
        if (useCloud && g.ai.isCloudConfigured) runCatching {
            val scope = Redactor.scopeFrom(g.db.retrieval().aliases())
            val first = write(q.text, d, scope, null)
            var r = Gate.check(first, d)
            errors = r.errors
            if (r.errors.isNotEmpty() || r.parts.isEmpty()) {
                repaired = true
                val again = Gate.check(write(q.text, d, scope, first to r.errors), d)
                if (again.parts.isNotEmpty()) r = again
                errors = errors + again.errors.map { "repair: $it" }
            }
            if (r.parts.isNotEmpty()) { parts = r.parts; source = "cloud" }
        }.onFailure { Log.w(TAG, "writer failed; using fallback", it) }
        if (parts.isEmpty()) parts = fallback(d, sig)
        else parts = coverage(parts, d, sig)
        if (parts.isEmpty()) return null
        val msgs = compile(parts, d)
        val s = Screen(msgs, parts, source, System.currentTimeMillis() - t0, repaired, errors, d.shape())
        Log.i(TAG, "screen[$source${if (repaired) ",repaired" else ""}] ${parts.joinToString { "${it.component}(${it.path ?: it.title})" }} in ${s.latencyMs} ms" +
            if (errors.isNotEmpty()) " · gate: ${errors.take(3)}" else "")
        return s
    }

    /** The writer call: system rules + catalog + the request and the dataset shape; sealed, redacted, ledgered. */
    private suspend fun write(request: String, d: Dataset, scope: List<app.brain2.privacy.ScopeEntity>, repair: Pair<String, List<String>>?): String {
        val prompt = buildString {
            append(WRITER_RULES).append("\n\nCOMPONENTS\n").append(GenCatalog.menu())
            append("\n\nREQUEST: ").append(request)
            append("\n\nDATA (shape only — paths you may reference)\n").append(d.shape())
            if (repair != null) {
                append("\n\nYour previous screen:\n").append(repair.first)
                append("\n\nRepair. These statements were rejected:\n").append(repair.second.joinToString("\n") { "- $it" })
                append("\nWrite the whole screen again, fixing them. Output only statements.")
            }
        }
        val sealed = when (val o = CloudPayload.seal(prompt, scope, ConsentLevel.STRUCTURE)) {
            is CloudPayload.Outcome.Blocked -> throw IllegalStateException("writer payload blocked: ${o.report.failures}")
            is CloudPayload.Outcome.Sealed -> o.payload
        }
        val ledgerId = g.db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "genui", consentLevel = "structure",
            model = g.ai.cloudModel, payloadText = sealed.text, payloadBytes = sealed.text.length, responseBytes = 0,
            assertionReportJson = sealed.report.toJson(), status = "pending"))
        val r = try { g.ai.genui(sealed) } catch (e: AiException) { g.db.ledger().finalize(ledgerId, "failed", "", 0, g.ai.cloudModel); throw e }
        g.db.ledger().finalize(ledgerId, "sent", sealed.text, r.value.length, g.ai.cloudModel)
        return Rehydrator.apply(r.value, sealed.map)
    }

    /** If the request clearly asked for something the screen leaves out, add its default part (OpenUI-Sports style coverage). */
    private fun coverage(parts: List<Part>, d: Dataset, sig: Gatherer.Signals): List<Part> {
        val out = parts.toMutableList()
        val shown = parts.mapNotNull { it.path }.toSet()
        listOf("d.draft.reminder" to "ReminderForm", "d.draft.event" to "EventForm", "d.draft.expense" to "ExpenseForm", "d.draft.note" to "NoteForm")
            .filter { (p, _) -> d.resolve(p) != null && p !in shown && sig.actionLike(d, p) }
            .take(1).forEach { (p, c) -> out += Part("cover_${c.lowercase()}", c, p, null) }
        return out
    }

    private fun Gatherer.Signals.actionLike(d: Dataset, p: String) = p == "d.draft.reminder" || p == "d.draft.expense" || p == "d.draft.note"

    /** Deterministic default screen (no cloud, or the writer failed twice). */
    private fun fallback(d: Dataset, sig: Gatherer.Signals): List<Part> {
        fun has(p: String) = d.resolve(p) != null
        val out = mutableListOf<Part>()
        fun add(c: String, p: String) { if (has(p)) out += Part("p${out.size}", c, p, null) }
        val form = listOf("d.draft.reminder" to "ReminderForm", "d.draft.expense" to "ExpenseForm", "d.draft.note" to "NoteForm", "d.draft.event" to "EventForm")
            .firstOrNull { has(it.first) }
        when {
            form != null -> { add("PersonHeader", "d.person"); add(form.second, form.first) }
            sig.wantsPath -> add("PathView", "d.path")
            has("d.decision") -> add("DecisionCard", "d.decision")
            sig.prepare -> { add("PersonCard", "d.person"); add("PromiseList", "d.promises"); add("QuoteCard", "d.person.quotes") }
            sig.wantsMoney -> add("MoneySummary", "d.money")
            sig.wantsPeople -> add("PeopleTable", "d.people")
            sig.wantsPromises -> add("PromiseList", "d.promises")
            sig.wantsTimeline -> add("Timeline", "d.timeline")
            has("d.person") -> { add("PersonCard", "d.person"); add("PathView", "d.path") }
        }
        return out
    }

    companion object {
        /** Step 4: A2UI v0.9 — createSurface, the dataset as the data model (before components), then one component per part. */
        fun compile(parts: List<Part>, d: Dataset): List<String> {
            val sid = "genui-${System.nanoTime()}"
            val comps = mutableListOf<JsonObject>(buildJsonObject {
                put("id", "root"); put("component", "Column"); put("children", JsonArray(parts.map { JsonPrimitive(it.id) }))
            })
            parts.forEach { p ->
                comps += buildJsonObject {
                    put("id", p.id); put("component", p.component)
                    p.path?.let { put("data", buildJsonObject { put("path", "/" + it.removePrefix("d.").replace('.', '/')) }) }
                    p.title?.let { put("title", it) }
                }
            }
            fun msg(kind: String, body: JsonObject) = buildJsonObject { put("version", "v0.9"); put(kind, body) }.toString()
            return listOf(
                msg("createSurface", buildJsonObject { put("surfaceId", sid); put("catalogId", app.brain2.ui.a2ui.Brain2Catalog.ID) }),
                msg("updateDataModel", buildJsonObject { put("surfaceId", sid); put("value", d.root) }),
                msg("updateComponents", buildJsonObject { put("surfaceId", sid); put("components", JsonArray(comps)) }),
            )
        }


        const val TAG = "Brain2GenUI"
        const val VERSION = "genui.v1"

        private val WRITER_RULES = """
            You design one phone screen that answers the user's request in Brain2, a private second-brain app.
            Write the screen as statements, one per line:
              name = Component(d.path)
              name = Component(d.path, "Short title")
              name = Heading("Section heading")
            Rules:
            - Use only the components listed under COMPONENTS and only paths listed under DATA.
            - A component's data is always a reference d.<path> whose kind the component accepts. Never write values,
              names, numbers or lists yourself; the phone fills every value from the user's own data.
            - Answer the request: choose what it asks for, most important first. Leave out data it did not ask about.
            - If the request asks to do something (remind, plan, meet, invite, note, log, spend), include the matching form.
            - 1 to 5 parts. Titles are optional, at most 5 words; tokens like [PERSON_1] stand for real names — copy them exactly.
            - Labels are lowerCamel words (who, money, plan). Output only statements: no prose, no code fences.
        """.trimIndent()
    }
}
