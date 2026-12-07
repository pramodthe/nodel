package app.nodel.graph

import androidx.compose.ui.graphics.Color
import app.nodel.memory.MemoryQuery

/**
 * What the memory browser draws: the nodes and relationships a Cypher query returned, as they are stored.
 *
 * Like a graph database browser, nothing is merged or renamed. A node has labels and properties; its name is one of
 * those properties, used as the caption. A relationship has a type and its own properties. Pure, so it can be tested
 * without a phone.
 */
internal object MemoryMap {
    /**
     * A node as drawn.
     *
     * @property id The node's element id (unique in the memory file).
     * @property labels Its labels as stored, e.g. ["Entity"].
     * @property caption The text inside the circle: one of its properties, chosen per label (see [captionOf]).
     * @property props Its stored properties, key and value, sorted by key (an embedding as its size and first values).
     */
    data class Node(val id: String, val labels: List<String>, val caption: String, val props: List<Pair<String, String>>) {
        /** The label it is coloured and counted by: its first one, or "Node" if it has none. */
        val label: String get() = labels.firstOrNull() ?: "Node"
        /** True for a fact or preference that is no longer true (it has a `valid_until`). */
        val ended: Boolean get() = props.any { it.first == "valid_until" }
    }

    /** A relationship as drawn: [from] -[type]-> [to], by node id, with its stored properties. */
    data class Edge(val id: String, val from: String, val to: String, val type: String, val props: List<Pair<String, String>>)

    data class View(val nodes: List<Node>, val edges: List<Edge>)

    /**
     * Turns a query's result into what is drawn.
     *
     * @return Every returned node, and every returned relationship whose two ends were returned too (a line needs
     *     both circles). Empty lists if the query returned no graph.
     */
    fun of(result: MemoryQuery.Result): View {
        val nodes = result.nodes.map { n -> Node(n.id, n.labels, captionOf(n.labels, n.props), n.props) }
        val ids = nodes.map { it.id }.toSet()
        return View(nodes, result.relationships.filter { it.from in ids && it.to in ids }.map { Edge(it.id, it.from, it.to, it.type, it.props) })
    }

    // Which property is shown inside the circle, per label; the first one the node has.
    private val CAPTION_KEYS = mapOf(
        "Entity" to listOf("name"), "Fact" to listOf("type"), "Preference" to listOf("preference"), "Message" to listOf("content"),
        "User" to listOf("id"), "Conversation" to listOf("session_id"), "Chunk" to listOf("text"), "Tool" to listOf("name"),
        "ToolCall" to listOf("tool_name", "name"), "ReasoningTrace" to listOf("task"), "ReasoningStep" to listOf("step_number"),
        // Health's part of the graph (health/HealthGraph).
        "Medicine" to listOf("name"), "Prescription" to listOf("directions", "dispensed"), "LabReport" to listOf("taken"),
        "LabResult" to listOf("test"),
        // Finance's (finance/FinanceGraph).
        "Spending" to listOf("amount"), "Bill" to listOf("amount"), "Income" to listOf("invoice", "amount"), "Payment" to listOf("amount"),
        "Loan" to listOf("amount"), "Regular" to listOf("amount"), "Saving" to listOf("amount"), "Warranty" to listOf("product"),
        // Personal's (personal/PersonalGraph): what each is, not its value (a password isn't shown on the graph).
        "Identifier" to listOf("label"), "Secret" to listOf("label"), "ContactPoint" to listOf("label"), "Address" to listOf("label"),
        "Expiry" to listOf("label"), "MedicalDetail" to listOf("label"),
    )
    private val FALLBACK_KEYS = listOf("name", "title", "type", "id")
    private const val CAPTION_CHARS = 44

    /**
     * The caption of a node: a property value, e.g. "Tom" for an Entity whose `name` is "Tom", "RESIDES_AT" for a
     * Fact. Falls back to a common property (name, title, type, id), then to the label itself.
     */
    fun captionOf(labels: List<String>, props: List<Pair<String, String>>): String {
        val byKey = props.toMap()
        val keys = labels.firstNotNullOfOrNull { CAPTION_KEYS[it] }.orEmpty() + FALLBACK_KEYS
        val found = keys.firstNotNullOfOrNull { byKey[it]?.takeIf { v -> v.isNotBlank() } } ?: return labels.firstOrNull() ?: "Node"
        // A message says who wrote it: "user: Hi, I'm Pramod", "assistant: Nice to meet you".
        val value = byKey["role"]?.takeIf { "Message" in labels && it.isNotBlank() }?.let { "$it: $found" } ?: found
        if (value.length <= CAPTION_CHARS) return value
        // Cut at a word end, not mid-word: "Priya bought a kettle at…" rather than "Priya bought a ke…".
        val cut = value.take(CAPTION_CHARS)
        return (cut.substringBeforeLast(' ').takeIf { it.length >= CAPTION_CHARS / 2 } ?: cut).trimEnd() + "…"
    }

    private val LABEL_COLORS = mapOf(
        "Entity" to Color(0xFFC990C0), "Fact" to Color(0xFF4FC3C1), "Message" to Color(0xFFF79767), "Preference" to Color(0xFFE8509A),
        "User" to Color(0xFF16181D), "Conversation" to Color(0xFF4C8EDA), "Chunk" to Color(0xFFF2A7C3), "ReasoningTrace" to Color(0xFF8DCC93),
        "ReasoningStep" to Color(0xFFD9C8AE), "ToolCall" to Color(0xFF57C7E3), "Tool" to Color(0xFFECB5C9), "MemoryInfo" to Color(0xFF8A919C),
        "Medicine" to Color(0xFFF16667), "Prescription" to Color(0xFFFFC454), "LabReport" to Color(0xFF6DCE9E), "LabResult" to Color(0xFF569480),
    )
    private val SPARE = listOf(Color(0xFF6DCE9E), Color(0xFFFFC454), Color(0xFFDA7194), Color(0xFF569480), Color(0xFFA5ABB6))

    /** One colour per label, as a graph browser does; an unknown label gets a steady colour of its own. */
    fun colorOf(label: String): Color = LABEL_COLORS[label] ?: SPARE[Math.floorMod(label.hashCode(), SPARE.size)]
}

/** Ready-made Cypher for the memory browser. */
internal object MemoryQueries {
    /** Name and query, the first one being what the browser opens with. */
    val presets: List<Pair<String, String>> = listOf(
        // Short-term memory as it reads: each chat session, its first message, then NEXT_MESSAGE to the end (user and
        // assistant messages), and each message's chunks (sentence-size pieces with their own embeddings, which search
        // looks up). HAS_MESSAGE is left out: the chain already shows which messages a chat has. One row per message.
        "Conversations" to "MATCH (u:User)-[h:HAS_CONVERSATION]->(c:Conversation)\nWHERE NOT c:Source\n" +
            "OPTIONAL MATCH (c)-[f:FIRST_MESSAGE]->(first:Message)\nOPTIONAL MATCH (c)-[:HAS_MESSAGE]->(m:Message)\n" +
            "OPTIONAL MATCH (m)-[n:NEXT_MESSAGE]->(nx:Message)\nOPTIONAL MATCH (m)-[hc:HAS_CHUNK]->(k:Chunk)\n" +
            "RETURN u, h, c, f, first, m, n, nx, collect(hc) AS pieces, collect(k) AS chunks LIMIT 300",
        // What each chat taught long-term memory: its messages in order, each with the facts it stated (Message -STATES->
        // Fact) and the people, places and things in them, as relate-memory's viewer draws messages with their facts.
        "Chats and what they taught" to "MATCH (u:User)-[h:HAS_CONVERSATION]->(c:Conversation)\nWHERE NOT c:Source\n" +
            "OPTIONAL MATCH (c)-[f:FIRST_MESSAGE]->(first:Message)\nOPTIONAL MATCH (c)-[:HAS_MESSAGE]->(m:Message)\n" +
            "OPTIONAL MATCH (m)-[n:NEXT_MESSAGE]->(nx:Message)\nOPTIONAL MATCH (m)-[st:STATES]->(fact:Fact)\n" +
            "OPTIONAL MATCH (s:Entity)-[so:SUBJECT_OF]->(fact)\nOPTIONAL MATCH (fact)-[ob:OBJECT]->(o:Entity)\n" +
            "RETURN u, h, c, f, first, m, n, nx, collect(st) AS st, collect(fact) AS facts, collect(so) AS so, collect(s) AS subjects, " +
            "collect(ob) AS ob, collect(o) AS objects LIMIT 300",
        "Entities and facts" to "MATCH (s:Entity)-[a:SUBJECT_OF]->(f:Fact)-[b:OBJECT]->(o:Entity)\nWHERE f.valid_until IS NULL\nRETURN s, a, f, b, o LIMIT 150",
        "Messages and facts" to "MATCH (m:Message)-[st:STATES]->(f:Fact)\nRETURN m, st, f LIMIT 80",
        "Preferences" to "MATCH (u:User)-[h:HAS_PREFERENCE]->(p:Preference)\nRETURN u, h, p",
        "No longer true" to "MATCH (s:Entity)-[a:SUBJECT_OF]->(f:Fact)\nWHERE f.valid_until IS NOT NULL\nOPTIONAL MATCH (f)-[b:OBJECT]->(o:Entity)\n" +
            "OPTIONAL MATCH (f)-[r:SUPERSEDED_BY]->(n:Fact)\nOPTIONAL MATCH (ns:Entity)-[na:SUBJECT_OF]->(n)\nOPTIONAL MATCH (n)-[nb:OBJECT]->(no:Entity)\n" +
            "RETURN s, a, f, b, o, r, n, na, ns, nb, no LIMIT 100",
        "Reasoning traces" to "MATCH (t:ReasoningTrace)\nOPTIONAL MATCH (t)-[i:INITIATED_BY]->(q:Message)\nOPTIONAL MATCH (t)-[h:HAS_STEP]->(s:ReasoningStep)\n" +
            "OPTIONAL MATCH (s)-[u:USES_TOOL]->(c:ToolCall)\nRETURN t, i, q, h, s, u, c LIMIT 200",
        "Traces and facts" to "MATCH (t:ReasoningTrace)-[h:HAS_STEP]->(s:ReasoningStep)\nOPTIONAL MATCH (s)-[uf:USED_FACT]->(f:Fact)\n" +
            "OPTIONAL MATCH (s)-[to:TOUCHED]->(e:Entity)\nRETURN t, h, s, uf, f, to, e LIMIT 200",
        "Health: medicines" to "MATCH (p:Prescription)-[pr:PRESCRIBES]->(m:Medicine)\n" +
            "OPTIONAL MATCH (p)-[l:DISPENSED_BY|PRESCRIBED_AT]->(e:Entity)\nRETURN p, pr, m, l, e",
        "Finance: who owes what" to "MATCH (l:Loan)-[b:BETWEEN]->(e:Entity)\nOPTIONAL MATCH (p:Payment)-[r:REPAYS]->(l)\n" +
            "OPTIONAL MATCH (i:Income)-[c:FOR_CLIENT]->(client:Entity)\nOPTIONAL MATCH (q:Payment)-[pays:PAYS]->(i)\nRETURN l, b, e, p, r, i, c, client, q, pays",
        "Personal: details and whose" to "MATCH (n) WHERE n:Identifier OR n:ContactPoint OR n:Expiry OR n:Address OR n:MedicalDetail\n" +
            "OPTIONAL MATCH (n)-[r:ISSUED_BY|CONTACT_OF|RENEWS_WITH]->(e:Entity)\nRETURN n, r, e",
        "Finance: spending" to "MATCH (s:Spending)\nOPTIONAL MATCH (s)-[a:AT]->(e:Entity)\nOPTIONAL MATCH (b:Bill)-[by:BILLED_BY]->(o:Entity)\nRETURN s, a, e, b, by, o",
        "Health: lab results" to "MATCH (r:LabReport)-[h:HAS_RESULT]->(t:LabResult)\nOPTIONAL MATCH (r)-[f:FROM_LAB]->(e:Entity)\n" +
            "RETURN r, h, t, f, e LIMIT 200",
        "Everything" to "MATCH (n)-[r]->(m)\nWHERE NOT n:Chunk AND NOT m:Chunk\nRETURN n, r, m LIMIT 300",
    )

    /** What a node is connected to, for Expand; `$id` is the node's element id. A message shows its chunks too. */
    const val NEIGHBOURS = "MATCH (n)-[r]-(m) WHERE elementId(n) = \$id RETURN n, r, m LIMIT 40"
}
