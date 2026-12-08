package app.nodel.memory

import android.content.Context
import android.util.Log
import io.github.pramodthe.relatememory.Memory

/**
 * The user's own name, so the people memory learns under it are the user.
 *
 * A diary rarely says its writer's name, but the documents in it do: a policy, a lab report and a letter addressed to
 * "Ms Maya Hart" made memory learn a person of that name, apart from the user, with 36 facts that were the user's own
 * (where she lives, her policy, her bank). Once the user gives their name (You → Your name), every person memory knows
 * by that name, with or without a title ("Ms", "Dr") or an initial, is folded into the user: their facts, mentions and
 * names move to the user, and the name becomes one of the user's aliases, so later documents resolve to the user too.
 *
 * The fold is relate-memory's own merge, keeping the user. relate-memory's "same person" answer can't be used: it keeps
 * a real name over a role word, and the user's entity is named "user", so it would have folded the user away.
 *
 * Limits: only whole names fold ("Maya Hart" is "Ms Maya Hart", "M. Hart" isn't); a friend with exactly the user's
 * name would be folded too. A fold can't be undone from the app (the folded name stays, pointing at the user).
 */
object YourName {
    private const val TAG = "NodelMemory"
    private val TITLES = setOf("mr", "mrs", "ms", "miss", "mx", "dr", "prof", "sir", "dame")

    /** The name's words to compare, without titles, initials and punctuation: "Ms Maya A. Hart" → [maya, hart]. */
    internal fun words(name: String): Set<String> = name.lowercase().replace(Regex("[^\\p{L}\\s'-]"), " ")
        .split(Regex("\\s+")).map { it.trim('\'', '-') }.filter { it.length > 1 && it !in TITLES }.toSet()

    /** True when [name], a person memory knows, is the user called [yours], e.g. "Ms Maya Hart" for "Maya Hart". */
    fun isYou(name: String, yours: String): Boolean = words(yours).let { y -> y.isNotEmpty() && words(name) == y }

    // relate-memory's merge (kept internal to the library): moves mentions, facts and names of old_id to keep_id and
    // leaves old_id MERGED_INTO keep_id. Read once; Nodel's release builds aren't minified, so the name is stable.
    internal val MERGE: String by lazy {
        val c = Class.forName("io.github.pramodthe.relatememory.generated.ResolutionCypher")
        c.getMethod("getMERGE_ENTITIES").invoke(c.getField("INSTANCE").get(null)) as String
    }

    /**
     * Folds every person memory knows by the user's name into the user.
     *
     * @param yours The user's name, e.g. "Maya Hart"; nothing is done when it is blank.
     * @return The names folded, e.g. ["Ms Maya Hart"]. Empty when none matched or memory has no user yet.
     */
    fun fold(m: Memory, yours: String?): List<String> {
        if (yours.isNullOrBlank()) return emptyList()
        val db = m.client.db
        val rows = db.runRaw("""
            MATCH (e:Entity {user_id: ${'$'}u, type: 'PERSON'}) WHERE NOT (e)-[:MERGED_INTO]->()
            RETURN e.id AS id, e.name AS name
        """.trimIndent(), mapOf("u" to NodelMemory.USER))
        val me = rows.firstOrNull { it["name"] == USER_ENTITY }?.get("id") as? String ?: return emptyList()
        val folded = rows.filter { it["id"] != me && isYou(it["name"] as? String ?: "", yours) }
        for (r in folded) db.runRaw(MERGE, mapOf("keep_id" to me, "old_id" to r["id"]))
        return folded.mapNotNull { it["name"] as? String }.also { if (it.isNotEmpty()) Log.i(TAG, "your name: folded $it into you") }
    }

    /** [fold] with the name saved in the settings, for after memory learns something. */
    suspend fun foldSaved(context: Context, memory: NodelMemory): List<String> {
        val yours = MemoryPrefs.yourName(context) ?: return emptyList()
        return runCatching { memory.use { fold(it, yours) } }.onFailure { Log.w(TAG, "couldn't fold your name", it) }.getOrDefault(emptyList())
    }

    /** relate-memory's name for the user's own entity. */
    private const val USER_ENTITY = "user"
}
