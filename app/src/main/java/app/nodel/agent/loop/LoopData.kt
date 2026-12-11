package app.nodel.agent.loop

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert

/**
 * Something that happened, waiting for the loop's one worker.
 *
 * Every source (a timer, a notification button, the app starting, a note finishing) only writes one of these and
 * returns. The same `(source, sourceId)` written twice is kept once, so an event delivered twice is applied once.
 *
 * @property source Where it came from, e.g. "timer", "tap", "app", "note".
 * @property sourceId That source's own id for it, e.g. "appointment:158:2026-12-04T09:15@1796310000000".
 * @property kind What the worker does with it: [Loop.PLAN], [Loop.FIRE] or [Loop.REPLY].
 * @property payload The kind's argument, e.g. a timer's key, or "12|later" for a reply.
 * @property needs [Loop.RULES], or [Loop.PHONE_MODEL] for work that waits until Nodel is on screen.
 * @property status "pending", "running", "done" or "failed".
 * @property leaseUntil While running: when the worker's claim runs out, so a crash doesn't strand the event.
 * @property nextAt Not before this time (epoch ms): a retry's backoff.
 */
@Entity(tableName = "InboxEvent", indices = [Index(value = ["source", "source_id"], unique = true), Index("status")])
data class InboxEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: String,
    @ColumnInfo(name = "source_id") val sourceId: String,
    val kind: String,
    val payload: String = "",
    val needs: String = Loop.RULES,
    val status: String = "pending",
    val attempts: Int = 0,
    @ColumnInfo(name = "lease_until") val leaseUntil: Long = 0,
    @ColumnInfo(name = "next_at") val nextAt: Long = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "done_at") val doneAt: Long? = null,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
)

/**
 * A wake-up: a follow-up a job set ("the evening before the blood test"), or a repeating schedule (the check-in).
 *
 * A due timer only writes an inbox event; it never runs a job itself.
 *
 * @property key Unique, e.g. "appointment:158:2026-12-04T09:15" or "checkin".
 * @property kind [Loop.FOLLOW_UP] or [Loop.SCHEDULE].
 * @property job The inbox event kind it writes, e.g. [Loop.FIRE].
 * @property at When it is due (epoch ms).
 * @property everyMs For a schedule: how often it repeats; null for a follow-up.
 * @property label What it's for, for the "What check-ins did" list, e.g. "Blood test, Fri 4 Dec".
 */
@Entity(tableName = "LoopTimer")
data class LoopTimer(
    @PrimaryKey val key: String,
    val kind: String,
    val job: String,
    val at: Long,
    @ColumnInfo(name = "every_ms") val everyMs: Long? = null,
    val active: Boolean = true,
    @ColumnInfo(name = "fired_at") val firedAt: Long? = null,
    val label: String = "",
)

/**
 * A message a run wants to show, waiting for the dispatcher's quiet hours, budget and merging.
 *
 * @property key The follow-up it came from; unique, so the same nudge is never queued twice.
 * @property level [Loop.INFORM], or [Loop.ALERT] (skips the budget and quiet hours).
 * @property actLabel The button that opens the preview in Ask, e.g. "Add to calendar"; null for none.
 * @property act What that preview is, in Home's suggestion format: "calendar:<at>|<title>" or "remind:<at>".
 * @property why One sentence on why Nodel sent it, shown under the message.
 * @property state "queued", "sent" or "dropped" (its item was done or gone before it was shown, R38.6).
 * @property notification The notification it was posted in; several messages can share one.
 * @property outcome What the user did: [Loop.ACTED], [Loop.LATER] or [Loop.IGNORED]; null until then.
 * @property token A random value the notification carries; opening the message from an intent requires it.
 * @property detail For a look-ahead: the grounded answer as JSON (text, sources, Google's Search suggestions), shown in
 *   Ask when the user taps it; the notification never shows it (Google requires its sources and suggestions with it).
 * @property itemAt When its item happens (epoch ms), for messages whose wording isn't worked out again before posting
 *   (Think ahead's questions): such a message is dropped once its item has passed. Null for the others.
 */
@Entity(tableName = "OutboxMessage", indices = [Index(value = ["key"], unique = true), Index("state")])
data class OutboxMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    val job: String,
    val level: String = Loop.INFORM,
    val title: String,
    val text: String,
    @ColumnInfo(name = "act_label") val actLabel: String? = null,
    val act: String? = null,
    @ColumnInfo(name = "act_title") val actTitle: String? = null,
    val why: String,
    val state: String = "queued",
    @ColumnInfo(name = "not_before") val notBefore: Long = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "sent_at") val sentAt: Long? = null,
    val notification: Int? = null,
    val outcome: String? = null,
    @ColumnInfo(name = "outcome_at") val outcomeAt: Long? = null,
    val token: String = java.util.UUID.randomUUID().toString(),
    @ColumnInfo(name = "item_at") val itemAt: Long? = null,
    val detail: String? = null,
)

/**
 * An item Think ahead (removed when Nodel moved to the phone only) thought about. No longer written; the table stays so
 * the database needs no migration.
 *
 * @property key The item's key, e.g. "todo:31:2026-12-04T09:15".
 * @property said Whether the model found something worth asking.
 * @property model The model that thought.
 */
@Entity(tableName = "Thought")
data class Thought(
    @PrimaryKey val key: String,
    val at: Long,
    val said: Boolean,
    val model: String,
    val question: String? = null,
)

/**
 * One run of the loop, for the "What check-ins did" list.
 *
 * @property woke What woke it, e.g. "timer", "tap", "app".
 * @property job The event kind it handled.
 * @property model What it thought with; "rules" in this version.
 * @property result In words, e.g. "Queued: Blood test tomorrow, 9:15 am".
 */
@Entity(tableName = "LoopRun", indices = [Index("at")])
data class LoopRun(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val woke: String,
    val job: String,
    val model: String = "rules",
    val result: String,
    val ms: Long,
)

/** Reads and writes the loop's tables. Every query is small: the loop holds days of events, not years. */
@Dao
interface LoopDao {
    /** Adds an event; returns -1 (and changes nothing) if the same source and source id is already there. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun offer(e: InboxEvent): Long

    /** Events that can run now: waiting and past their backoff, or running with a claim that ran out. Oldest first. */
    @Query("SELECT * FROM InboxEvent WHERE (status = 'pending' AND next_at <= :now) OR (status = 'running' AND lease_until < :now) ORDER BY created_at, id")
    suspend fun runnable(now: Long): List<InboxEvent>

    /** Claims an event until [lease]; returns 0 if another run claimed it first. */
    @Query("UPDATE InboxEvent SET status = 'running', lease_until = :lease, attempts = attempts + 1 WHERE id = :id AND (status = 'pending' OR (status = 'running' AND lease_until < :now))")
    suspend fun claim(id: Long, now: Long, lease: Long): Int

    @Query("UPDATE InboxEvent SET status = :status, done_at = :at, last_error = :error WHERE id = :id")
    suspend fun finish(id: Long, status: String, at: Long, error: String? = null)

    @Query("UPDATE InboxEvent SET status = 'pending', next_at = :at, last_error = :error WHERE id = :id")
    suspend fun retry(id: Long, at: Long, error: String?)

    @Query("SELECT COUNT(*) FROM InboxEvent WHERE status IN ('pending', 'running')") suspend fun waiting(): Int

    /** When the next retry waiting for its backoff may run (epoch ms); null if none waits. */
    @Query("SELECT MIN(next_at) FROM InboxEvent WHERE status = 'pending' AND next_at > :now") suspend fun nextRetryAt(now: Long): Long?

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addTimer(t: LoopTimer): Long
    @Upsert suspend fun putTimer(t: LoopTimer)
    /** Moves a follow-up that hasn't fired to [at] (the hour questions are asked changed). Returns 0 if nothing moved. */
    @Query("UPDATE LoopTimer SET at = :at WHERE `key` = :key AND active = 1 AND fired_at IS NULL AND at != :at")
    suspend fun moveUnfired(key: String, at: Long): Int
    @Query("SELECT * FROM LoopTimer WHERE active = 1 ORDER BY at LIMIT 1") suspend fun nextTimer(): LoopTimer?
    @Query("SELECT * FROM LoopTimer WHERE active = 1 AND at <= :now ORDER BY at") suspend fun dueTimers(now: Long): List<LoopTimer>
    @Query("SELECT * FROM LoopTimer WHERE active = 1 ORDER BY at") suspend fun timers(): List<LoopTimer>
    /** Removes follow-ups whose item is gone, if they never fired; one restored later (from the trash) is set again. */
    @Query("DELETE FROM LoopTimer WHERE `key` IN (:keys) AND fired_at IS NULL") suspend fun deleteUnfired(keys: List<String>)
    /** Removes every timer (check-ins turned off); turning them on again plans afresh. */
    @Query("DELETE FROM LoopTimer") suspend fun deleteTimers()
    /** Removes one timer, e.g. the evening look-ahead when Think ahead is turned off. */
    @Query("DELETE FROM LoopTimer WHERE `key` = :key") suspend fun deleteTimers(key: String)
    @Query("UPDATE LoopTimer SET at = :at WHERE active = 1 AND kind = 'follow_up'") suspend fun followUpsDueAt(at: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun queue(m: OutboxMessage): Long
    @Query("SELECT * FROM OutboxMessage WHERE state = 'queued' ORDER BY created_at, id") suspend fun queued(): List<OutboxMessage>
    @Query("SELECT * FROM OutboxMessage WHERE id = :id") suspend fun message(id: Long): OutboxMessage?
    /** The question about the outcome [key] sent most recently and not answered yet; null if none is waiting. */
    @Query("SELECT * FROM OutboxMessage WHERE `key` LIKE 'outcome:' || :key || '#%' AND state = 'sent' AND outcome IS NULL ORDER BY sent_at DESC LIMIT 1")
    suspend fun sentQuestion(key: String): OutboxMessage?

    /** The message sent most recently that has no answer yet (for tests). */
    @Query("SELECT * FROM OutboxMessage WHERE state = 'sent' AND outcome IS NULL ORDER BY sent_at DESC, id DESC LIMIT 1")
    suspend fun newestUnanswered(): OutboxMessage?
    @Query("UPDATE OutboxMessage SET state = 'sent', sent_at = :at, notification = :notification WHERE id IN (:ids)")
    suspend fun sent(ids: List<Long>, at: Long, notification: Int)
    /** Removes the queued messages of [jobs], e.g. Think ahead's when it is turned off. */
    @Query("DELETE FROM OutboxMessage WHERE state = 'queued' AND job IN (:jobs)") suspend fun deleteQueuedJobs(jobs: List<String>)
    /** Forgets a look-ahead's grounded answer once it has been shown. */
    @Query("UPDATE OutboxMessage SET detail = NULL WHERE id = :id") suspend fun clearDetail(id: Long)
    /** Forgets grounded answers whose plan has passed. */
    @Query("UPDATE OutboxMessage SET detail = NULL WHERE detail IS NOT NULL AND item_at IS NOT NULL AND item_at < :now")
    suspend fun clearPastDetails(now: Long)
    /** Removes queued messages whose item is gone, so the item can be nudged again if it comes back. */
    @Query("DELETE FROM OutboxMessage WHERE id IN (:ids) AND state = 'queued'") suspend fun deleteQueued(ids: List<Long>)
    /** Saves a queued message's wording, worked out again just before it is posted. */
    @androidx.room.Update suspend fun update(m: OutboxMessage)
    /** The notifications the loop posted (to remove them on "Delete everything"). */
    @Query("SELECT DISTINCT notification FROM OutboxMessage WHERE state = 'sent' AND notification IS NOT NULL") suspend fun postedNotifications(): List<Int>
    @Query("UPDATE OutboxMessage SET not_before = :at WHERE id IN (:ids)") suspend fun deferTo(ids: List<Long>, at: Long)
    /** Records what the user did; only the first answer counts. Returns 0 if it already had one. */
    @Query("UPDATE OutboxMessage SET outcome = :outcome, outcome_at = :at WHERE id = :id AND outcome IS NULL")
    suspend fun outcome(id: Long, outcome: String, at: Long): Int
    /** How many notifications the loop posted since [since] (merged messages count once). */
    // Place reminders don't count: they come only where the user is, once a day per place (Pacing.decide).
    @Query("SELECT COUNT(DISTINCT notification) FROM OutboxMessage WHERE state = 'sent' AND sent_at >= :since AND job != 'place'")
    suspend fun notificationsSince(since: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun thought(t: Thought)
    @Query("SELECT `key` FROM Thought") suspend fun thoughtKeys(): List<String>
    /** Titles of the reminders Think ahead offered (lower case), so it never thinks about its own suggestions. */
    @Query("SELECT lower(act_title) FROM OutboxMessage WHERE job = 'think' AND act_title IS NOT NULL") suspend fun thinkTitles(): List<String>

    /** A message sent, with what the user did with it (times in epoch ms). */
    data class SentRow(val job: String, val sentAt: Long, val outcome: String?, val outcomeAt: Long?)
    /** The messages sent since [since] (epoch ms), for what check-ins learn from the answers ([LoopLearning]). */
    @Query("SELECT job, sent_at AS sentAt, outcome, outcome_at AS outcomeAt FROM OutboxMessage WHERE state = 'sent' AND sent_at >= :since")
    suspend fun sentSince(since: Long): List<SentRow>

    /** A question asked before, with what happened to it. */
    data class Asked(val title: String, val state: String, val outcome: String?)
    /** The questions of [job] asked or waiting since [since] (epoch ms), with their state, newest first. */
    @Query("SELECT title, state, outcome FROM OutboxMessage WHERE job = :job AND created_at >= :since ORDER BY created_at DESC LIMIT 5")
    suspend fun recentAsked(job: String, since: Long): List<Asked>
    /** The titles of [job]'s messages asked or waiting since [since] (epoch ms), newest first. */
    @Query("SELECT title FROM OutboxMessage WHERE job = :job AND created_at >= :since ORDER BY created_at DESC")
    suspend fun recentQuestions(job: String, since: Long): List<String>
    /** How many thoughts there were since [since] (epoch ms) whose key starts with [prefix], e.g. "connect:". */
    @Query("SELECT COUNT(*) FROM Thought WHERE `key` LIKE :prefix || '%' AND at >= :since") suspend fun thoughtsSince(prefix: String, since: Long): Int

    @Insert suspend fun log(r: LoopRun)
    @Query("SELECT * FROM LoopRun ORDER BY at DESC, id DESC LIMIT :n") suspend fun runs(n: Int): List<LoopRun>
    @Query("DELETE FROM LoopRun WHERE at < :before") suspend fun pruneRuns(before: Long)
    @Query("DELETE FROM InboxEvent WHERE status IN ('done', 'failed') AND done_at < :before") suspend fun pruneEvents(before: Long)
}

/**
 * The loop's own database, "loop.db", apart from nodel.db: adding the loop never migrates the notes database.
 *
 * Timers and events are rebuilt from Nodel's records by the next plan, so a schema change starts it empty. What can't
 * be rebuilt is the record of what was already said: after such a change, a nudge already shown whose item is still
 * ahead can be shown once more.
 */
@Database(entities = [InboxEvent::class, LoopTimer::class, OutboxMessage::class, LoopRun::class, Thought::class], version = 2, exportSchema = true)
abstract class LoopDatabase : RoomDatabase() {
    abstract fun loop(): LoopDao

    companion object {
        /** Opens loop.db; a newer schema starts it empty (its contents are derived, see the class note). */
        fun create(context: Context): LoopDatabase =
            Room.databaseBuilder(context, LoopDatabase::class.java, "loop.db").fallbackToDestructiveMigration(dropAllTables = true).build()
    }
}
