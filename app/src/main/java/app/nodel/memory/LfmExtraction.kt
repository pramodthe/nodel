package app.nodel.memory

import app.nodel.core.privacy.NameSpotter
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
 * 1. GLiNER2.5 lists the entities the message names, when it's on the phone ([fromSpans]); LFM3 then writes the user's
 *    preferences, only when d1 says the message states one. Without GLiNER, LFM3 lists both, its grammar allowing only
 *    words of the message or names memory knows, and quotes of the message's own sentences. On relate-memory's gold
 *    set, GLiNER for the entities scored facts F1 0.83 against LFM3's 0.78, and 0.80 against 0.70 on a held-out set,
 *    in a quarter of the time (bench/extraction/summary.md).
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
        /** The people among [known], e.g. ["Aunt Carol", "Priya"]. */
        val knownPeople: List<String> = emptyList(),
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

    /** What GLiNER looks for: the library's kinds of entities, each with what it covers. */
    val LABELS = linkedMapOf(
        "PERSON" to "A person named in the message, e.g. Ana, Mum, Dr Patel",
        "ORGANIZATION" to "A company, employer, school, clinic, shop or club",
        "LOCATION" to "A city, country, area, street, hotel, museum, station or venue",
        "EVENT" to "A trip, meeting, appointment, party or other event",
        "OBJECT" to "A food, drink, drug, product, book, pet or other thing",
    )
    // Chosen on the gold set's 23 messages with d1: its five with a preference scored 0.92–0.99, the others at most 0.13
    // ("…what the writer likes, dislikes, needs…" missed allergies and budgets: 0.08 for "I'm allergic to penicillin").
    private const val STATES_PREFERENCE = "Does the message state one of the writer's own preferences, allergies, limits (such as a budget) or habits?"
    private val TITLES = setOf("dr", "mr", "mrs", "ms", "miss", "prof")
    private fun TITLED(name: String) = Regex("\\b((?:dr|mr|mrs|ms|miss|prof)\\.?\\s+)" + Regex.escape(name) + "\\b", RegexOption.IGNORE_CASE)
    // One word of letters, the kind of name GLiNER mislabels: "priya", "Pri" (not "Kemp Town", not "LH-200").
    private val ONE_NAME = Regex("\\p{L}[\\p{L}'’-]{1,20}")
    private val POSSESSIVES = setOf("his", "her", "their", "my", "our", "your", "its")
    private val CODE = Regex("[A-Z]{2,4}")
    private val PARENT_ROLES = setOf("mum", "mom", "mother", "dad", "father")
    private val CHILD_ROLES = setOf("son", "daughter")
    private val SIBLING_ROLES = setOf("sister", "brother")
    private val PARTNER_ROLES = setOf("wife", "husband", "partner", "girlfriend", "boyfriend")
    private val ALL_ROLES = PARENT_ROLES + CHILD_ROLES + SIBLING_ROLES + PARTNER_ROLES
    private val ROLES = listOf("best friend", "sister", "brother", "mum", "mom", "mother", "dad", "father", "aunt", "uncle", "cousin",
        "friend", "boss", "manager", "colleague", "partner", "wife", "husband", "girlfriend", "boyfriend", "flatmate", "housemate",
        "landlord", "landlady", "neighbour", "neighbor", "son", "daughter", "niece", "nephew", "grandma", "grandad", "gran",
        "doctor", "gp", "dentist", "therapist")

    /**
     * Learns one message: the LFM3 call, then d1's questions.
     *
     * @param system The library's extraction prompt for this message.
     * @param text The message, e.g. "My brother Tom lives in Manchester."
     * @param models The phone's models; [MemoryModels.yesNo] is d1.
     * @return The library's extraction JSON; the empty result for an assistant's message.
     * @throws app.nodel.core.ai.AiException If a model can't answer.
     */
    suspend fun extract(system: String, text: String, models: MemoryModels): String {
        val req = parse(system)
        // The day the message was written, as relate-memory's prompt says it ("… on Monday 2026-11-20").
        val written = Regex("\\b(\\d{4}-\\d{2}-\\d{2})\\b").find(req.intro)?.let { runCatching { java.time.LocalDate.parse(it.groupValues[1]) }.getOrNull() }
        if (req.assistant) return EMPTY
        val spans = models.entities(text, LABELS)
        val (found, prefs) = if (spans == null) {
            readThings(models.textWithGrammar(thingsPrompt(req, text), thingsGrammar(req, text), maxTokens = 600))
        } else {
            // GLiNER names the things; LFM3 writes the writer's own preferences, only when there is one to write.
            val states = FIRST_PERSON.containsMatchIn(text) &&
                (!models.canDecide() || (models.yesNo(text, mapOf("p" to STATES_PREFERENCE))["p"] ?: 0.0) >= 0.5)
            val prefs = if (!states) emptyList() else
                readThings(models.textWithGrammar(thingsPrompt(req, text), thingsGrammar(req, text, withEntities = false), maxTokens = 400)).second
            retype(fromSpans(spans, text), text, models) to prefs
        }
        // An address the user gives for themselves ("my address will be Flat 2, 14 Marlow Terrace, Brighton") is a place
        // memory can hold: GLiNER's span stops at its commas. Personal's rules find it (PersonalText).
        val addresses = runCatching { app.nodel.personal.PersonalText.details(text) }.getOrDefault(emptyList())
            .filter { it.kind == app.nodel.personal.PersonalText.Kind.ADDRESS && it.whose == app.nodel.personal.PersonalText.ME }
            .map { Entity(it.value.trim().trimEnd('.'), "LOCATION", emptyList()) }
        val entities = (found + addresses).filter { it.name.lowercase() != "user" && mentioned(it, text) }.map(::capitalised).distinctBy { it.name.lowercase() }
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
        val scored = withCues(text, byRole(entities, text, candidates.mapIndexed { i, c -> Scored(c.first, c.second, c.third, answers["f$i"] ?: 0.0) }))
        // d1's "no longer true" ends a fact only when the message names both its sides, and a lasting one only as a
        // correction (endable): it ended "Sam KNOWS user" for "her breakup with Sam", and "user WANTS_TO_WORK_AT Halcyon"
        // for a note about a flat.
        val maybeEnded = req.facts.filterIndexed { i, f -> (answers["e$i"] ?: 0.0) >= 0.5 && endable(f, text, correction = true) }
        val corrections = if (maybeEnded.isEmpty()) emptyMap() else models.yesNo(text, maybeEnded.withIndex().associate { (i, f) ->
            "c$i" to "Does the message say that it was never true (a mistake being corrected) that ${say(f.second, f.first, f.third)}?"
        })
        val ended = maybeEnded.withIndex().filter { (i, f) -> endable(f, text, correction = (corrections["c$i"] ?: 0.0) >= 0.5) }
        val (keptEntities, kept) = keep(entities, scored, req.known, req.knownPeople)
        // The writer's own address ("my address will be Flat 2, 14 Marlow Terrace") is where the writer lives, not anyone
        // else the sentence names: d1 also said Rosa would live there.
        val own = addresses.map { it.name.lowercase() }.toSet()
        val facts = kept.filterNot { it.type == "RESIDES_AT" && it.target.lowercase() in own && it.source != "user" }
        return buildJsonObject {
            put("entities", buildJsonArray {
                keptEntities.forEach { e -> add(buildJsonObject {
                    put("name", e.name); put("type", e.type)
                    put("aliases", JsonArray(e.aliases.filter { !it.equals(e.name, true) }.map { JsonPrimitive(it) }))
                }) }
            })
            put("relations", buildJsonArray {
                facts.forEach { f -> add(buildJsonObject {
                    val evidence = sentenceFor(text, f.target, f.source)
                    put("source", f.source); put("type", f.type); put("target", f.target)
                    put("confidence", Math.round(f.probability * 100) / 100.0); put("evidence", evidence)
                    // The start its sentence gives ("From 9 January my address will be …"): memory keeps the fact from
                    // then, not from the day it was written (FactDates).
                    written?.let { FactDates.start(evidence, it) }?.let { put("valid_from", it.toString()) }
                }) }
            })
            put("ended", buildJsonArray {
                ended.forEach { (i, f) -> add(buildJsonObject {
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
            knownPeople = (items("Entities already in memory") + items("Entities from memory that this message might mean"))
                .filter { Regex("\\(PERSON\\b").containsMatchIn(it) }.map { it.substringBefore(" (") }.filter { it.isNotBlank() && it != "user" }.distinct(),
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

    /**
     * The grammar of LFM3's answer: entities and preferences, with names and quotes from the message only.
     *
     * @param withEntities False when GLiNER lists the entities: the list is then always empty.
     */
    fun thingsGrammar(req: Request, text: String, withEntities: Boolean = true): String {
        val name = names(text, req.known).joinToString(" | ") { lit(it) }
        val quote = segments(text).joinToString(" | ") { lit(it) }
        val replaces = (listOf("\"null\"") + req.preferences.map { lit(it) }).joinToString(" | ")
        return listOf(
            """root ::= "{" ws "\"entities\":" ws ents "," ws "\"preferences\":" ws prefs ws "}"""",
            if (withEntities) """ents ::= "[" ws ( ent ( "," ws ent )* )? ws "]"""" else """ents ::= "[" ws "]"""",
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
     * facts; one that is part of a longer name in the same message ("Riverside" of "Riverside Clinic") takes that name.
     * A person takes the name of a person memory knows when it is the same one ([samePerson]: "Carol" is "Aunt Carol",
     * "Priy" is "Priya"). Nothing else takes a name from memory: "Brighton" had become "Brighton Churchill Square" (an
     * Argos receipt's) and "his card" the dentist's "Appointment card"; whether two such names are one is left to
     * relate-memory, which merges only when they also share neighbours. Each pair of entities keeps one fact: its most likely specific fact if at least [SPECIFIC], else its most
     * likely vague fact if at least [VAGUE], else none.
     *
     * @param known Names memory knows.
     * @param knownPeople The people among them.
     * @return The entities and facts kept, in the order given.
     */
    fun keep(entities: List<Entity>, scored: List<Scored>, known: List<String>, knownPeople: List<String> = emptyList()): Pair<List<Entity>, List<Scored>> {
        val all = entities.map { it.name }
        val rename = HashMap<String, String?>()
        for (n in all) {
            val t = n.trim()
            val one = ' ' !in t
            if (TIME.matches(t) || t.any { it in "$£€" } || (one && (NameSpotter.isGeneric(t) || t.lowercase() in NOT_THINGS)) ||
                t.lowercase().substringAfterLast(' ') in SEASONS) { rename[n] = null; continue }
            val longer = all.filter { !it.equals(n, true) && it.contains(n, ignoreCase = true) }
            if (longer.isNotEmpty()) rename[n] = longer.maxBy { it.length }
            else if (entities.firstOrNull { it.name == n }?.type == "PERSON") samePerson(t, knownPeople)?.let { rename[n] = it }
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

    /**
     * The person memory knows that [name] is, or null: the same name once titles are stripped ("Carol" is "Aunt Carol",
     * "Ms Maya Hart" is "Maya Hart"), or a typo of one (RapidFuzz's ratio at least 88, both at least four letters: "Priy"
     * is "Priya"). A closer call ("Pri" and "Priya", 75; "Tom" and "Tomas", 75; "Daniel" and "Danielle", 86) stays apart:
     * a name score can't tell a short form from another person.
     *
     * @param people The people memory knows, e.g. ["Aunt Carol", "Priya"].
     */
    internal fun samePerson(name: String, people: List<String>): String? {
        val n = withoutTitles(name)
        if (n.isEmpty()) return null
        people.firstOrNull { !it.equals(name, true) && withoutTitles(it) == n }?.let { return it }
        return people.filter { !it.equals(name, true) }
            .map { it to withoutTitles(it) }
            .filter { (_, p) -> n.length >= 4 && p.length >= 4 && ratio(n, p) >= TYPO }
            .maxByOrNull { (_, p) -> ratio(n, p) }?.first
    }

    private const val TYPO = 88.0
    // Words before a person's name that don't change who it is ("Aunt Carol" is "Carol").
    private val BEFORE_NAMES = setOf("dr", "mr", "mrs", "ms", "miss", "mx", "prof", "sir", "aunt", "auntie", "uncle")

    private fun withoutTitles(name: String) =
        name.lowercase().replace(".", " ").split(Regex("\\s+")).filter { it.isNotBlank() && it !in BEFORE_NAMES }.joinToString(" ")

    // RapidFuzz's fuzz.ratio: 100 × 2 × (longest common subsequence) / (both lengths), e.g. "priy"/"priya" 88.9.
    internal fun ratio(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 100.0
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 1..a.length) for (j in 1..b.length)
            dp[i][j] = if (a[i - 1] == b[j - 1]) dp[i - 1][j - 1] + 1 else maxOf(dp[i - 1][j], dp[i][j - 1])
        return 200.0 * dp[a.length][b.length] / (a.length + b.length)
    }

    /**
     * [e] with a person's name capitalised when a voice note wrote it in lower case ("tom" → "Tom", "aunt carol" → "Aunt
     * Carol"). The memory library takes a person whose name is all lower case for a role word ("sister", "boss") and
     * merges or flags it with a named person who has the same link to the user: Maya's "told tom…" made Tom, her boss,
     * part of Jonah. A role word itself ("sister", "best friend") stays as it is.
     */
    fun capitalised(e: Entity): Entity {
        if (e.type != "PERSON" || e.name != e.name.lowercase() || e.name in ROLES || e.name in ALL_ROLES) return e
        return e.copy(name = e.name.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } })
    }

    /**
     * GLiNER's spans as the message's entities: each name once, with its most confident label; no pronouns, no title
     * alone ("Dr"), no possessive "'s". A title before a person's name joins it ("Dr" + "Okafor" is "Dr Okafor"), a span
     * that stops at a title's or an initial's dot takes the surname after it ("Dr A." in "Dr A. Okafor" is "Dr Okafor"),
     * and a role the message gives a person becomes another name for them ("my sister Rosa": Rosa, alias "sister").
     *
     * @param spans What GLiNER found in [text].
     * @return The entities, most confident first; empty if it found none.
     */
    fun fromSpans(spans: List<app.nodel.core.ai.Gliner.Span>, text: String): List<Entity> {
        val out = LinkedHashMap<String, Entity>()
        for (sp in spans.sortedByDescending { it.confidence }) {
            var name = sp.text.trim().trim('.', ',', ';', ':', '!', '?', '"', '\'', '“', '”').replace(Regex("['’]s$"), "")
            // GLiNER's span stops at the dot of a title or an initial: "Dr A." of "Dr A. Okafor", "Dr." of "Dr. Okafor"
            // (memory learned a person "Dr A", and no Okafor at all). The surname after it is the name; the initial is
            // dropped, so a letter's "Dr A. Okafor" and a note's "Dr. Okafor" are one person, "Dr Okafor".
            if (sp.label == "PERSON") surnameAfter(sp.text.trim(), text)?.let { name = it }
            if (name.isEmpty() || ExtractionCleanup.isPronoun(name) || name.lowercase().trimEnd('.') in TITLES || name.equals("user", true)) continue
            // "His sister" is a role, not a name (the name, if the message gives one, is its own span); "MCV" or "CRP" in
            // a lab report is a test, not a person.
            if (name.substringBefore(' ').lowercase() in POSSESSIVES || (sp.label == "PERSON" && CODE.matches(name))) continue
            if (sp.label == "PERSON") TITLED(name).find(text)?.let { m -> name = m.groupValues[1].replace(".", "").trim() + " " + name }
            out.putIfAbsent(name.lowercase(), Entity(name, sp.label, if (sp.label == "PERSON") roles(name, text) else emptyList()))
        }
        return out.values.toList()
    }

    // "Dr A." followed by "Okafor" in [text] → "Dr Okafor"; "A." → "Okafor". Null unless [span] ends with a title or an
    // initial and its dot, and a capitalised word follows it.
    private fun surnameAfter(span: String, text: String): String? {
        if (!span.endsWith(".")) return null
        val words = span.trimEnd('.').split(Regex("\\s+"))
        val last = words.last()
        if (last.lowercase() !in TITLES && !Regex("[A-Z]").matches(last)) return null
        // "Dr. Okafor's clinic": the name, not its possessive.
        val surname = Regex(Regex.escape(span) + "\\s+([A-Z][\\p{L}'’-]+)").find(text)?.groupValues?.get(1)?.replace(Regex("['’]s$"), "") ?: return null
        val title = words.firstOrNull { it.lowercase() in TITLES }
        return listOfNotNull(title, surname).joinToString(" ")
    }

    /**
     * GLiNER labels some people as places or organizations: a name in a lower-case voice note ("drinks with priya",
     * LOCATION) or before a possessive ("Priya's book club", ORGANIZATION). Memory keeps the kind a name first came
     * with, so on Maya's notes Priya was stored as a place and had no profile. d1 is asked about each one-word name that
     * isn't a person ("Is "priya" the name of a person in this message?"), all in one batch; a yes makes it a PERSON.
     *
     * @return [entities], with those d1 says are people as PERSON; unchanged without d1 or without such names.
     */
    suspend fun retype(entities: List<Entity>, text: String, models: MemoryModels): List<Entity> {
        val asked = entities.withIndex().filter { (_, e) -> e.type != "PERSON" && ONE_NAME.matches(e.name) }
        if (asked.isEmpty() || !models.canDecide()) return entities
        val yes = models.yesNo(text, asked.associate { (i, e) -> "k$i" to "Is \"${e.name}\" the name of a person in this message?" })
        return entities.mapIndexed { i, e -> if ((yes["k$i"] ?: 0.0) >= 0.5) e.copy(type = "PERSON") else e }
    }

    // "my sister Rosa", "Rosa, my sister": the role, as another name for the person ("Rosa, my sister's friend" isn't).
    private fun roles(name: String, text: String): List<String> {
        val n = Regex.escape(name.substringAfterLast(' ').takeIf { name.substringBefore(' ').lowercase() in TITLES } ?: name)
        val r = ROLES.joinToString("|")
        return listOf(Regex("\\bmy ($r) $n\\b", RegexOption.IGNORE_CASE), Regex("\\b$n,? (?:my|our) ($r)\\b(?!['’]s)", RegexOption.IGNORE_CASE))
            .flatMap { re -> re.findAll(text).map { it.groupValues[1].lowercase() } }.distinct()
    }

    /**
     * A family tie, a job, a recommendation, a gift, owning or using something needs a word for it near the fact's other
     * end ([FactCues]): d1 said yes to "the user is Rosa's parent", "the user manages Tom" and "the user works for Sussex
     * Pathology" (a letterhead) from messages that only mention them. Such facts without one are set to 0, so they
     * aren't kept. (The word was once looked for anywhere in the message: "Mum" in a note made the user Tom's parent.)
     */
    fun withCues(text: String, scored: List<Scored>): List<Scored> =
        scored.map { s -> if (!FactCues.supports(text, s.source, s.type, s.target)) s.copy(probability = 0.0) else s }

    /**
     * A family tie the message names outright decides that fact, whatever d1 said: "my mother Rosa" is Rosa PARENT_OF
     * the user (never the other way round), "my son Ben" the user PARENT_OF Ben, "my sister Anna" SIBLING_OF, "my wife
     * Priya" PARTNER_OF. d1 sometimes chose the wrong direction or a sibling for a friend; the words leave no doubt.
     *
     * @return [scored] with those facts at 0.99 and their reverse at 0; unchanged when the message names no such tie.
     */
    fun byRole(entities: List<Entity>, text: String, scored: List<Scored>): List<Scored> {
        val sure = HashMap<Triple<String, String, String>, Double>()
        for (e in entities.filter { it.type == "PERSON" }) for (role in roles(e.name, text)) {
            val (yes, no) = when (role) {
                in PARENT_ROLES -> Triple(e.name, "PARENT_OF", "user") to Triple("user", "PARENT_OF", e.name)
                in CHILD_ROLES -> Triple("user", "PARENT_OF", e.name) to Triple(e.name, "PARENT_OF", "user")
                in SIBLING_ROLES -> Triple(e.name, "SIBLING_OF", "user") to null
                in PARTNER_ROLES -> Triple(e.name, "PARTNER_OF", "user") to null
                else -> continue
            }
            sure[yes] = 0.99; if (no != null) sure[no] = 0.0
        }
        if (sure.isEmpty()) return scored
        return scored.map { s -> sure[Triple(s.source, s.type, s.target)]?.let { p -> s.copy(probability = p) } ?: s }
    }

    /** The sentence of [text] that names the first of [names] found; the first sentence if none does. */
    fun sentenceFor(text: String, vararg names: String): String {
        val sentences = text.trim().split(Regex("(?<=[.!?;])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        for (n in names) for (w in listOf(n) + n.split(" ").filter { it.length > 3 })
            sentences.firstOrNull { w.lowercase() != "user" && it.contains(w, ignoreCase = true) }?.let { return it }
        return sentences.firstOrNull() ?: text
    }

    /**
     * Returns whether d1's "it is no longer true" may end [fact]: the message must name both its sides (the user by the
     * writer's own words, "I", "my"), since d1 also said yes for facts about things the message doesn't mention; and a
     * lasting fact ([LASTING]: knowing someone, family, other names, a past event) doesn't stop being true, so it ends
     * only as a correction ("Tom was never my brother").
     *
     * @param fact (source, type, target), e.g. ("user", "RESIDES_AT", "Hove").
     * @param correction Whether d1 said the message corrects a mistake (never true).
     */
    internal fun endable(fact: Triple<String, String, String>, text: String, correction: Boolean): Boolean {
        fun named(name: String) = if (name.equals("user", ignoreCase = true)) FIRST_PERSON.containsMatchIn(text)
            else (listOf(name) + name.split(" ").filter { it.length > 3 }).any { it.isNotBlank() && text.contains(it, ignoreCase = true) }
        return named(fact.first) && named(fact.third) && (fact.second !in LASTING || correction)
    }

    // Facts that don't stop being true: knowing someone, family, another name for the same thing, and past events.
    private val LASTING = setOf("KNOWS", "PARENT_OF", "SIBLING_OF", "RELATIVE_OF", "ALIAS_OF", "STUDIED_AT", "VISITED", "GAVE",
        "RECOMMENDED", "PARTICIPATED_IN", "HAPPENED_ON", "OCCURRED_AT", "INVOLVED")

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
