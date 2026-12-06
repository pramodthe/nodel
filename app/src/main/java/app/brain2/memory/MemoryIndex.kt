package app.brain2.memory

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

/**
 * One message Brain2 put into memory: which note (or chat turn) it came from, and where its fact extraction stands.
 *
 * Memory's messages have no link back to their source, so this row is that link. It is also the extraction queue:
 * a message is saved (and searchable by meaning) at once, and its facts are extracted later, in the foreground.
 *
 * @property messageId The message's id in the memory file.
 * @property sessionId The memory conversation it is in, e.g. "note-42" or "chat".
 * @property source [NOTE] or [CHAT].
 * @property noteId The Brain2 note it is a piece of; null for a chat turn.
 * @property piece 0 for the first piece of a long note, 1 for the next, …
 * @property textHash A hash of the whole note text, so an unchanged note is not put in twice.
 * @property onDevice True if its facts must be extracted on the phone only (it mentions health).
 * @property state [PENDING], [DONE], [FAILED], or [SAVED] for a message that is kept without extraction.
 * @property model The model that extracted it, e.g. "LFM3-1.7B (NPU)"; null until done.
 */
@Entity(tableName = "MemoryMessage", indices = [Index("note_id"), Index("state")])
data class MemoryMessage(
    @PrimaryKey @ColumnInfo(name = "message_id") val messageId: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    val source: String,
    @ColumnInfo(name = "note_id") val noteId: Long?,
    val piece: Int,
    @ColumnInfo(name = "text_hash") val textHash: String,
    @ColumnInfo(name = "on_device") val onDevice: Boolean,
    val state: String,
    val model: String? = null,
    val attempts: Int = 0,
    @ColumnInfo(name = "next_attempt_at") val nextAttemptAt: Long = 0,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
) {
    companion object {
        const val NOTE = "note"; const val CHAT = "chat"
        const val PENDING = "pending"; const val DONE = "done"; const val FAILED = "failed"; const val SAVED = "saved"
    }
}

/**
 * No longer written: a name found in the user's words, once remembered to hide it from the cloud model. The table
 * stays so the database needs no migration. (Names come back in
 * later prompts as earlier messages and known facts).
 *
 * @property key The name in lower case, e.g. "hotel granvia".
 * @property text The name as written, e.g. "Hotel Granvia".
 * @property type "person", "place", "org" or "name".
 */
@Entity(tableName = "KnownName")
data class KnownName(
    @PrimaryKey val key: String,
    val text: String,
    val type: String,
    @ColumnInfo(name = "first_seen") val firstSeen: Long,
)

@Dao
interface MemoryIndexDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(row: MemoryMessage)
    @Query("SELECT * FROM MemoryMessage WHERE note_id = :noteId ORDER BY piece") suspend fun forNote(noteId: Long): List<MemoryMessage>
    @Query("SELECT * FROM MemoryMessage WHERE message_id IN (:ids)") suspend fun byIds(ids: List<String>): List<MemoryMessage>
    @Query("DELETE FROM MemoryMessage WHERE note_id = :noteId") suspend fun deleteForNote(noteId: Long)
    @Query("DELETE FROM MemoryMessage WHERE message_id = :id") suspend fun delete(id: String)

    /** The next message whose extraction is due at [now] (oldest first), or null. */
    @Query("SELECT * FROM MemoryMessage WHERE state = 'pending' AND next_attempt_at <= :now ORDER BY created_at, piece LIMIT 1")
    suspend fun nextPending(now: Long): MemoryMessage?
    @Query("SELECT MIN(next_attempt_at) FROM MemoryMessage WHERE state = 'pending'") suspend fun earliestPending(): Long?
    @Query("SELECT COUNT(*) FROM MemoryMessage WHERE state = :state") suspend fun count(state: String): Int
    @Query("SELECT * FROM MemoryMessage ORDER BY created_at DESC, piece LIMIT :limit") suspend fun latest(limit: Int): List<MemoryMessage>

    @Query("UPDATE MemoryMessage SET state = 'done', model = :model, last_error = NULL WHERE message_id = :id")
    suspend fun done(id: String, model: String)
    @Query("UPDATE MemoryMessage SET state = :state, attempts = :attempts, next_attempt_at = :nextAt, last_error = :error WHERE message_id = :id")
    suspend fun retry(id: String, state: String, attempts: Int, nextAt: Long, error: String?)

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addNames(names: List<KnownName>)
    @Query("SELECT * FROM KnownName") suspend fun names(): List<KnownName>
    /** The memory conversations of notes organised on the phone only (they mention health), e.g. ["note-12"]. */
    @Query("SELECT DISTINCT session_id FROM MemoryMessage WHERE on_device = 1") suspend fun onDeviceSessions(): List<String>

    @Query("SELECT COUNT(*) FROM MemoryMessage WHERE source = 'note'") suspend fun noteRows(): Int
    @Query("DELETE FROM MemoryMessage") suspend fun clearMessages()
    @Query("DELETE FROM KnownName") suspend fun clearNames()
}

/**
 * Brain2's bookkeeping for the memory file, in its own small database (`memory-index.db`).
 *
 * It is apart from brain2.db on purpose: brain2.db's version stays as it is, so a build without memory still opens the
 * same data.
 */
@Database(entities = [MemoryMessage::class, KnownName::class], version = 1, exportSchema = false)
abstract class MemoryIndexDatabase : RoomDatabase() {
    abstract fun index(): MemoryIndexDao

    companion object {
        fun create(context: Context): MemoryIndexDatabase =
            Room.databaseBuilder(context, MemoryIndexDatabase::class.java, "memory-index.db").build()
    }
}
