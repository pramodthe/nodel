package app.brain2.extract

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import app.brain2.data.Brain2Database
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * One-time (per [VERSION]) cleanup of stored entities with the validator's current checks, without re-running the model:
 * junk entities ([Validator.isJunkEntity]) are deleted (their aliases, fact links and relationships go with them), and a
 * relationship-to-the-writer label that no note supports ([Validator.groundedRole]) is cleared.
 * Returns true when anything changed, so the caller rebuilds the graph.
 */
object EntityMaintenance {
    const val VERSION = "entities.v1"

    suspend fun runIfNeeded(context: Context, db: Brain2Database): Boolean {
        val prefs = context.getSharedPreferences("brain2", Context.MODE_PRIVATE)
        if (prefs.getString("entity_rules", null) == VERSION) return false
        var deleted = 0; var cleared = 0
        val notes = db.retrieval().liveNotes()
        db.withTransaction {
            val g = db.graph()
            for (e in g.allEntities()) {
                val attrs = runCatching { Json.parseToJsonElement(e.attributesJson) as JsonObject }.getOrNull() ?: JsonObject(emptyMap())
                if (attrs["self"]?.jsonPrimitive?.contentOrNull == "true") continue
                if (Validator.isJunkEntity(e.canonicalName)) {
                    g.deleteEntity(e.id); deleted++; continue
                }
                val role = attrs["relationship"]?.jsonPrimitive?.contentOrNull ?: continue
                val names = (db.memory().aliases(e.id) + e.canonicalName).distinct()
                val supported = notes.any { n -> names.any { a -> n.text.contains(a, ignoreCase = true) && Validator.groundedRole(a, role, n.text) != null } }
                if (!supported) {
                    g.updateEntity(e.copy(attributesJson = JsonObject(attrs - "relationship").toString())); cleared++
                }
            }
        }
        prefs.edit().putString("entity_rules", VERSION).apply()
        Log.i("Brain2Graph", "entity maintenance $VERSION: deleted $deleted junk entities, cleared $cleared unsupported relationship labels")
        return deleted + cleared > 0
    }
}
