package app.brain2.memory

import app.brain2.core.privacy.NameSpotter
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Fact learning sized for the phone's small models: LFM3 names what a message mentions, and d1 decides which facts it
 * states.
 *
 * relate-memory's extraction asks one model for everything at once (entities, facts, ended facts and preferences),
 * which a large model does well. LFM3-1.7B named the right things but stated almost no facts (facts F1 0.22 on
 * relate-memory's gold set). So the work is split by what each model is good at:
 * 1. LFM3 lists the entities the message names and the user's preferences. A grammar lets it use only words of the
 *    message or names memory knows, and quote only the message's own sentences.
 * 2. Code lists every fact the library's ontology allows between those entities and the user.
 * 3. d1 answers one yes/no question per fact ("Does the message say that Tom lives in Manchester?"), one per current
 *    fact ("…that it is no longer true…?") and one per preference.
 * 4. Rules keep one fact per pair of entities, the most likely specific one if d1 is fairly sure of it ([SPECIFIC]),
 *    else a vague one it is sure of ([VAGUE]), and drop dates, amounts, feelings and generic words taken for names.
 * The answer is the library's own JSON, so the library checks and stores it as usual.
 *
 * It reads the library's prompt for what changes per message (who wrote it, the allowed facts, names in memory,
 * current facts and preferences), so it depends on that prompt's wording; LfmExtractionTest holds a real one. A
 * message the assistant wrote is not read at all: the assistant on this phone states no new facts about the user.
 */
object LfmExtraction {
    /**
     * d1's yes probability a fact needs to be kept: a specific fact ("works for") needs [SPECIFIC], a vague one ("likes",
     * "uses", "knows"…) [VAGUE]. d1 readily says yes to vague facts the message only suggests (0.80 for "Kenji likes
     * Nintendo" against 0.73 for "Kenji works for Nintendo", from "now works for Nintendo").
     */
    const val SPECIFIC = 0.6
    const val VAGUE = 0.8
    private const val MAX_NAME_WORDS = 5

    /** One allowed fact type, e.g. RESIDES_AT from PERSON to LOCATION. */
    data class FactType(val name: String, val from: List<String>, val to: List<String>, val description: String)

    /** What the library's prompt says about one message besides its fixed rules. */
    data class Request(
        val intro: String,
        val factTypes: List<FactType>,
        val earlier: String,
        val known: List<String>,
        val facts: List<Triple<String, String, String>>,
        val preferences: List<String>,
        val assistant: Boolean,
    )

    /** An entity the message names. */
    data class Entity(val name: String, val type: String, val aliases: List<String>)

    /** A fact d1 was asked about, with its yes probability. */
    data class Scored(val source: String, val type: String, val target: String, val probability: Double)

    private val TYPES = listOf("PERSON", "ORGANIZATION", "LOCATION", "EVENT", "OBJECT")
    private val CATEGORIES = listOf("food", "drink", "diet_health", "accommodation", "transport", "activities", "schedule", "budget",
        "communication", "other")
    // A catch-all type (RELATED_TO) and aliases as facts (ALIAS_OF) are left to the library's own extraction.
    private val SKIP_TYPES = setOf("ALIAS_OF", "RELATED_TO")
    // Asked once per pair: with the user as the target, else in name order.
    private val SYMMETRIC = setOf("KNOWS", "SIBLING_OF", "PARTNER_OF", "NEAR", "PARTNER_WITH")
    // Facts d1 says yes to when a message only suggests them; for a pair, a specific fact wins over these.
    private val VAGUE_TYPES = setOf("LIKES", "USES", "RECOMMENDED", "KNOWS", "LOCATED_AT", "VISITED", "PARTICIPATED_IN", "DISLIKES")
    // Words a small model takes for things: feelings and wants ("I don't like sushi" → "like"), and seasons.
    private val NOT_THINGS = setOf("like", "likes", "love", "loves", "hate", "hates", "want", "wants", "need", "needs", "prefer",
        "prefers", "enjoy", "enjoys", "dislike", "dislikes")
    private val SEASONS = setOf("summer", "winter", "spring", "autumn", "fall")
    private val FIRST_PERSON = Regex("\\b(i|i'm|i’m|i've|i'd|i'll|me|my|mine|we|our|us|ours)\\b", RegexOption.IGNORE_CASE)
    private val TIME = Regex("^(?:(?:last|next|this)\\s+)?(?:today|tonight|yesterday|tomorrow|now|week|weekend|month|year|night|" +
        "morning|evening|monday|tuesday|wednesday|thursday|friday|saturday|sunday|january|february|march|april|may|june|july|" +
        "august|september|october|november|december|\\d.*)$", RegexOption.IGNORE_CASE)
    private val STOP = setOf("i", "me", "my", "we", "our", "us", "you", "your", "he", "she", "it", "they", "them", "his", "her", "their",
        "the", "a", "an", "is", "are", "was", "were", "be", "to", "of", "in", "at", "on", "and", "or", "but", "so", "for", "with", "by",
        "from", "now", "today", "yesterday", "tomorrow", "this", "that", "not", "never", "no", "yes", "too", "also", "just", "very", "really")
    private val SAY = mapOf(
        "KNOWS" to "{a} and {b} know each other (friends, colleagues or acquaintances)",
        "SIBLING_OF" to "{a} is a brother or sister of {b}",
        "PARENT_OF" to "{a} is a mother or father of {b}",
        "PARTNER_OF" to "{a} is the spouse or romantic partner of {b}",
        "EMPLOYED_BY" to "{a} works for {b}",
        "MEMBER_OF" to "{a} belongs to {b} as a member, pupil or student",
        "SUBSIDIARY_OF" to "{a} is owned or controlled by {b}",
        "PARTNER_WITH" to "the organizations {a} and {b} work together",
        "HEADQUARTERS_AT" to "{a} has its main office in {b}",
        "OWNS" to "{a} owns {b}",
        "USES" to "{a} uses {b}",
        "RESIDES_AT" to "{a} lives in {b}",
        "LOCATED_AT" to "{a} is located in {b}",
        "LOCATED_IN" to "{a} is inside {b}",
        "NEAR" to "{a} is near {b}",
        "PARTICIPATED_IN" to "{a} took part in {b}",
        "OCCURRED_AT" to "{a} took place in {b}",
        "INVOLVED" to "{a} involved {b}",
        "VISITED" to "{a} has been to {b}",
        "PLANS_TO_VISIT" to "{a} plans to visit {b}",
        "BOOKED" to "{a} booked or bought {b}",
        "RECOMMENDED" to "{a} recommended {b}",
        "LIKES" to "{a} likes {b}",
        "DISLIKES" to "{a} dislikes {b}",
        "ALLERGIC_TO" to "{a} is allergic to {b}",
    )
    private val EMPTY = """{"entities": [], "relations": [], "ended": [], "preferences": []}"""

    /**
     * Learns one message: the LFM3 call, then d1's questions.
     *
     * @param system The library's extraction prompt for this message.
     * @param text The message, e.g. "My brother Tom lives in Manchester."
     * @param models The phone's models; [MemoryModels.yesNo] is d1.
     * @return The library's extraction JSON; the empty result for an assistant's message.
     * @throws app.brain2.core.ai.AiException If a model can't answer.
     */
    suspend fun extract(system: String, text: String, models: MemoryModels): String {
        val req = parse(system)
        if (req.assistant) return EMPTY
        val listed = models.textWithGrammar(thingsPrompt(req, text), thingsGrammar(req, text), maxTokens = 600)
        val (found, prefs) = readThings(listed)
        val entities = found.filter { it.name.lowercase() != "user" && mentioned(it, text) }.distinctBy { it.name.lowercase() }
        val nodes = (if (FIRST_PERSON.containsMatchIn(text)) listOf("user" to "PERSON") else emptyList()) + entities.map { it.name to it.type }
        val candidates = candidates(nodes, req.factTypes)
        val questions = candidates.withIndex().associate { (i, c) -> "f$i" to "Does the message say that ${say(c.second, c.first, c.third)}?" }
        val endedQ = req.facts.withIndex().associate { (i, f) ->
            "e$i" to "Does the message say that it is no longer true, or never was true, that ${say(f.second, f.first, f.third)}?"
        }
        val prefQ = prefs.withIndex().associate { (i, p) ->
            "p$i" to "Is \"${p.first}\" one of the writer's own likes, dislikes, needs or habits, as the message says?"
        }
        val answers = models.yesNo(text, questions + endedQ + prefQ)
        val scored = candidates.mapIndexed { i, c -> Scored(c.first, c.second, c.third, answers["f$i"] ?: 0.0) }
        val ended = req.facts.filterIndexed { i, _ -> (answers["e$i"] ?: 0.0) >= 0.5 }
        val corrections = if (ended.isEmpty()) emptyMap() else models.yesNo(text, ended.withIndex().associate { (i, f) ->
            "c$i" to "Does the message say that it was never true (a mistake being corrected) that ${say(f.second, f.first, f.third)}?"
        })
        val (keptEntities, facts) = keep(entities, scored, req.known)
        return buildJsonObject {
            put("entities", buildJsonArray {
                keptEntities.forEach { e -> add(buildJsonObject {
                    put("name", e.name); put("type", e.type)
                    put("aliases", JsonArray(e.aliases.filter { !it.equals(e.name, true) }.map { JsonPrimitive(it) }))
                }) }
            })
            put("relations", buildJsonArray {
                facts.forEach { f -> add(buildJsonObject {
                    put("source", f.source); put("type", f.type); put("target", f.target)
                    put("confidence", Math.round(f.probability * 100) / 100.0); put("evidence", sentenceFor(text, f.target, f.source))
                }) }
            })
            put("ended", buildJsonArray {
                ended.forEachIndexed { i, f -> add(buildJsonObject {
                    put("source", f.first); put("type", f.second); put("target", f.third)
                    put("correction", (corrections["c$i"] ?: 0.0) >= 0.5); put("evidence", sentenceFor(text, f.third, f.first))
                }) }
            })
            put("preferences", buildJsonArray {
                prefs.filterIndexed { i, _ -> (answers["p$i"] ?: 0.0) >= 0.5 }.forEach { (statement, rest) -> add(buildJsonObject {
                    put("category", rest[0]); put("preference", statement); put("context", null as String?)
                    put("replaces", rest[1]); put("confidence", 1.0); put("evidence", rest[2])
                }) }
            })
        }.toString()
    }

    /** Reads the parts of the library's prompt that change per message. */
    fun parse(system: String): Request {
        val intro = system.substringBefore("## Entities").trim()
        val types = Regex("^  - ([A-Z_]+): ([A-Z |]+?) -> ([A-Z |]+?)\\. (.+)$", RegexOption.MULTILINE).findAll(system).map { m ->
            FactType(m.groupValues[1], m.groupValues[2].split("|").map { it.trim() }, m.groupValues[3].split("|").map { it.trim() },
                m.groupValues[4].trim())
        }.toList()
        fun section(title: String) = Regex("^## " + Regex.escape(title) + "[^\\n]*\\n(.*?)(?=\\n\\n|\\n## |\\z)",
            setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL)).find(system)?.groupValues?.get(1)?.trim().orEmpty()
        fun items(title: String) = section(title).lines().filter { it.startsWith("- ") }.map { it.removePrefix("- ") }
        val kinds = types.map { it.name }.toSet()
        return Request(
            intro = intro,
            factTypes = types,
            earlier = section("Earlier messages"),
            // "- Hotel Granvia (LOCATION)" or, for a candidate, "- Hotel Granvia (LOCATION): its facts".
            known = (items("Entities already in memory") + items("Entities from memory that this message might mean"))
                .map { it.substringBefore(" (") }.filter { it.isNotBlank() && it != "user" }.distinct(),
            facts = items("Current facts about these entities").mapNotNull { splitFact(it, kinds) },
            preferences = items("The user's current preferences").map { it.replace(Regex("^\\[[a-z_]+]\\s*"), "") },
            assistant = "written by the assistant" in intro,
        )
    }

    /** "Anna RESIDES_AT Tokyo" → (Anna, RESIDES_AT, Tokyo); null if it names no known fact type. */
    fun splitFact(line: String, kinds: Set<String>): Triple<String, String, String>? {
        val words = line.split(" ")
        val i = words.indexOfFirst { it in kinds }.takeIf { it in 1 until words.size - 1 } ?: return null
        return Triple(words.take(i).joinToString(" "), words[i], words.drop(i + 1).joinToString(" "))
    }

    /** The message's sentences, and each clause of them: the exact quotes the model may give. */
    fun segments(text: String): List<String> = text.trim().split(Regex("(?<=[.!?;])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        .flatMap { s -> listOf(s) + s.split(Regex(",\\s+|\\s+(?:and|but|so|because|which|who)\\s+")).map { it.trim(' ', '.', ',', '!', '?', ';') }
            .filter { it.length >= 4 && it != s } }
        .distinct()

    /** The names an entity may have: one that memory knows, or a run of up to five words of the message. */
    fun names(text: String, known: List<String>): List<String> {
        val words = Regex("[\\w$£€][\\w'’.$£€-]*").findAll(text).map { it.value.trimEnd('.') }.toList()
        val spans = words.indices.flatMap { i ->
            (1..MAX_NAME_WORDS).mapNotNull { n ->
                words.subList(i, minOf(i + n, words.size)).takeIf { it.size == n }
                    ?.takeIf { it.first().lowercase() !in STOP && it.last().lowercase() !in STOP }?.joinToString(" ")
            }
        }
        return (known + spans).filter { it.isNotBlank() }.distinctBy { it.lowercase() }
    }

    /** The grammar of LFM3's answer: entities and preferences, with names and quotes from the message only. */
    fun thingsGrammar(req: Request, text: String): String {
        val name = names(text, req.known).joinToString(" | ") { lit(it) }
        val quote = segments(text).joinToString(" | ") { lit(it) }
        val replaces = (listOf("\"null\"") + req.preferences.map { lit(it) }).joinToString(" | ")
        return listOf(
            """root ::= "{" ws "\"entities\":" ws ents "," ws "\"preferences\":" ws prefs ws "}"""",
            """ents ::= "[" ws ( ent ( "," ws ent )* )? ws "]"""",
            """ent ::= "{" ws "\"name\":" ws name "," ws "\"type\":" ws ( ${TYPES.joinToString(" | ") { lit(it) }} ) "," ws "\"aliases\":" ws "[" ws ( name ( "," ws name )* )? ws "]" ws "}"""",
            "name ::= $name",
            "quote ::= $quote",
            """prefs ::= "[" ws ( pref ( "," ws pref )* )? ws "]"""",
            """pref ::= "{" ws "\"category\":" ws ( ${CATEGORIES.joinToString(" | ") { lit(it) }} ) "," ws "\"preference\":" ws short "," ws "\"replaces\":" ws ( $replaces ) "," ws "\"evidence\":" ws quote ws "}"""",
            """short ::= "\"" [^"\\\x7F\x00-\x1F?:()]{2,60} "\""""",
            """ws ::= " "?""",
        ).joinToString("\n")
    }

    /** LFM3's instructions: a short version of the library's, for listing what the message names. */
    fun thingsPrompt(req: Request, text: String): String = buildString {
        appendLine(req.intro).appendLine()
        appendLine("List what THE MESSAGE at the end names, as JSON. Only that message.")
        appendLine("- entities: each person, organization (company, school, clinic, shop), location (city, country, hotel, museum, " +
            "station), event (trip, meeting, appointment) or object (food, drug, product) it names, once. Not the writer: \"I\", " +
            "\"me\" and \"my\" are the user, who is always there. \"My sister Ana\" is Ana, with the alias \"sister\".")
        appendLine("- preferences: the writer's own likes, dislikes, needs and habits, as a short statement; replaces: the current " +
            "preference it changes, else null.").appendLine()
        appendLine("Example (someone else's message):")
        appendLine("Message: My cousin Maria lives in Porto and loves jazz. I hate early flights.")
        appendLine("""{"entities": [{"name": "Maria", "type": "PERSON", "aliases": ["cousin"]}, {"name": "Porto", "type": "LOCATION", "aliases": []}, {"name": "jazz", "type": "OBJECT", "aliases": []}], "preferences": [{"category": "transport", "preference": "dislikes early flights", "replaces": null, "evidence": "I hate early flights."}]}""")
        appendLine()
        if (req.earlier.isNotEmpty()) appendLine("## Earlier messages (only to understand the new one)").appendLine(req.earlier).appendLine()
        if (req.known.isNotEmpty()) {
            appendLine("## Names already in memory (if the message means one, use its exact name)")
            req.known.forEach { appendLine("- $it") }; appendLine()
        }
        if (req.preferences.isNotEmpty()) {
            appendLine("## The user's current preferences"); req.preferences.forEach { appendLine("- $it") }; appendLine()
        }
        appendLine("## The message").append(text)
    }

    /**
     * Every fact the ontology allows between [nodes], each pair of a symmetric type once.
     *
     * @param nodes The entities and the user, as (name, type), e.g. ("user", "PERSON"), ("Tom", "PERSON").
     * @return (source, type, target) for each, in a stable order; empty if fewer than two nodes.
     */
    fun candidates(nodes: List<Pair<String, String>>, types: List<FactType>): List<Triple<String, String, String>> =
        nodes.flatMap { (a, ta) ->
            nodes.flatMap { (b, tb) ->
                if (a == b) emptyList() else types.filter { t ->
                    t.name !in SKIP_TYPES && ta in t.from && tb in t.to &&
                        !(t.name in SYMMETRIC && (a == "user" || (b != "user" && a > b)))
                }.map { Triple(a, it.name, b) }
            }
        }

    /** The fact as d1 reads it, e.g. "the writer lives in Tokyo". */
    fun say(type: String, a: String, b: String): String {
        fun who(n: String) = if (n == "user") "the writer" else n
        return (SAY[type] ?: ("{a} " + type.lowercase().replace('_', ' ') + " {b}")).replace("{a}", who(a)).replace("{b}", who(b))
    }

    /**
     * The facts to keep, and their entities.
     *
     * An entity that is a date, a season, an amount, a feeling ("like") or one generic word ("hotel") is dropped with its
     * facts; one that is part of a longer name in the message or in memory ("Granvia" of "Hotel Granvia") takes that
     * name. Each pair of entities keeps one fact: its most likely specific fact if at least [SPECIFIC], else its most
     * likely vague fact if at least [VAGUE], else none.
     *
     * @param known Names memory knows.
     * @return The entities and facts kept, in the order given.
     */
    fun keep(entities: List<Entity>, scored: List<Scored>, known: List<String>): Pair<List<Entity>, List<Scored>> {
        val all = entities.map { it.name }
        val rename = HashMap<String, String?>()
        for (n in all) {
            val t = n.trim()
            val one = ' ' !in t
            if (TIME.matches(t) || t.any { it in "$£€" } || (one && (NameSpotter.isGeneric(t) || t.lowercase() in NOT_THINGS)) ||
                t.lowercase().substringAfterLast(' ') in SEASONS) { rename[n] = null; continue }
            val longer = (all + known).filter { !it.equals(n, true) && it.contains(n, ignoreCase = true) }
            if (longer.isNotEmpty()) rename[n] = longer.maxBy { it.length }
        }
        fun fix(n: String): String? = if (n in rename) rename[n] else n
        val pairs = LinkedHashMap<Set<String>, MutableList<Scored>>()
        for (s in scored) {
            val a = fix(s.source) ?: continue
            val b = fix(s.target) ?: continue
            if (a != b) pairs.getOrPut(setOf(a.lowercase(), b.lowercase())) { mutableListOf() } += s.copy(source = a, target = b)
        }
        val kept = pairs.values.mapNotNull { facts ->
            facts.filter { it.type !in VAGUE_TYPES && it.probability >= SPECIFIC }.maxByOrNull { it.probability }
                ?: facts.filter { it.type in VAGUE_TYPES && it.probability >= VAGUE }.maxByOrNull { it.probability }
        }
        return entities.filter { fix(it.name) == it.name } to kept
    }

    /** The sentence of [text] that names the first of [names] found; the first sentence if none does. */
    fun sentenceFor(text: String, vararg names: String): String {
        val sentences = text.trim().split(Regex("(?<=[.!?;])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        for (n in names) for (w in listOf(n) + n.split(" ").filter { it.length > 3 })
            sentences.firstOrNull { w.lowercase() != "user" && it.contains(w, ignoreCase = true) }?.let { return it }
        return sentences.firstOrNull() ?: text
    }

    // True if the message names the entity (by name, alias or a distinctive word of its name).
    private fun mentioned(e: Entity, text: String): Boolean =
        (listOf(e.name) + e.aliases + e.name.split(" ").filter { it.length > 3 }).any { it.isNotBlank() && text.contains(it, ignoreCase = true) }

    // LFM3's answer: the entities, and each preference as (statement, [category, replaces or null, evidence]).
    private fun readThings(answer: String): Pair<List<Entity>, List<Pair<String, List<String?>>>> = runCatching {
        val o = Json.parseToJsonElement(answer).jsonObject
        val entities = o["entities"]?.jsonArray.orEmpty().map { it.jsonObject }.map { e ->
            Entity(e.str("name").orEmpty(), e.str("type") ?: "OBJECT", e["aliases"]?.jsonArray.orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull })
        }.filter { it.name.isNotBlank() }
        val prefs = o["preferences"]?.jsonArray.orEmpty().map { it.jsonObject }.mapNotNull { p ->
            val s = p.str("preference")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            s to listOf(p.str("category") ?: "other", p.str("replaces"), p.str("evidence").orEmpty())
        }
        entities to prefs
    }.getOrDefault(emptyList<Entity>() to emptyList())

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    /** A GBNF literal matching the JSON string for [s], quotes included. */
    fun lit(s: String): String {
        val json = Json.encodeToString(String.serializer(), s)
        return "\"" + json.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }
}
