package app.brain2.genui

import app.brain2.AppGraph
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * One component of a card.
 *
 * @property id Unique within its screen, e.g. "p0".
 * @property component A name from Brain2's A2UI catalogue, e.g. "LabReport".
 * @property path The record it shows, e.g. "d.lab"; null for a Heading.
 * @property title An optional short title; for a Heading, its text.
 */
data class Part(val id: String, val component: String, val path: String?, val title: String?)

/**
 * Turns the parts of a card and their data into A2UI v0.9 messages for Brain2's component catalogue.
 *
 * The phone owns the data and lays the card out itself: a part only refers to a record in a [Dataset]. Used for
 * health, lab-report and medicine cards ([HealthSurface], [LabSurface], [MedSurface]).
 */
object GenUiEngine {
    /** A card ready to draw: its A2UI messages, in order, and who laid it out: "phone", or "cloud" (the cloud model, from the shape). */
    data class Screen(val messages: List<String>, val by: String = "phone")

    /**
     * Builds the A2UI messages for a card: the parts stacked in a column, top to bottom.
     *
     * @param parts The components to show, e.g. listOf(Part("p0", "LabReport", "d.lab", null)).
     * @param d The records the parts refer to.
     * @return Three messages: createSurface, updateDataModel (the data, before the components), updateComponents.
     */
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
            msg("createSurface", buildJsonObject { put("surfaceId", sid); put("catalogId", app.brain2.genui.Brain2Catalog.ID) }),
            msg("updateDataModel", buildJsonObject { put("surfaceId", sid); put("value", d.root) }),
            msg("updateComponents", buildJsonObject { put("surfaceId", sid); put("components", JsonArray(comps)) }),
        )
    }
}

/**
 * The components the screen writer may use, with what data each accepts and when to use it (R30). Health, lab and
 * medicine cards are [Spec.local]: laid out on the phone from the kind of question, never offered to the writer.
 */
object GenCatalog {
    /** One component: its [name], the record kinds it [accepts], and when to use it; [form] for editable drafts. */
    data class Spec(val name: String, val accepts: Set<String>, val useWhen: String, val form: Boolean = false, val local: Boolean = false)

    val specs = listOf(
        Spec("PersonCard", setOf("person"), "one person: who they are to the user and each fact with the user's own words. Use for 'who is X', 'tell me about X'"),
        Spec("PersonHeader", setOf("person"), "a compact header naming one person; use above other parts about them (forms, promises, a timeline) instead of the full card"),
        Spec("RelationChips", setOf("relations"), "how a person is linked to other people, places and things, as pills"),
        Spec("StatTiles", setOf("stats"), "a few headline numbers as tiles"),
        Spec("FactList", setOf("facts"), "dated memories as a list"),
        Spec("Timeline", setOf("facts"), "dated memories on a vertical timeline; use for 'what happened' over a period"),
        Spec("QuoteCard", setOf("quotes"), "the user's own words from their notes, as evidence; use for 'what did I say', 'how do I know'"),
        Spec("PathView", setOf("path"), "how two people are connected, step by step"),
        Spec("DecisionCard", setOf("decision"), "a decision with the reason the user wrote and what it led to; use for 'why did I…', 'what made me…'"),
        Spec("PromiseList", setOf("promises"), "open to-dos and promises, each with a remind button"),
        Spec("MoneySummary", setOf("money"), "total spent with headline numbers, a weekly chart and the purchases"),
        Spec("BarChart", setOf("series"), "a bar chart of a series"),
        Spec("PurchaseList", setOf("purchases"), "purchases with amounts"),
        Spec("PeopleTable", setOf("people"), "a table of people with who they are to the user and when they last came up"),
        Spec("ReminderForm", setOf("draft.reminder"), "an editable reminder (what and when) the user confirms", form = true),
        Spec("EventForm", setOf("draft.event"), "an editable calendar event (title, date, time, place, who) the user adds to their calendar", form = true),
        Spec("NoteForm", setOf("draft.note"), "an editable new note the user saves", form = true),
        Spec("ExpenseForm", setOf("draft.expense"), "an editable expense (amount, what, date) the user logs", form = true),
        Spec("HealthToday", setOf("health.day"), "one day of eating and movement", local = true),
        Spec("MealList", setOf("meals"), "meals logged on one day", local = true),
        Spec("Macros", setOf("macros"), "protein, carbs, fat and more for one day", local = true),
        Spec("HealthWeek", setOf("health.week"), "seven days of eating and steps", local = true),
        Spec("WeightTrend", setOf("weight"), "weight over time", local = true),
        Spec("LabReport", setOf("lab.report"), "one blood test report", local = true),
        Spec("LabTest", setOf("lab.test"), "one blood test result over time", local = true),
        Spec("MedicineList", setOf("meds"), "the medicines on the user's prescriptions", local = true),
    )
    val byName = specs.associateBy { it.name }

    /** Returns true if a card's A2UI [messages] contain a form (an editable draft the user submits). */
    fun hasForm(messages: List<String>): Boolean =
        messages.any { m -> specs.any { it.form && Regex("\"component\"\\s*:\\s*\"${it.name}\"").containsMatchIn(m) } }

    /** The menu the writer sees: one line per component it may use, then Heading. */
    fun menu() = specs.filterNot { it.local }.joinToString("\n") {
        "${it.name}(d.<${it.accepts.joinToString("|")}>${if (it.form) "" else ", \"title\"?"}) — ${it.useWhen}"
    } + "\nHeading(\"text\") — a short section heading (at most 6 words)"
}

/** Checks a written screen, statement by statement, against the catalogue and the data (step 3 of R30). */
object Gate {
    // Labels are optional and any case ("who = PersonCard(...)", "PersonCard(...)").
    private val STATEMENT = Regex("^\\s*(?:([A-Za-z][A-Za-z0-9_]{0,24})\\s*=\\s*)?([A-Z][A-Za-z]{2,24})\\((.*)\\)\\s*;?\\s*$")
    private val ARGS = Regex("^\\s*(d(?:\\.[A-Za-z0-9_]+)+)?\\s*(?:,?\\s*\"([^\"]{0,60})\")?\\s*$")
    // Digits outside a name token ("[PERSON_1]"), or a currency sign.
    private val VALUE = Regex("[£$€]|(?<![A-Z]_)\\d")

    /** The parts admitted, in order, and why the others were refused (for one repair round). */
    data class Result(val parts: List<Part>, val errors: List<String>)

    /**
     * Returns the parts of [text] that use a listed component on a path of [d] whose kind it accepts.
     *
     * @param maxParts The most parts kept, e.g. 6; more is an error.
     */
    fun check(text: String, d: Dataset, maxParts: Int = 6): Result {
        val parts = mutableListOf<Part>(); val errors = mutableListOf<String>()
        val seen = HashSet<String>()
        text.lines().map { it.trim().removePrefix("-").trim() }.filter { it.isNotEmpty() && !it.startsWith("```") }.forEach { line ->
            val m = STATEMENT.find(line) ?: run { errors += "Not a statement (write `name = Component(d.path)`): $line"; return@forEach }
            val (rawId, comp, rawArgs) = m.destructured
            val id = (rawId.ifEmpty { comp }.replaceFirstChar { it.lowercase() }) + "_" + parts.size
            val args = ARGS.find(rawArgs) ?: run { errors += "$id: arguments must be one data reference d.<path> and an optional \"title\": $line"; return@forEach }
            val path = args.groupValues[1].ifEmpty { null }
            // A title says what a part is, never a value: one with numbers or amounts is dropped (the data has those).
            val title = args.groupValues[2].ifEmpty { null }?.let { t ->
                if (VALUE.containsMatchIn(t)) { errors += "$id: titles can't contain numbers or amounts; leave them to the data"; null } else t
            }
            if (comp == "Heading") {
                if (title.isNullOrBlank() || path != null) { errors += "$id: Heading takes only a \"text\" literal"; return@forEach }
                parts += Part(id, comp, null, title.take(50)); return@forEach
            }
            val spec = GenCatalog.byName[comp]?.takeIf { !it.local } ?: run { errors += "$id: unknown component $comp — use only the listed components"; return@forEach }
            if (path == null) { errors += "$id: $comp needs a data reference d.<path>; never write values yourself"; return@forEach }
            val kind = d.kindAt(path) ?: run { errors += "$id: $path does not exist in DATA"; return@forEach }
            if (kind !in spec.accepts) { errors += "$id: $comp accepts ${spec.accepts.joinToString("|")}, but $path is $kind"; return@forEach }
            if (!seen.add("$comp|$path")) return@forEach
            parts += Part(id, comp, path, title?.take(40))
        }
        if (parts.size > maxParts) errors += "Too many parts (${parts.size}); keep at most $maxParts"
        return Result(parts.take(maxParts), errors)
    }
}

/**
 * Lays out a card for a question (R30): on the phone at once ([onPhone]), then by the cloud model ([inCloud]), which
 * sees only the data's shape with names hidden and writes which components show which records. The phone fills
 * every value; anything the writer gets wrong is refused by [Gate], with one repair round.
 */
class GenUiWriter(private val g: AppGraph) {
    /** A laid-out card: its [screen], the [parts] it shows, and who laid it out ("phone" or "cloud"). */
    data class Result(val screen: GenUiEngine.Screen, val parts: List<Part>, val source: String, val errors: List<String> = emptyList())

    /**
     * Returns the default card for what the question asks, laid out on the phone with no model; null if nothing fits.
     */
    fun onPhone(d: Dataset, sig: Gatherer.Signals): Result? {
        val parts = fallback(d, sig).ifEmpty { return null }
        return Result(GenUiEngine.Screen(GenUiEngine.compile(parts, d)), parts, "phone")
    }

    /**
     * Returns the card the cloud model lays out for [question] over [d]; null if the cloud can't be used, the payload is
     * stopped by the privacy check, or nothing it wrote passes the gate twice.
     */
    suspend fun inCloud(question: String, d: Dataset, sig: Gatherer.Signals): Result? = runCatching {
        val first = write(question, d, null)
        var r = Gate.check(first, d)
        var errors = r.errors
        // One repair round, only when nothing usable came back (a refused extra part just isn't shown).
        if (r.parts.isEmpty()) {
            val again = Gate.check(write(question, d, first to r.errors), d)
            if (again.parts.isNotEmpty()) r = again
            errors = errors + again.errors.map { "repair: $it" }
        }
        if (r.parts.isEmpty()) return@runCatching null
        // A token the phone couldn't put back (a name that wasn't hidden) means the title isn't the user's: drop it.
        val parts = coverage(r.parts.map { p -> if (p.title != null && TOKEN.containsMatchIn(p.title)) p.copy(title = null) else p }, d)
        android.util.Log.i(TAG, "screen[cloud] ${parts.joinToString { "${it.component}(${it.path ?: it.title})" }}" + if (errors.isNotEmpty()) " · gate: ${errors.take(3)}" else "")
        Result(GenUiEngine.Screen(GenUiEngine.compile(parts, d), by = "cloud"), parts, "cloud", errors)
    }.onFailure { android.util.Log.w(TAG, "writer failed: ${it.javaClass.simpleName}") }.getOrNull()

    // The writer call: rules, the menu, the question and the data's shape; sealed (names hidden), and in the ledger.
    private suspend fun write(question: String, d: Dataset, repair: Pair<String, List<String>>?): String {
        val prompt = buildString {
            append(RULES).append("\n\nCOMPONENTS\n").append(GenCatalog.menu())
            append("\n\nREQUEST: ").append(question)
            append("\n\nDATA (shape only — paths you may reference)\n").append(d.shape())
            if (repair != null) {
                append("\n\nYour previous screen:\n").append(repair.first)
                append("\n\nRepair. These statements were rejected:\n").append(repair.second.joinToString("\n") { "- $it" })
                append("\nWrite the whole screen again, fixing them. Output only statements.")
            }
        }
        val model = g.ai.cloudModel
        val payload = when (val o = app.brain2.core.privacy.CloudPayload.seal(prompt, app.brain2.core.privacy.CloudScope.current(),
            app.brain2.core.privacy.ConsentLevel.STRUCTURE)) {
            is app.brain2.core.privacy.CloudPayload.Outcome.Blocked -> {
                // Stopped before it left: recorded like every other cloud feature's, for What left this phone.
                g.db.ledger().insert(app.brain2.core.data.LedgerItem(at = System.currentTimeMillis(), feature = "genui", consentLevel = "-",
                    model = model, payloadText = "", payloadBytes = o.redactedPreview.length, responseBytes = 0,
                    assertionReportJson = o.report.toJson(), status = "blocked"))
                throw IllegalStateException("writer payload stopped: ${o.report.failures}")
            }
            is app.brain2.core.privacy.CloudPayload.Outcome.Sealed -> o.payload
        }
        val id = g.db.ledger().insert(app.brain2.core.data.LedgerItem(at = System.currentTimeMillis(), feature = "genui", consentLevel = "structure",
            model = model, payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0,
            assertionReportJson = payload.report.toJson(), status = "pending"))
        val r = try { g.ai.cloudText(payload) } catch (e: Exception) { g.db.ledger().fail(id, model); throw e }
        g.db.ledger().finalize(id, "sent", payload.text, r.value.length, model)
        return app.brain2.core.privacy.Rehydrator.apply(r.value, payload.map)
    }

    // A form the request clearly asked for is added if the writer left it out.
    private fun coverage(parts: List<Part>, d: Dataset): List<Part> {
        val shown = parts.mapNotNull { it.path }.toSet()
        val form = FORMS.firstOrNull { (p, _) -> d.resolve(p) != null && p !in shown } ?: return parts
        return if (parts.any { GenCatalog.byName[it.component]?.form == true }) parts else parts + Part("cover_form", form.second, form.first, null)
    }

    private fun fallback(d: Dataset, sig: Gatherer.Signals): List<Part> {
        fun has(p: String) = d.resolve(p) != null
        val out = mutableListOf<Part>()
        fun add(c: String, p: String) { if (has(p)) out += Part("p${out.size}", c, p, null) }
        val form = FORMS.firstOrNull { has(it.first) }
        when {
            form != null -> { add("PersonHeader", "d.person"); add(form.second, form.first) }
            sig.wantsPath -> add("PathView", "d.path")
            has("d.decision") -> add("DecisionCard", "d.decision")
            sig.prepare -> { add("PersonCard", "d.person"); add("PromiseList", "d.promises"); add("QuoteCard", "d.person.quotes") }
            sig.wantsMoney -> add("MoneySummary", "d.money")
            sig.wantsPeople -> add("PeopleTable", "d.people")
            sig.wantsPromises -> add("PromiseList", "d.promises")
            sig.wantsTimeline -> { add("PersonHeader", "d.person"); add("Timeline", "d.timeline") }
            has("d.person") -> { add("PersonCard", "d.person"); add("RelationChips", "d.person.relations") }
        }
        return out
    }

    companion object {
        const val TAG = "Brain2GenUI"
        private val TOKEN = Regex("\\[[A-Z]+_\\d+]")
        private val FORMS = listOf("d.draft.reminder" to "ReminderForm", "d.draft.expense" to "ExpenseForm", "d.draft.note" to "NoteForm", "d.draft.event" to "EventForm")

        private val RULES = """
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
            - If the request asks to do something (remind, plan, meet, invite, note, log), include the matching form.
            - 1 to 5 parts. Titles are optional, at most 5 words; tokens like [PERSON_1] stand for real names — copy them exactly.
            - Labels are lowerCamel words (who, money, plan). Output only statements: no prose, no code fences.
        """.trimIndent()
    }
}
