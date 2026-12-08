package app.nodel.graph

import android.util.Log
import app.nodel.agent.AgentReplyModel
import io.github.pramodthe.relatememory.graph.Database
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The agents' records in the memory graph viewer, next to the people, places and things memory knows.
 *
 * Health, Finance, Personal and Plans each keep their own records in `memory.rl` (a medicine, a loan, an ID number, a
 * promise), linked to memory's people and places and to the note they were read from, but relate-memory's viewer draws
 * only memory's own entities and facts. This adds each record as a small square node, coloured by its agent, with its
 * links: "Promise: send the Leeds deck" → promised to → Tom, "£150 paid · your half of the holding deposit" → with →
 * Rosa. A record that names no one is linked to the user ("planned by", "belongs to"), because the viewer only draws a
 * node that has a link. Each note an agent read is a node too, linked to what was read in it; notes start hidden (the
 * "Note" filter shows them), so the phone's screen isn't crowded.
 *
 * Captions say what a record is, never a secret's value: "Wi-Fi password", not the password. Tapping a link shows the
 * sentence it was read from, except for passwords, codes and ID numbers (as Live doesn't speak them).
 *
 * Limits: lab results aren't drawn one by one (a report says how many it has); the viewer's page is relate-memory's,
 * taught the new kinds by exact text changes ([page]), so a new version of the library can need them updated
 * (`AgentLayerTest` fails when one no longer applies). Records aren't ranked or named at rest, only when zoomed in or
 * tapped, so people keep their names on the screen.
 */
object AgentLayer {
    internal const val TAG = "NodelGraph"

    /** The viewer's kinds for the agents' records, each with its legend label and colour token. */
    enum class Kind(val label: String, val token: String) {
        HEALTH("Health", "--kind-health"), MONEY("Money", "--kind-money"), DETAIL("Personal", "--kind-detail"),
        PLAN("Plans", "--kind-plan"), ACTIONS("Actions", "--kind-action"), NOTE("Note", "--kind-note"),
    }

    private val KIND_OF = mapOf(
        "Medicine" to Kind.HEALTH, "Prescription" to Kind.HEALTH, "LabReport" to Kind.HEALTH,
        "Spending" to Kind.MONEY, "Bill" to Kind.MONEY, "Income" to Kind.MONEY, "Payment" to Kind.MONEY, "Loan" to Kind.MONEY,
        "Regular" to Kind.MONEY, "Saving" to Kind.MONEY, "Warranty" to Kind.MONEY,
        "Identifier" to Kind.DETAIL, "Secret" to Kind.DETAIL, "ContactPoint" to Kind.DETAIL, "Address" to Kind.DETAIL,
        "Expiry" to Kind.DETAIL, "MedicalDetail" to Kind.DETAIL,
        "Plan" to Kind.PLAN, "Promise" to Kind.PLAN, "Deadline" to Kind.PLAN,
        "Action" to Kind.ACTIONS,
    )

    /**
     * One record as the graph holds it.
     *
     * @property id Its element id in the graph, e.g. "4:rl-id:n43962".
     * @property label Its label, e.g. "Promise".
     * @property props Its properties, dates as text, e.g. {"what": "send the Leeds deck", "by": "me", "to": "Tom"}.
     * @property toEntities Its links to memory's entities: (relationship type, entity id), merged entities followed.
     * @property toRecords Its links to other records: (relationship type, element id), e.g. a prescription's medicine.
     * @property chat Its note's conversation id, e.g. "source:me:note-12"; null when it has no note.
     * @property noteTitle Its note's title, e.g. "Tom pulled me into the small meeting room…".
     * @property noted When its note was written, as ISO text.
     * @property results How many lab results a lab report has.
     */
    data class Record(
        val id: String, val label: String, val props: Map<String, String?>,
        val toEntities: List<Pair<String, String>>, val toRecords: List<Pair<String, String>>,
        val chat: String?, val noteTitle: String?, val noted: String?, val results: Int = 0,
    )

    /** Reads every agent record with its links and note. Empty if there are none. */
    fun read(db: Database): List<Record> {
        val which = KIND_OF.keys.joinToString(" OR ") { "r:$it" }
        // Merged entities are followed to the one the viewer shows (it draws only entities not MERGED_INTO another).
        val rows = db.runRaw("""
            MATCH (r) WHERE $which
            OPTIONAL MATCH (r)-[x]->(e:Entity)
            OPTIONAL MATCH (e)-[:MERGED_INTO*1..4]->(m:Entity) WHERE NOT (m)-[:MERGED_INTO]->()
            WITH r, collect(DISTINCT CASE WHEN e IS NULL THEN NULL ELSE {type: type(x), to: coalesce(m.id, e.id)} END) AS ents
            OPTIONAL MATCH (r)-[y:PRESCRIBES|REPAYS|PAYS]->(o)
            WITH r, ents, collect(DISTINCT CASE WHEN o IS NULL THEN NULL ELSE {type: type(y), to: elementId(o)} END) AS recs
            OPTIONAL MATCH (r)-[:FROM_SOURCE]->(s:Source)
            WITH r, ents, recs, head(collect(s)) AS s
            RETURN elementId(r) AS id, labels(r)[0] AS label, properties(r) AS p, ents, recs,
                   s.session_id AS chat, s.title AS title, toString(s.created_at) AS noted,
                   COUNT { (r)-[:HAS_RESULT]->() } AS results
        """.trimIndent(), emptyMap())
        return rows.mapNotNull { row ->
            val label = row["label"] as? String ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            fun links(key: String) = (row[key] as? List<Map<String, Any?>>).orEmpty()
                .mapNotNull { m -> (m["type"] as? String)?.let { t -> (m["to"] as? String)?.let { t to it } } }
            Record(
                id = row["id"] as? String ?: return@mapNotNull null, label = label,
                props = (row["p"] as? Map<*, *>).orEmpty().entries.associate { (k, v) -> k.toString() to v?.toString() },
                toEntities = links("ents"), toRecords = links("recs"),
                chat = row["chat"] as? String, noteTitle = row["title"] as? String, noted = row["noted"] as? String,
                results = (row["results"] as? Number)?.toInt() ?: 0,
            )
        }
    }

    /**
     * [data] (relate-memory's `graphData`) with [records] added: each as an entity of its agent's kind, each link as a
     * fact, each note an agent read as an entity linked to its records.
     *
     * @return The same shape the viewer reads; [data] itself when there are no records.
     */
    fun add(data: JsonObject, records: List<Record>): JsonObject {
        if (records.isEmpty()) return data
        val entities = data["entities"]?.jsonArray.orEmpty()
        val known = entities.mapNotNull { (it as? JsonObject)?.get("id")?.jsonPrimitive?.content }.toSet()
        val you = entities.firstOrNull { (it as? JsonObject)?.get("you")?.jsonPrimitive?.content == "true" }
            ?.jsonObject?.get("id")?.jsonPrimitive?.content ?: "you"
        // A record with no date of its own and no note (a medicine) appears from the first step of the timeline.
        val first = data["chats"]?.jsonArray?.mapNotNull { (it as? JsonObject)?.get("at")?.jsonPrimitive?.content }?.minOrNull() ?: "2026-01-01"
        val ids = records.map { it.id }.toSet()
        val newEntities = mutableListOf<JsonObject>()
        val newFacts = mutableListOf<JsonObject>()
        val notes = linkedMapOf<String, String>()   // chat id → caption

        for (r in records) {
            val kind = KIND_OF[r.label] ?: continue
            // An action with no one and nothing written (the flashlight on, then off) would only crowd the graph.
            if (r.label == "Action" && r.props["person"] == null && r.props["content"] == null) continue
            val node = "rec:" + r.id
            newEntities += entity(node, caption(r), kind.name)
            val at = r.noted ?: ownDate(r) ?: first
            val quote = quote(r)
            var i = 0
            fun link(type: String, to: String) {
                newFacts += fact("$node:${i++}", type, node, to, at, quote, r.chat)
            }
            r.toEntities.filter { it.second in known }.forEach { (t, to) -> link(t, to) }
            r.toRecords.filter { it.second in ids }.forEach { (t, to) -> link(t, "rec:$to") }
            // Nothing links it to anyone: it is the user's (a plan, a spending, their NHS number).
            if (i == 0) youLink(r)?.let { link(it, you) }
            if (r.chat != null) {
                notes.getOrPut(r.chat) { noteCaption(r.noteTitle) }
                link("READ_FROM", "note:" + r.chat)
            }
        }
        notes.forEach { (chat, name) -> newEntities += entity("note:$chat", name, Kind.NOTE.name) }
        return JsonObject(data + mapOf(
            "entities" to JsonArray(entities + newEntities),
            "facts" to JsonArray(data["facts"]?.jsonArray.orEmpty() + newFacts),
        ))
    }

    private fun entity(id: String, name: String, type: String) = buildJsonObject {
        put("id", id); put("name", name); put("type", type); put("aliases", JsonArray(emptyList()))
        put("importance", JsonNull); put("topic", JsonNull); put("you", false)
    }

    private fun fact(id: String, type: String, source: String, target: String, at: String, quote: String, chat: String?) = buildJsonObject {
        put("id", id); put("type", type); put("source", source); put("target", target); put("value", JsonNull)
        put("validFrom", at); put("validUntil", JsonNull); put("ended", JsonNull); put("replacedBy", JsonNull)
        put("confidence", JsonNull); put("quote", quote); put("message", JsonNull); put("saidAt", at)
        put("chat", chat?.let(::JsonPrimitive) ?: JsonNull)
    }

    // ---- what each record is called -----------------------------------------------------------------------------

    /** The record's caption: what it is, short ("Promise: send the Leeds deck", "£12.99 · a thank-you book"). */
    internal fun caption(r: Record): String {
        val p = r.props
        val money = p["amount"]?.toDoubleOrNull()?.let(::pounds)
        val purpose = p["purpose"]?.let(::said)
        fun with(head: String, tail: String?) = if (tail.isNullOrBlank()) head else "$head · $tail"
        val text = when (r.label) {
            "Plan" -> with(said(p["what"]) ?: "Plan", day(p["on"], p["month"] == "true"))
            "Promise" -> (if (p["by"] == null || p["by"] == "me") "Promise: " else "${p["by"]}'s promise: ") + (said(p["what"]) ?: "")
            "Deadline" -> "To do: " + (said(p["what"]) ?: "") + (day(p["due"], false)?.let { " · by $it" } ?: "")
            "Spending" -> with("$money spent", purpose)
            "Bill" -> "$money bill"
            "Income" -> with("$money earned", purpose)
            "Payment" -> with(if (p["received"] == "true") "$money received" else "$money paid", purpose)
            "Loan" -> with(if (p["lent"] == "true") "Lent $money" else "Borrowed $money", purpose)
            "Regular" -> with("$money a ${p["per"] ?: "month"}", purpose) + if (p["cancelled"] == "true") " (stopped)" else ""
            "Saving" -> "$money saved"
            "Warranty" -> "Warranty · " + (p["product"] ?: "")
            "Expiry" -> detail(p).let { if (Regex("(?i)expir|renew|due").containsMatchIn(it)) it else "$it expiry" }
            "Identifier", "Secret", "ContactPoint", "Address", "MedicalDetail" -> detail(p)
            "Medicine" -> listOfNotNull(p["name"], p["strength"]).joinToString(" ")
            "Prescription" -> "Prescription" + (p["directions"]?.let { " · ${it.lowercase()}" } ?: "")
            "Action" -> listOfNotNull(ACTION_NAMES[p["tool"]] ?: p["tool"], p["person"] ?: p["content"], day(p["on"], false)).joinToString(" · ")
            "LabReport" -> "Lab report" + (day(p["taken"], false, year = true)?.let { " · $it" } ?: "") +
                if (r.results > 0) " · ${r.results} results" else ""
            else -> r.label
        }
        return short(text.replaceFirstChar(Char::uppercase))
    }

    // "Rosa's phone number", "NHS number": whose, when it isn't the user's, and what it is. Never its value.
    private fun detail(p: Map<String, String?>): String {
        // "NHS number", "Wi-Fi password" keep their capitals; "Frame number" is "frame number" after a name.
        val label = (p["label"] ?: "detail").let { l -> if (l.drop(1).any(Char::isUpperCase)) l else l.lowercase() }
        val whose = p["whose"]?.takeIf { it.isNotBlank() && it != "me" }
        return if (whose != null) "$whose's $label" else label.replaceFirstChar(Char::uppercase)
    }

    // The note's words said to the user ("my half" → "your half"), keeping their case ("Your" only where it was "My").
    private fun said(text: String?): String? = text?.trim()?.takeIf { it.isNotEmpty() }?.let { t ->
        AgentReplyModel.toYou(t).let { if (t.first().isLowerCase()) it.replaceFirstChar(Char::lowercase) else it }
    }

    internal fun pounds(amount: Double): String =
        if (amount % 1.0 == 0.0) "£%,d".format(Locale.UK, amount.toLong()) else "£%,.2f".format(Locale.UK, amount)

    private fun day(iso: String?, month: Boolean, year: Boolean = false): String? = iso?.take(10)?.let {
        runCatching { LocalDate.parse(it) }.getOrNull()?.format(DateTimeFormatter.ofPattern(if (month) "MMM yyyy" else if (year) "d MMM yyyy" else "d MMM", Locale.UK))
    }

    // At most 38 characters, cut at a word: the viewer writes a node's caption in full next to it.
    private fun short(text: String, max: Int = 38): String =
        if (text.length <= max) text else text.take(max).substringBeforeLast(' ').trimEnd(',', ';', ' ', '·') + "…"

    private fun noteCaption(title: String?) = short("Note: " + (title ?: "").trimEnd('…', '.', ' '), 34)

    // The words it was read from, shown when its link is tapped; not for passwords, codes and ID numbers.
    private fun quote(r: Record): String = when (r.label) {
        "Secret", "Identifier" -> "${caption(r)}: kept in your notes, not shown in the graph."
        "Plan", "Promise", "Deadline", "ContactPoint", "Address", "Expiry", "MedicalDetail" -> r.props["sentence"] ?: caption(r)
        "Medicine" -> caption(r)
        "Prescription" -> r.props["directions"] ?: caption(r)
        "LabReport" -> caption(r)
        "Action" -> r.props["summary"] ?: caption(r)
        else -> r.props["what"] ?: caption(r)   // Finance keeps the sentence in "what"
    }

    // The record's own day, when it has no note: a plan's, a payment's, a report's.
    private fun ownDate(r: Record): String? = listOf("written", "on", "taken", "due", "purchased").firstNotNullOfOrNull { r.props[it] }?.take(10)

    /** How a record that links to no one is the user's: "planned by", "spent by", "belongs to". Null: it isn't theirs. */
    internal fun youLink(r: Record): String? = when (r.label) {
        "Plan" -> "PLANNED_BY"
        "Promise" -> if (r.props["by"] == null || r.props["by"] == "me") "PROMISED_BY" else "PROMISED_TO"
        "Deadline" -> "TO_DO_BY"
        "Spending" -> "SPENT_BY"
        "Bill" -> "BILLED_TO"
        "Income" -> "EARNED_BY"
        "Payment" -> if (r.props["received"] == "true") "PAID_TO" else "PAID_BY"
        "Loan" -> if (r.props["lent"] == "true") "LENT_BY" else "OWED_BY"
        "Regular" -> "PAID_BY"
        "Saving" -> "SAVED_BY"
        "Warranty" -> "OWNED_BY"
        "Medicine" -> "TAKEN_BY"
        "Prescription" -> "PRESCRIBED_TO"
        "LabReport" -> "TEST_OF"
        "Action" -> "ASKED_BY"
        // A detail of someone else's that memory doesn't link to them isn't drawn as the user's.
        else -> if (r.props["whose"].let { it == null || it == "me" }) "BELONGS_TO" else null
    }

    private val ACTION_NAMES = mapOf("call" to "Call", "send_message" to "Text", "send_email" to "Email", "set_alarm" to "Alarm",
        "set_timer" to "Timer", "create_calendar_event" to "Calendar", "delete_calendar_event" to "Deleted event", "move_calendar_event" to "Moved event",
        "get_directions" to "Directions", "create_contact" to "Contact", "play_music" to "Music")

    // ---- the viewer's page --------------------------------------------------------------------------------------

    /**
     * The changes that teach relate-memory's viewer page the agents' kinds, each an exact text in the page and its
     * replacement: the kinds' labels and colours, their filter chips, square nodes for records, notes hidden at first,
     * and a summary that counts records apart from people, places and things.
     */
    internal val PATCHES: List<Pair<String, String>> = run {
        val kinds = Kind.entries.joinToString("") { "\n  ${it.name}: { label: \"${it.label}\", token: \"${it.token}\" }," }
        val tokens = Kind.entries.joinToString(", ") { "\"${it.token}\"" }
        val legend = Kind.entries.joinToString(", ") { "\"${it.name}\"" }
        listOf(
            "OBJECT: { label: \"Thing\", token: \"--kind-thing\" }," to "OBJECT: { label: \"Thing\", token: \"--kind-thing\" },$kinds",
            "\"--kind-thing\", \"--kind-other\"," to "\"--kind-thing\", \"--kind-other\", $tokens,",
            "[\"PERSON\", \"LOCATION\", \"ORGANIZATION\", \"EVENT\", \"OBJECT\", \"OTHER\", \"PREF\"]" to
                "[\"PERSON\", \"LOCATION\", \"ORGANIZATION\", \"EVENT\", \"OBJECT\", $legend, \"OTHER\", \"PREF\"]",
            "hiddenKinds: new Set()" to "hiddenKinds: new Set([\"NOTE\"])",
            // Records aren't ranked: each named at rest would take the labels people need (a record linked only to the
            // user is a topic of its own, and the viewer names the top of every topic). Zoomed in or tapped, they are named.
            "const ranked = [...nodes.values()].filter((n) => n.kind !== \"PREF\" && n.kind !== \"ANSWER\" && !n.you)" to
                "const ranked = [...nodes.values()].filter((n) => n.kind !== \"PREF\" && n.kind !== \"ANSWER\" && !n.you && !NODEL_RECORDS.has(n.kind))",
            "else if (n.kind === \"ANSWER\") roundRect(x - r, y - r, 2 * r, 2 * r, 3);" to
                "else if (n.kind === \"ANSWER\" || NODEL_RECORDS.has(n.kind)) roundRect(x - r, y - r, 2 * r, 2 * r, 3);",
            "const current = links.filter((l) => l.kind === \"fact\" && l.status === \"current\").length;" to
                "const current = links.filter((l) => l.kind === \"fact\" && l.status === \"current\" && !NODEL_RECORDS.has(nodes.get(l.source).kind)).length;\n" +
                "  const nodelRecords = visibleNodes.filter((n) => NODEL_RECORDS.has(n.kind) && n.kind !== \"NOTE\").length;",
            "const things = visibleNodes.filter((n) => n.kind !== \"PREF\" && n.kind !== \"ANSWER\" && !n.you).length;" to
                "const things = visibleNodes.filter((n) => n.kind !== \"PREF\" && n.kind !== \"ANSWER\" && !n.you && !NODEL_RECORDS.has(n.kind)).length;",
            "\${current} facts\${endedFacts.length" to "\${current} facts\${nodelRecords ? ` · \${nodelRecords} agent records` : \"\"}\${endedFacts.length",
            // Each agent's records in its own colour, whatever the colouring (the page colours a big memory by topic,
            // where the agents' records and the "Note" filter wouldn't show: it now starts by kind).
            "if (state.colorBy === \"topic\") return n.topic == null" to
                "if (NODEL_RECORDS.has(n.kind)) return colors[KINDS[n.kind]?.token ?? \"--kind-other\"];\n  if (state.colorBy === \"topic\") return n.topic == null",
            "if (ranked.length > 60) { state.colorBy = \"topic\";" to "if (ranked.length > 60 && !NODEL_RECORDS.size) { state.colorBy = \"topic\";",
            "k === \"ANSWER\" ? \"square\" : \"\"" to "k === \"ANSWER\" || NODEL_RECORDS.has(k) ? \"square\" : \"\"",
            "<section><h3>What memory knows" to "<section><h3>\${NODEL_RECORDS.has(n.kind) ? \"What it is linked to\" : \"What memory knows\"}",
            // A topic of records alone has no name (records aren't ranked): no empty "topic:" line.
            "\${n.topic != null && !n.you ? `" to "\${n.topic != null && !n.you && topicName(n.topic) ? `",
            "<span class=\"kind\">A fact</span>" to
                "<span class=\"kind\">\${NODEL_RECORDS.has(nodes.get(f.source)?.kind) ? \"What an agent read\" : \"A fact\"}</span>",
        )
    }

    /**
     * [html], relate-memory's viewer page, taught the agents' kinds ([PATCHES]) and their set, `NODEL_RECORDS`, defined
     * before the page's own script. A change whose text the page no longer has is left out and passed to [missing]:
     * its kind then shows as "Other", round, in grey.
     */
    fun page(html: String, missing: (String) -> Unit = { Log.w(TAG, "viewer page has changed: not found: ${it.take(60)}") }): String {
        val head = html.indexOf("<head>")
        if (head < 0) return html
        val records = Kind.entries.joinToString(", ") { "\"${it.name}\"" }
        var out = html.substring(0, head + 6) + "\n<script>var NODEL_RECORDS = new Set([$records]);</script>" + html.substring(head + 6)
        for ((old, new) in PATCHES) {
            if (old in out) out = out.replaceFirst(old, new) else missing(old)
        }
        return out
    }
}
