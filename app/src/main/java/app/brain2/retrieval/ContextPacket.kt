package app.brain2.retrieval

import app.brain2.data.ChunkSource
import app.brain2.data.Brain2Database
import app.brain2.extract.EntityResolver
import app.brain2.graph.ContextGraph
import app.brain2.graph.Ontology
import app.brain2.graph.Relation

/**
 * Graph-grounded context (R26, design.md §7.4, task 42). Before the retrieved notes, the answer prompt gets:
 *  - WHO: typed relationships of the people/places named in the question, each a numbered source with the exact
 *    quote that states it (so the citation verifier works unchanged);
 *  - CONNECTION: for "how is X connected to Y", the shortest typed path, each step citing its relationship source.
 * NOW / CHANGED / WHY sections need supersession (task 40) and decision traces (task 41) and are added with them.
 */
class ContextPacket(private val db: Brain2Database, private val graph: ContextGraph) {
    /** [pathAnswer]: for a connection question, the answer written directly from the cited path (no model needed). */
    data class Packet(val header: String, val citations: List<Citation>, val pathCites: List<Int> = emptyList(), val pathAnswer: String? = null)

    suspend fun build(q: Query, budgetChars: Int): Packet {
        val ids = resolveEntities(db, q).take(3)
        if (ids.isEmpty()) return Packet("", emptyList())
        val out = mutableListOf<Citation>(); var used = 0
        val seen = HashSet<String>()
        val names = HashMap<Long, String>()
        suspend fun nameOf(id: Long) = names.getOrPut(id) { db.memory().entity(id)?.canonicalName ?: "?" }

        /** Adds one relationship as a numbered source; returns its number (or null when over budget / no evidence). */
        suspend fun add(selfId: Long, r: Relation): Int? {
            val quote = r.quote?.takeIf { it.isNotBlank() } ?: return null
            val noteId = r.noteId ?: return null
            val (s, o) = if (r.outgoing) nameOf(selfId) to r.other else r.other to nameOf(selfId)
            val key = "$s|${r.predicate}|${r.qualifier}|$o"
            if (!seen.add(key) || (r.predicate in Ontology.SYMMETRIC && !seen.add("$o|${r.predicate}|${r.qualifier}|$s"))) {
                return out.firstOrNull { it.line.contains(sentence(s, r.predicate, r.qualifier, o)) || it.line.contains(sentence(o, r.predicate, r.qualifier, s)) }?.n
            }
            val n = out.size + 1
            val date = r.validFrom?.toString() ?: db.notes().get(noteId)?.noteDate ?: ""
            val line = "[$n] ($date, relationship) ${sentence(s, r.predicate, r.qualifier, o)} — \"$quote\""
            if (used + line.length > budgetChars) return null
            used += line.length
            val chunk = ChunkSource(-n.toLong(), noteId, quote, date)
            out += Citation(n, RankedResult(SourceRef(SourceRef.Kind.CHUNK, -n.toLong()), noteId, r.validFrom, null, chunk,
                RetrievalTrace(mapOf("graph" to 0), 0, listOf(s, r.predicate, o), 1.0)), line)
            return n
        }

        // WHO: up to 4 relationships per named entity (current ones only).
        for (id in ids) graph.relations(id).filter { it.validTo == null }.take(4).forEach { add(id, it) }

        // CONNECTION: typed shortest path between the first two named entities.
        var header = ""
        val pathCites = mutableListOf<Int>()
        var pathAnswer: String? = null
        if (ids.size >= 2 && CONNECTED.containsMatchIn(q.text.lowercase())) {
            val path = graph.pathBetween(ids[0], ids[1])
            if (path.size > 1) {
                val aliases = db.retrieval().aliases()
                fun idOf(label: String) = aliases.firstOrNull { it.canonicalName == label }?.entityId
                    ?: if (label == "You") aliases.firstOrNull { it.normalizedAlias == "me" }?.entityId else null
                val parts = mutableListOf(path.first().label)
                val said = mutableListOf<String>()
                for (i in 1 until path.size) {
                    val prev = path[i - 1]; val cur = path[i]
                    var cite = ""
                    val pid = idOf(prev.label)
                    if (pid != null && cur.via != null) {
                        graph.relations(pid).firstOrNull { it.other == cur.label && it.predicate == cur.via }?.let { r ->
                            add(pid, r)?.let { n ->
                                cite = "[$n]"; pathCites += n
                                val (s, o) = if (r.outgoing) prev.label to r.other else r.other to prev.label
                                said += sentence(s, r.predicate, r.qualifier, o).replaceFirst(Regex("^You\\b"), "you") + " $cite"
                            }
                        }
                    }
                    if (cite.isEmpty()) said += "${prev.label} and ${cur.label} appear in the same note"
                    parts += "${cur.via?.replace('_', ' ') ?: "mentioned together"}$cite → ${cur.label}"
                }
                header = "CONNECTION (from the user's relationship map): " + parts.joinToString(" — ") + "\n"
                if (pathCites.isNotEmpty()) pathAnswer = "${path.first().label} is connected to ${path.last().label} in ${path.size - 1} " +
                    "step${if (path.size > 2) "s" else ""}: " + said.joinToString("; ") + "."
            } else header = "CONNECTION: no link between ${nameOf(ids[0])} and ${nameOf(ids[1])} in the relationship map.\n"
        }
        return Packet(header, out, pathCites, pathAnswer)
    }

    companion object {
        val CONNECTED = Regex("\\b(connected|connection|know each other|related to|link between|how do i know)\\b")

        /** A relationship as a plain sentence; "You" is the user. */
        fun sentence(s: String, predicate: String, qualifier: String?, o: String): String {
            // Between two other people, say whose it is: from "Sam and [PERSON_5] used to be partners" the answer model
            // told the user Sam was *their* ex. With the user on one side, "You and Priya are friends" is unambiguous.
            val mutual = mapOf("partner_of" to "partner", "ex_partner_of" to "ex-partner", "friend_of" to "friend", "colleague_of" to "colleague")
            if (predicate in mutual && s != "You" && o != "You") return "$s is $o's ${mutual.getValue(predicate)}"
            val raw = when (predicate) {
                "family_of" -> if (qualifier != null) "$s is $o's $qualifier" else "$s is family of $o"
                "partner_of" -> "$s and $o are partners"
                "ex_partner_of" -> "$s and $o used to be partners"
                "friend_of" -> "$s and $o are friends"
                "colleague_of" -> "$s and $o are colleagues"
                "manages" -> "$s manages $o"
                "works_at" -> "$s works at $o"
                "client_of" -> "$s is a client of $o"
                "lives_in" -> "$s lives in $o"
                "owns" -> "$s owns $o"
                "located_in" -> "$s is in $o"
                "part_of" -> "$s is part of $o"
                else -> "$s ${predicate.replace('_', ' ')} $o"
            }
            return raw.replace("You's", "your").replace(Regex("^You is\\b"), "You are").replace(Regex("^You and (.+) are"), "You and $1 are")
        }

        /** Entities named in the question: the parser's list plus any known alias written in it (whole word), in order. */
        suspend fun resolveEntities(db: Brain2Database, q: Query): List<Long> {
            val aliases = db.retrieval().aliases().filter { it.normalizedAlias != "me" }
            val fromParse = q.entities.mapNotNull { n ->
                val nn = EntityResolver.normalize(n)
                aliases.firstOrNull { it.normalizedAlias == nn || EntityResolver.normalize(it.canonicalName) == nn }?.entityId
            }
            val fromText = aliases.filter { it.alias.length >= 3 && Regex("\\b${Regex.escape(it.alias)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(q.text) }
                .sortedBy { q.text.indexOf(it.alias, ignoreCase = true) }.map { it.entityId }
            return (fromText + fromParse).distinct()
        }
    }
}
