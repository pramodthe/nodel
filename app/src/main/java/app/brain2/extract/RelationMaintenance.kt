package app.brain2.extract

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import app.brain2.data.EntityAlias
import app.brain2.data.GraphEntity
import app.brain2.data.Brain2Database
import app.brain2.data.Relation

/**
 * One-time (per [RelationRules.VERSION]) maintenance over stored relationships, so improved checks apply to existing
 * memories without re-running the on-device model: drop model relationships the evidence check rejects, add rule-based ones
 * from the note text. Returns the ids of notes whose relationships changed (to resync the graph).
 */
object RelationMaintenance {
    suspend fun runIfNeeded(context: Context, db: Brain2Database): Set<Long> {
        val prefs = context.getSharedPreferences("brain2", Context.MODE_PRIVATE)
        if (prefs.getString("relation_rules", null) == RelationRules.VERSION) return emptySet()
        val changed = HashSet<Long>()
        var removed = 0; var added = 0
        db.withTransaction {
            val g = db.graph()
            val entities = HashMap<Long, GraphEntity?>()
            suspend fun ent(id: Long) = entities.getOrPut(id) { db.memory().entity(id) }
            suspend fun nameOf(id: Long) = ent(id)?.let { if (it.attributesJson.contains("\"self\":true")) Validator.ME else it.canonicalName } ?: "?"
            suspend fun typeOf(id: Long) = ent(id)?.type ?: "unknown"
            for (r in g.allRelations().filter { it.source == "model" }) {
                if (!RelationRules.supported(r.predicate, r.quote, nameOf(r.subjectId), typeOf(r.subjectId), nameOf(r.objectId), typeOf(r.objectId))) {
                    g.deleteRelation(r.id); removed++; changed += r.noteId
                }
            }
            // Rule-based relationships from each note's text.
            val aliases = db.retrieval().aliases()
            fun idFor(name: String): Long? {
                fun find(n: String) = aliases.firstOrNull { it.normalizedAlias == n || it.normalizedAlias == "rel:$n" || EntityResolver.normalize(it.canonicalName) == n }?.entityId
                val n = EntityResolver.normalize(name)
                // "Aunt Carol" from a rule is stored as "carol" when the notes call her that.
                return find(n) ?: find(n.replace(Regex("^(?:aunt|auntie|uncle) "), ""))
            }
            var selfId = g.selfEntity()?.id
            suspend fun self(date: String): Long = selfId ?: g.insertEntity(GraphEntity(type = "person", canonicalName = "You",
                attributesJson = """{"self":true}""", firstSeen = date, lastSeen = date, userConfirmed = true))
                .also { g.insertAlias(EntityAlias(entityId = it, alias = "me", normalizedAlias = "me")); selfId = it }
            for (note in db.retrieval().liveNotes()) {
                val people = aliases.filter { it.type == "person" && note.text.contains(it.alias, ignoreCase = true) }.map { it.alias }
                val existing = g.relationsForNote(note.id)
                for (r in RelationRules.extract(note.text, people)) {
                    val sid = if (r.subject == Validator.ME) self(note.noteDate) else idFor(r.subject) ?: continue
                    val oid = if (r.obj == Validator.ME) self(note.noteDate) else idFor(r.obj) ?: continue
                    if (sid == oid || existing.any { it.subjectId == sid && it.predicate == r.predicate && it.objectId == oid }) continue
                    g.insertRelation(Relation(subjectId = sid, predicate = r.predicate, qualifier = r.qualifier, objectId = oid, noteId = note.id,
                        quote = r.quote, start = r.start, end = r.end, validFrom = note.noteDate, confidence = "high", source = "rule",
                        createdAt = System.currentTimeMillis()))
                    added++; changed += note.id
                }
            }
        }
        prefs.edit().putString("relation_rules", RelationRules.VERSION).apply()
        Log.i("Brain2Graph", "relation maintenance ${RelationRules.VERSION}: removed $removed unsupported, added $added rule relations")
        return changed
    }
}
