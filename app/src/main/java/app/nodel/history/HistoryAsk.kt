package app.nodel.history

import app.nodel.core.data.NodelDatabase
import app.nodel.memory.NodelMemory
import java.time.LocalDate

/**
 * Ask's step for time questions about people and things ([HistoryRules]): when someone first or last came up, who was
 * new in a month, a thing's story, what the notes said before a day, when someone started or left somewhere or the user
 * decided something, who was the user's contact somewhere at a time, and what the user wrote in a period.
 *
 * The memory graph says who or what the question means: names and other names, entities merged into one, and the
 * links that say who "Rosa's husband" is (none: the notes don't mention one). The dates are the user's own notes'
 * (not documents', which carry the day they were added): each note that names them, or that memory says mentions
 * them. Rules write the reply. A question it doesn't recognise, or about no one memory knows, goes on to Ask's other
 * steps as before.
 */
class HistoryAsk(private val memory: NodelMemory, private val db: NodelDatabase) {
    /** Someone or something memory knows, by all its names. */
    private data class Known(val id: String, val name: String, val type: String, val names: List<String>)

    /**
     * Returns the answer to [question], or null when it isn't a time question about someone or something memory knows.
     *
     * @param live Answer only where the user lives (true: Personal, which answers address questions from its records,
     *   has had its turn) or only the others (false).
     */
    suspend fun answer(question: String, live: Boolean = false, today: LocalDate = LocalDate.now()): HistoryRules.Answer? {
        val ask = HistoryRules.parse(question, today) ?: return null
        if ((ask is HistoryRules.Ask.Live) != live) return null
        val known = known()
        val notes = db.notes().written().mapNotNull { n -> runCatching { LocalDate.parse(n.noteDate) }.getOrNull()?.let { HistoryRules.Mention(it, n.text) } }
        fun mentions(names: List<String>) = notes.filter { m -> names.any { HistoryRules.mentions(m.text, it) } }
        return when (ask) {
            is HistoryRules.Ask.NewPeople -> {
                val people = known.filter { it.type == "PERSON" }.mapNotNull { p ->
                    mentions(p.names).firstOrNull()?.day?.takeIf { !it.isBefore(ask.from) && !it.isAfter(ask.to) }?.let { p.name to it }
                }
                HistoryRules.Answer(HistoryRules.newPeople(ask.label, people, today), "new")
            }
            is HistoryRules.Ask.First -> resolve(ask.phrase, known)?.let { r ->
                val k = r.getOrNull() ?: return HistoryRules.Answer("Your notes don't mention ${ask.phrase}.", "first")
                HistoryRules.Answer(HistoryRules.first(k.name, mentions(k.names).firstOrNull(), k.names, today), "first")
            }
            is HistoryRules.Ask.Last -> resolve(ask.phrase, known)?.let { r ->
                val k = r.getOrNull() ?: return HistoryRules.Answer("Your notes don't mention ${ask.phrase}.", "last")
                HistoryRules.Answer(HistoryRules.last(k.name, mentions(k.names).lastOrNull(), k.names, today), "last")
            }
            is HistoryRules.Ask.Story -> resolve(ask.phrase, known)?.getOrNull()?.let { k ->
                // An organisation's story is told through the people who work there too ("Gemma, who works there").
                val staff = if (k.type == "ORGANIZATION") staff(k.id, known) else emptyList()
                val names = k.names + staff.flatMap { it.names }
                val also = staff.takeIf { it.isNotEmpty() }?.let { s -> s.joinToString(" and ") { it.name } + ", who ${if (s.size == 1) "works" else "work"} there" }
                // No note names it: its story may be in documents ("How has my ferritin changed?" is Health's), so it
                // goes on.
                mentions(names).takeIf { it.isNotEmpty() }?.let { HistoryRules.Answer(HistoryRules.story(k.name, it, names, today, also), "story") }
            }
            is HistoryRules.Ask.Before -> resolve(ask.phrase, known)?.getOrNull()?.let { k ->
                HistoryRules.Answer(HistoryRules.before(k.name, ask.label, mentions(k.names).filter { it.day.isBefore(ask.day) }, k.names, today), "before")
            }
            is HistoryRules.Ask.Event -> resolve(ask.phrase, known)?.getOrNull()?.let { k ->
                val who = ask.who?.let { w -> resolve(w, known)?.getOrNull()?.name ?: w }
                HistoryRules.event(who, ask.verb, k.name, mentions(k.names), k.names, today)?.let { HistoryRules.Answer(it, "event") }
            }
            is HistoryRules.Ask.Staff -> resolve(ask.phrase, known)?.getOrNull()?.let { place ->
                val people = linked(place.id, ask.from ?: today, ask.to ?: today, known).map { p -> p.name to mentions(p.names).firstOrNull() }
                HistoryRules.Answer(HistoryRules.staff(ask.role, place.name, ask.label, people, today), "staff")
            }
            is HistoryRules.Ask.Live -> HistoryRules.live(ask, places(), today)?.let { HistoryRules.Answer(it, "live") }
            is HistoryRules.Ask.Period ->
                HistoryRules.Answer(HistoryRules.written(ask.label, notes.filter { !it.day.isBefore(ask.from) && !it.day.isAfter(ask.to) }, today), "period")
        }
    }

    // Who or what [phrase] means: the known entity whose name (or other name) it contains, the longest first; through a
    // link when it names someone by another ("Rosa's husband": Rosa's PARTNER_OF). Null when it names no one memory
    // knows (another step may know them); a failure when it names someone through a link memory doesn't have.
    private suspend fun resolve(phrase: String, known: List<Known>): Result<Known>? {
        val rel = Regex("^(.+?)'s (\\p{L}+)$").find(phrase.trim())
        val base = rel?.groupValues?.get(1) ?: phrase
        val k = known.filter { it.name.lowercase() != "user" }.flatMap { k -> k.names.map { it to k } }
            .filter { (n, _) -> n.length >= 3 && HistoryRules.mentions(base, n) }.maxByOrNull { it.first.length }?.second ?: return null
        if (rel == null) return Result.success(k)
        val types = ROLES[rel.groupValues[2].lowercase()] ?: return Result.success(k)
        val linked = memory.use { m ->
            m.client.db.runRaw("""
                MATCH (a:Entity {id: ${'$'}id})-[:SUBJECT_OF|OBJECT]-(f:Fact)-[:SUBJECT_OF|OBJECT]-(b:Entity)
                WHERE f.type IN ${'$'}types AND b <> a AND f.valid_until IS NULL AND b.type = 'PERSON'
                RETURN DISTINCT b.id AS id
            """.trimIndent(), mapOf("id" to k.id, "types" to types))
        }.mapNotNull { it["id"] as? String }
        return known.firstOrNull { it.id in linked }?.let { Result.success(it) } ?: Result.failure(NoSuchElementException(phrase))
    }

    // Where the user lives, lived or will live: memory's RESIDES_AT facts with their own days (a start the note gave,
    // "From 9 January …", or the day it was said), each with the words that said it (the dating message's first).
    private suspend fun places(): List<HistoryRules.Place> = memory.use { m ->
        m.client.db.runRaw("""
            MATCH (:Entity {user_id: ${'$'}u, name: 'user'})-[:SUBJECT_OF]->(f:Fact {type: 'RESIDES_AT'})-[:OBJECT]->(p:Entity)
            OPTIONAL MATCH (msg:Message)-[st:STATES]->(f)
            WITH p, f, msg, st ORDER BY CASE WHEN msg.id = f.dated_by THEN 0 ELSE 1 END, msg.created_at
            RETURN p.name AS place, toString(f.valid_from) AS from, toString(f.valid_until) AS until,
                   collect(st.evidence)[0] AS said, collect(toString(msg.created_at))[0] AS saidOn
        """.trimIndent(), mapOf("u" to NodelMemory.USER))
    }.mapNotNull { r ->
        fun day(k: String) = (r[k] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        HistoryRules.Place(r["place"] as? String ?: return@mapNotNull null, day("from"), day("until"), r["said"] as? String, day("saidOn"))
    }

    // People with an EMPLOYED_BY or MEMBER_OF link to the place that held at some time between [from] and [to]: begun by
    // [to], not ended before [from] (the facts' own days).
    private suspend fun linked(placeId: String, from: LocalDate, to: LocalDate, known: List<Known>): List<Known> = memory.use { m ->
        m.client.db.runRaw("""
            MATCH (p:Entity {type: 'PERSON'})-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity {id: ${'$'}id})
            WHERE f.type IN ['EMPLOYED_BY', 'MEMBER_OF'] AND toLower(p.name) <> 'user'
              AND (f.valid_from IS NULL OR date(f.valid_from) <= date(${'$'}to))
              AND (f.valid_until IS NULL OR date(f.valid_until) >= date(${'$'}from))
            RETURN DISTINCT p.id AS id
        """.trimIndent(), mapOf("id" to placeId, "from" to from.toString(), "to" to to.toString()))
    }.mapNotNull { r -> known.firstOrNull { it.id == r["id"] } }

    // People with a current EMPLOYED_BY or MEMBER_OF link to the organisation.
    private suspend fun staff(orgId: String, known: List<Known>): List<Known> = memory.use { m ->
        m.client.db.runRaw("""
            MATCH (p:Entity {type: 'PERSON'})-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity {id: ${'$'}id})
            WHERE f.type IN ['EMPLOYED_BY', 'MEMBER_OF'] AND f.valid_until IS NULL AND toLower(p.name) <> 'user'
            RETURN DISTINCT p.id AS id
        """.trimIndent(), mapOf("id" to orgId))
    }.mapNotNull { r -> known.firstOrNull { it.id == r["id"] } }

    // Every entity memory keeps, with its other names and the names of entities merged into it.
    private suspend fun known(): List<Known> = memory.use { m ->
        m.client.db.runRaw("""
            MATCH (e:Entity {user_id: ${'$'}u}) WHERE NOT (e)-[:MERGED_INTO]->()
            OPTIONAL MATCH (x:Entity)-[:MERGED_INTO]->(e)
            RETURN e.id AS id, e.name AS name, e.type AS type, coalesce(e.aliases, []) AS aliases, collect(x.name) AS merged
        """.trimIndent(), mapOf("u" to NodelMemory.USER))
    }.mapNotNull { r ->
        val name = r["name"] as? String ?: return@mapNotNull null
        val names = (listOf(name) + (r["aliases"] as? List<*>).orEmpty() + (r["merged"] as? List<*>).orEmpty())
            .filterIsInstance<String>().map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        Known(r["id"] as? String ?: return@mapNotNull null, name, r["type"] as? String ?: "", names)
    }

    private companion object {
        // Who someone is to another, as memory's fact types say it.
        val ROLES = mapOf(
            "husband" to listOf("PARTNER_OF"), "wife" to listOf("PARTNER_OF"), "partner" to listOf("PARTNER_OF"),
            "boyfriend" to listOf("PARTNER_OF"), "girlfriend" to listOf("PARTNER_OF"),
            "sister" to listOf("SIBLING_OF", "RELATIVE_OF"), "brother" to listOf("SIBLING_OF", "RELATIVE_OF"),
            "mum" to listOf("PARENT_OF"), "mother" to listOf("PARENT_OF"), "dad" to listOf("PARENT_OF"), "father" to listOf("PARENT_OF"),
            "manager" to listOf("MANAGES"), "boss" to listOf("MANAGES"),
        )
    }
}
