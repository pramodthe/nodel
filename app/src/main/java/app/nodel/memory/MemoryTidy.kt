package app.nodel.memory

import android.content.Context
import android.util.Log
import app.nodel.AppGraph
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * When the memory tidy runs and what its log says, as pure rules (tested in `TidyRulesTest`).
 *
 * The tidy is Nodel looking after its memory by itself, the persistent agent's "dreaming": once a day, as the user
 * leaves Nodel, with rules and graph queries only. No model: ColorOS freezes Nodel in the background, and Android
 * won't start a model there (`bench/results/night/spike.md`).
 */
object TidyRules {
    /** Memory is copied once a week: the file is large (567 MB for Maya), and one copy is kept. */
    const val BACKUP_DAYS = 7L

    /**
     * A fact memory holds that its own messages don't support by the cue-word rule new facts get ([FactCues]), so
     * Home asks whether it is still true instead of the tidy removing it: on Maya's phone the one such fact ("you use
     * Levetiracetam tablets", from a pharmacy receipt) is true.
     *
     * @property fact As memory lists it, e.g. "user USES Levetiracetam tablets".
     * @property noteId The note it was learned from, if a note (not a chat).
     * @property written That note's day.
     * @property said The start of that note's words, e.g. "BOOTS PHARMACY | North Street…".
     */
    @Serializable data class Doubt(val factId: String, val fact: String, val noteId: Long? = null, val written: String? = null, val said: String = "")

    /**
     * One run of the tidy, as its log keeps it.
     *
     * @property backup Whether memory was copied.
     * @property leftovers The names removed: people, places or things nothing mentions or links to any more.
     * @property doubts How many facts wait for "Still true?" on Home.
     * @property dry A test run that changed nothing (debug `--ez tidy_now true --ez dry_run true`).
     */
    @Serializable data class Run(val day: String, val backup: Boolean, val leftovers: List<String>, val doubts: Int, val dry: Boolean = false,
                                 val copies: List<String> = emptyList())

    /**
     * A document kept twice: the later copy, moved to the trash, and the one kept.
     *
     * @property title The copy's title, e.g. "Lighthouse Home Store receipt".
     * @property added The day the copy was added.
     * @property keptDay The day of the document kept, e.g. "2026-11-14".
     */
    @Serializable data class Copy(val noteId: Long, val title: String, val added: String, val keptId: Long, val keptDay: String)

    /** Fewer letters and digits than this, and two documents aren't taken for one: two blank pages aren't a copy. */
    const val MIN_CHARS = 40

    /**
     * Returns a document's text as the copy check compares it: its letters and digits in order, in lower case, so how
     * a reading caught a mark ("***4417" or "****4417") or broke the lines (a letter's sentence on one line or two)
     * doesn't count; without the line Nodel adds itself ("📷 Receipt from …"), which another reading may word
     * differently.
     */
    fun documentText(text: String): String =
        text.lines().filterNot { it.trimStart().startsWith("📷") || it.trimStart().startsWith("📄") }
            .joinToString("") { l -> l.lowercase().filter { it.isLetterOrDigit() } }

    /**
     * Returns whether two documents are one kept twice: the same words and numbers in the same order. Two tickets for
     * different days, or two versions of a letter, differ in a word or a number, so both are kept.
     */
    fun sameDocument(a: String, b: String): Boolean {
        val ta = documentText(a)
        return ta.length >= MIN_CHARS && ta == documentText(b)
    }

    /**
     * Returns whether the tidy runs now: not yet today, nothing left to learn (it reads what learning wrote) and Live
     * off (Live's speech stutters next to other work).
     *
     * @param last The day it last ran; null if never.
     * @param pending Parts of notes still to learn.
     */
    fun due(last: LocalDate?, today: LocalDate, pending: Int, live: Boolean): Boolean =
        (last == null || last.isBefore(today)) && pending == 0 && !live

    /** Returns whether memory is copied in this run: none yet, or the copy is [BACKUP_DAYS] old or more. */
    fun backupDue(last: LocalDate?, today: LocalDate): Boolean = last == null || !last.plusDays(BACKUP_DAYS).isAfter(today)

    /**
     * Returns one run as the log shows it, e.g. "Thu 11 Dec: memory backed up; 1 leftover name removed (gig); 1 fact to
     * check on Home.", or "…: nothing to tidy." when it did nothing.
     */
    fun line(r: Run): String {
        val day = runCatching { LocalDate.parse(r.day).format(DAY) }.getOrDefault(r.day)
        val parts = listOfNotNull(
            "memory backed up".takeIf { r.backup },
            r.leftovers.takeIf { it.isNotEmpty() }?.let {
                "${it.size} leftover ${if (it.size == 1) "name" else "names"} ${if (r.dry) "to remove" else "removed"} (${it.take(3).joinToString(", ")}" +
                    (if (it.size > 3) " and ${it.size - 3} more" else "") + ")"
            },
            r.copies.takeIf { it.isNotEmpty() }?.let {
                "${it.size} ${if (it.size == 1) "document" else "documents"} kept twice, the ${if (it.size == 1) "copy" else "copies"} " +
                    "${if (r.dry) "to move" else "moved"} to the trash (${it.take(3).joinToString(", ")}" + (if (it.size > 3) " and ${it.size - 3} more" else "") + ")"
            },
            r.doubts.takeIf { it > 0 }?.let { "$it ${if (it == 1) "fact" else "facts"} to check on Home" },
        )
        return "$day${if (r.dry) " (test, nothing changed)" else ""}: " + (if (parts.isEmpty()) "nothing to tidy" else parts.joinToString("; ")) + "."
    }

    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
}

/**
 * The memory tidy ([TidyRules]): once a day, as the user leaves Nodel, it
 * 1. copies memory to `files/backups/` once a week (one copy kept), so a broken or wrongly upgraded file can be put
 *    back;
 * 2. removes leftover names: entities nothing mentions, states a fact about or links to (not even an agent's record),
 *    such as "gig" after the last fact about it went;
 * 3. lists the facts their own messages don't support by today's cue-word rule ([TidyRules.Doubt]), for Home to ask
 *    about, one a day ("Still true: you use Levetiracetam tablets?"); "No" ends the fact as corrected ([correct]);
 * 4. moves a document kept twice ([TidyRules.sameDocument]) to the trash, keeping the one dated earliest: counted
 *    twice, a receipt made Ask's totals false. Home says so once, with "Put back".
 *
 * It never removes a fact by itself: retiring the facts that fail the rule was the plan, but on Maya's phone the one
 * that fails is true. Putting a backup back isn't in the app yet: copy it over `files/memory.rl` with Nodel stopped.
 */
class MemoryTidy(private val g: AppGraph, private val context: Context) {
    private val prefs get() = context.getSharedPreferences("tidy", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    /** Runs the tidy if [TidyRules.due] says so (called as Nodel goes to the background). Returns the run, or null. */
    suspend fun runIfDue(today: LocalDate = LocalDate.now()): TidyRules.Run? {
        val last = prefs.getString("last_day", null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val pending = runCatching { g.sources.pending() }.getOrDefault(-1)
        if (pending < 0 || !TidyRules.due(last, today, pending, app.nodel.live.LiveActivity.on.value)) return null
        return run(today)
    }

    /**
     * Runs the tidy now. With [dryRun] nothing changes: no copy, no name removed, no question queued; the log says what
     * it would do.
     *
     * @return The run, as logged.
     */
    suspend fun run(today: LocalDate = LocalDate.now(), dryRun: Boolean = false): TidyRules.Run {
        val t0 = System.currentTimeMillis()
        val lastBackup = prefs.getString("backup_day", null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val backup = !dryRun && TidyRules.backupDue(lastBackup, today) && backUp(today)
        // Before memory's steps, and outside memory's use: moving a note to the trash makes memory forget it.
        val copies = runCatching { copies(apply = !dryRun) }.onFailure { Log.w(TAG, "tidy: copies not checked", it) }.getOrDefault(emptyList())
        val (leftovers, doubts) = g.memory.use { m -> leftovers(m, apply = !dryRun) to doubts(m) }
        val r = TidyRules.Run(today.toString(), backup, leftovers, doubts.size, dryRun, copies.map { it.title })
        if (!dryRun) prefs.edit().putString("last_day", today.toString()).putString("doubts", json.encodeToString(doubts)).apply()
        if (!dryRun && copies.isNotEmpty()) prefs.edit().putString("copies", json.encodeToString(copies)).putString("copies_day", today.toString()).apply()
        prefs.edit().putString("log", json.encodeToString((listOf(r) + log()).take(LOG_SIZE))).apply()
        Log.i(TAG, "tidy: ${TidyRules.line(r)} (${System.currentTimeMillis() - t0} ms)")
        return r
    }

    /** The last runs, newest first. */
    fun log(): List<TidyRules.Run> = runCatching {
        json.decodeFromString<List<TidyRules.Run>>(prefs.getString("log", null) ?: "[]")
    }.getOrDefault(emptyList())

    /** The facts the last run found doubtful, for Home's "Still true?" (answered ones are hidden there). */
    fun doubts(): List<TidyRules.Doubt> = runCatching {
        json.decodeFromString<List<TidyRules.Doubt>>(prefs.getString("doubts", null) ?: "[]")
    }.getOrDefault(emptyList())

    /** The documents the last run that found any moved to the trash, and that day, for Home's card. */
    fun copies(): Pair<String, List<TidyRules.Copy>>? = runCatching {
        val day = prefs.getString("copies_day", null) ?: return@runCatching null
        day to json.decodeFromString<List<TidyRules.Copy>>(prefs.getString("copies", null) ?: "[]")
    }.getOrNull()

    /** Remembers documents the user put back ([app.nodel.genui.Brief.putBack]): the tidy never takes them for copies again. */
    fun keep(ids: List<Long>) {
        val all = kept() + ids
        prefs.edit().putString("keep", all.joinToString(",")).apply()
    }

    private fun kept(): Set<Long> = prefs.getString("keep", null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toSet()

    /**
     * Ends a fact the user said is not true (Home's "Still true?" answered No): it stays in memory as history, ended
     * now as a correction, as relate-memory ends a fact a message corrects.
     *
     * @return Whether a current fact was ended.
     */
    suspend fun correct(factId: String): Boolean = g.memory.use { m ->
        val n = m.client.db.runRaw("""
            MATCH (f:Fact {id: ${'$'}id, user_id: ${'$'}u}) WHERE f.valid_until IS NULL
            SET f.valid_until = datetime(), f.ended = 'corrected'
            RETURN count(f) AS n
        """.trimIndent(), mapOf("id" to factId, "u" to NodelMemory.USER)).firstOrNull()?.get("n") as? Number
        (n?.toLong() ?: 0L) > 0
    }

    // Copies memory with the file closed (closing writes everything into it): to a part file first, renamed when
    // whole, so a copy cut off by Android is never taken for a backup; then the older copy goes.
    private suspend fun backUp(today: LocalDate): Boolean = runCatching {
        val dir = File(context.filesDir, BACKUPS).apply { mkdirs() }
        val part = File(dir, "memory.rl.part")
        val out = File(dir, "memory-$today.rl")
        val t0 = System.currentTimeMillis()
        val copied = g.memory.withFileClosed { f -> if (f.exists()) { f.copyTo(part, overwrite = true); true } else false }
        if (!copied) return@runCatching false
        check(part.renameTo(out)) { "couldn't name the copy" }
        dir.listFiles()?.filter { it != out }?.forEach { it.delete() }
        prefs.edit().putString("backup_day", today.toString()).apply()
        Log.i(TAG, "tidy: memory copied to ${out.name}, ${out.length() / 1_000_000} MB in ${System.currentTimeMillis() - t0} ms")
        true
    }.getOrElse { Log.w(TAG, "tidy: memory not copied", it); false }

    // Each document whose words and numbers match an earlier one's goes to the trash (memory forgets what only it
    // taught, the agents' graphs no longer read it). The one dated earliest stays: a copy added later carries the day
    // it was added, the original its own day; on the same day, the first kept.
    private suspend fun copies(apply: Boolean): List<TidyRules.Copy> {
        val docs = g.db.notes().documents().sortedWith(compareBy({ it.noteDate }, { it.createdAt }, { it.id }))
        val found = mutableListOf<TidyRules.Copy>()
        val zone = java.time.ZoneId.systemDefault()
        val keep = kept()
        for ((i, n) in docs.withIndex()) {
            if (n.id in keep) continue
            val kept = docs.take(i).firstOrNull { k -> found.none { it.noteId == k.id } && TidyRules.sameDocument(k.text, n.text) } ?: continue
            val title = g.db.docs().get(n.id)?.title?.takeIf { it.isNotBlank() } ?: n.text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(40)
            found += TidyRules.Copy(n.id, title, java.time.Instant.ofEpochMilli(n.createdAt).atZone(zone).toLocalDate().toString(), kept.id, kept.noteDate)
        }
        if (apply) found.forEach { g.notes.trash(it.noteId) }
        return found
    }

    // Entities with no relationship but to the user: nothing mentions them, no fact is about them, no agent's record
    // (Finance, Plans, Actions, check-ins) points to them, and none was merged into them.
    private fun leftovers(m: io.github.pramodthe.relatememory.Memory, apply: Boolean): List<String> {
        val rows = m.client.db.runRaw("""
            MATCH (e:Entity {user_id: ${'$'}u})
            WHERE toLower(e.name) <> 'user' AND NOT EXISTS { MATCH (e)--(x) WHERE NOT x:User }
            RETURN e.id AS id, e.name AS name
        """.trimIndent(), mapOf("u" to NodelMemory.USER))
        if (apply && rows.isNotEmpty())
            m.client.db.runRaw("UNWIND ${'$'}ids AS id MATCH (e:Entity {id: id, user_id: ${'$'}u}) DETACH DELETE e",
                mapOf("ids" to rows.map { it["id"] }, "u" to NodelMemory.USER))
        return rows.mapNotNull { it["name"] as? String }
    }

    // Current facts of the cue-checked types that none of their messages supports ([FactCues.supports], as new facts
    // are checked), each with the note it came from.
    private fun doubts(m: io.github.pramodthe.relatememory.Memory): List<TidyRules.Doubt> {
        val rows = m.client.db.runRaw("""
            MATCH (s:Entity {user_id: ${'$'}u})-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity)
            WHERE f.type IN ${'$'}types AND f.valid_until IS NULL
            MATCH (msg:Message)-[:STATES]->(f)
            OPTIONAL MATCH (c:Source)-[:HAS_MESSAGE]->(msg)
            RETURN f.id AS id, s.name AS s, f.type AS t, o.name AS o,
                   collect(msg.content) AS texts, collect(c.source_id) AS sources, collect(toString(msg.created_at)) AS days
        """.trimIndent(), mapOf("u" to NodelMemory.USER, "types" to FactCues.CUES.keys.toList()))
        return rows.mapNotNull { r ->
            val texts = (r["texts"] as? List<*>).orEmpty().map { it as? String ?: "" }
            val s = r["s"] as? String ?: return@mapNotNull null
            val t = r["t"] as? String ?: return@mapNotNull null
            val o = r["o"] as? String ?: return@mapNotNull null
            if (texts.any { FactCues.supports(it, s, t, o) }) return@mapNotNull null
            val sources = (r["sources"] as? List<*>).orEmpty().map { it as? String }
            val days = (r["days"] as? List<*>).orEmpty().map { it as? String }
            val i = sources.indexOfFirst { it?.startsWith("note-") == true }.takeIf { it >= 0 } ?: 0
            TidyRules.Doubt(r["id"] as? String ?: return@mapNotNull null, "$s $t $o",
                sources.getOrNull(i)?.removePrefix("note-")?.toLongOrNull(), days.getOrNull(i)?.take(10),
                texts.getOrNull(i).orEmpty().replace(Regex("\\s+"), " ").trim().take(120))
        }
    }

    companion object {
        /** The log tag. */
        const val TAG = "NodelTidy"
        /** The folder in `files/` the copy of memory is kept in; Delete everything removes it. */
        const val BACKUPS = "backups"
        private const val LOG_SIZE = 14
    }
}
