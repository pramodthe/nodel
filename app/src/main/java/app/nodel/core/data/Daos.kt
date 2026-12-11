package app.nodel.core.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class NoteRow(
    val id: Long,
    @ColumnInfo(name = "note_date") val noteDate: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val kind: String,
    val text: String,
    val mood: String?,
    val status: String,
    @ColumnInfo(name = "source_app") val sourceApp: String?,
    @ColumnInfo(name = "media_path") val mediaPath: String? = null,
)

@Dao
interface NoteDao {
    @Insert suspend fun insert(note: Note): Long
    @Update suspend fun update(note: Note)

    @Query("SELECT * FROM Note WHERE id = :id") suspend fun get(id: Long): Note?
    @Query("SELECT * FROM Note WHERE id = :id") fun observe(id: Long): Flow<Note?>

    @Query("UPDATE Note SET status = :status WHERE id = :id") suspend fun setStatus(id: Long, status: String)
    @Query("SELECT * FROM Note WHERE status = :status") suspend fun withStatus(status: String): List<Note>
    /** What the user wrote, said or shared (not documents or photos), not in the trash, oldest first by their own day. */
    @Query("SELECT * FROM Note WHERE trashed_at IS NULL AND kind IN ('text', 'voice', 'shared') AND id NOT IN (SELECT note_id FROM NoteDoc) ORDER BY note_date, id")
    suspend fun written(): List<Note>

    /** Documents and photos read as documents, not in the trash, the first kept first (as memory's sources count them). */
    @Query("SELECT * FROM Note WHERE trashed_at IS NULL AND (kind = 'document' OR id IN (SELECT note_id FROM NoteDoc)) ORDER BY created_at, id")
    suspend fun documents(): List<Note>
    @Query("UPDATE Note SET text = :text WHERE id = :id") suspend fun setText(id: Long, text: String)
    @Query("UPDATE Note SET note_date = :date WHERE id = :id") suspend fun setDate(id: Long, date: String)

    @Query(
        """
        SELECT n.id, n.note_date, n.created_at, n.kind, n.text, n.mood, n.status, n.source_app, n.media_path
        FROM Note n WHERE n.trashed_at IS NULL
        ORDER BY n.note_date DESC, n.created_at DESC
        """
    )
    fun timeline(): Flow<List<NoteRow>>

    /** Full-text search over notes (the lexical retrieval signal). */
    @Query(
        """
        SELECT Note.* FROM Note JOIN NoteFts ON Note.rowid = NoteFts.rowid
        WHERE NoteFts MATCH :query AND Note.trashed_at IS NULL
        """
    )
    suspend fun search(query: String): List<Note>

    @Query("SELECT Note.* FROM Note JOIN NoteFts ON Note.rowid = NoteFts.rowid WHERE NoteFts MATCH :match")
    suspend fun searchIncludingTrash(match: String): List<Note>

    @Query("UPDATE Note SET trashed_at = :at WHERE id = :id") suspend fun trash(id: Long, at: Long)
    @Query("DELETE FROM Note WHERE id = :id") suspend fun deleteHard(id: Long)
    @Query("SELECT COUNT(*) FROM Note") suspend fun count(): Int
    /** Notes written since [since] (not documents, not in the trash), newest first, at most [n]. */
    @Query("SELECT * FROM Note WHERE created_at >= :since AND trashed_at IS NULL AND kind != 'document' ORDER BY created_at DESC LIMIT :n")
    suspend fun writtenSince(since: Long, n: Int): List<Note>
    @Query("SELECT id FROM Note WHERE text = :text LIMIT 1") suspend fun idWithText(text: String): Long?
    /** Notes dated from [from] to [to] (ISO days, both included), not in the trash, oldest first. */
    @Query("SELECT * FROM Note WHERE note_date >= :from AND note_date <= :to AND trashed_at IS NULL ORDER BY note_date, id")
    suspend fun between(from: String, to: String): List<Note>
}

@Dao
interface ChunkDao {
    @Insert suspend fun insertAll(chunks: List<Chunk>): List<Long>
    @Query("DELETE FROM Chunk WHERE note_id = :noteId") suspend fun deleteForNote(noteId: Long)
    @Query("SELECT * FROM Chunk WHERE note_id = :noteId ORDER BY idx") suspend fun forNote(noteId: Long): List<Chunk>
}

@Dao
interface EmbeddingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: Embedding): Long
    @Query("SELECT * FROM Embedding WHERE model_id = :modelId") suspend fun all(modelId: String): List<Embedding>
    @Query("SELECT COUNT(*) FROM Embedding") suspend fun count(): Int
    /** Removes the vectors of note pieces that no longer exist (their note was deleted). */
    @Query("DELETE FROM Embedding WHERE owner_kind = 'chunk' AND owner_id NOT IN (SELECT id FROM Chunk)") suspend fun deleteOrphans(): Int
}

@Dao
interface JobDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(job: Job): Long
    @Query("SELECT * FROM Job WHERE id = :id") suspend fun get(id: Long): Job?

    @Query(
        """
        SELECT * FROM Job WHERE kind IN (:kinds) AND state = 'pending' AND next_attempt_at <= :now
        ORDER BY id LIMIT 1
        """
    )
    suspend fun nextRunnable(kinds: List<String>, now: Long): Job?

    @Query("SELECT MIN(next_attempt_at) FROM Job WHERE kind IN (:kinds) AND state = 'pending'")
    suspend fun earliestPending(kinds: List<String>): Long?

    @Query("UPDATE Job SET state = 'running', attempts = attempts + 1, updated_at = :now WHERE id = :id AND state = 'pending'")
    suspend fun claim(id: Long, now: Long): Int

    @Query("UPDATE Job SET state = :state, last_error = :error, next_attempt_at = :nextAt, updated_at = :now WHERE id = :id")
    suspend fun finish(id: Long, state: String, error: String?, nextAt: Long, now: Long)

    /** Puts a claimed job back, untried: its claim's attempt is taken back and it may run again at once. */
    @Query("UPDATE Job SET state = 'pending', attempts = MAX(attempts - 1, 0), last_error = :error, next_attempt_at = 0, updated_at = :now WHERE id = :id")
    suspend fun release(id: Long, error: String?, now: Long)

    /** Process-death recovery: anything left running is retried. */
    @Query("UPDATE Job SET state = 'pending' WHERE state = 'running'") suspend fun resetRunning(): Int

    @Query("SELECT COUNT(*) FROM Job WHERE state IN ('pending','running')") fun observeOutstanding(): Flow<Int>
    @Query("SELECT COUNT(*) FROM Job WHERE state IN ('pending','running') AND kind IN (:kinds)")
    suspend fun outstanding(kinds: List<String>): Int
    @Query("SELECT * FROM Job WHERE note_id = :noteId ORDER BY id") suspend fun forNote(noteId: Long): List<Job>
    @Query("UPDATE Job SET state = 'pending', next_attempt_at = 0, attempts = 0 WHERE note_id = :noteId AND state = 'failed'")
    suspend fun retryFailed(noteId: Long)
}

data class ChunkSource(
    val id: Long,
    @ColumnInfo(name = "note_id") val noteId: Long,
    val text: String,
    @ColumnInfo(name = "note_date") val noteDate: String,
)

@Dao
interface RetrievalDao {
    @Query(
        """
        SELECT c.id, c.note_id, c.text, n.note_date FROM Chunk c JOIN Note n ON n.id = c.note_id
        WHERE c.id IN (:ids) AND n.trashed_at IS NULL
        """
    )
    suspend fun chunks(ids: List<Long>): List<ChunkSource>

    @Query(
        """
        SELECT c.id, c.note_id, c.text, n.note_date FROM Chunk c JOIN Note n ON n.id = c.note_id
        WHERE c.note_id IN (:noteIds) AND n.trashed_at IS NULL
        """
    )
    suspend fun chunksForNotes(noteIds: List<Long>): List<ChunkSource>

    /** Candidate notes for the lexical signal (FTS4 MATCH; query built by FtsSearch). */
    @Query("SELECT Note.id FROM Note JOIN NoteFts ON Note.rowid = NoteFts.rowid WHERE NoteFts MATCH :match AND Note.trashed_at IS NULL")
    suspend fun ftsNoteIds(match: String): List<Long>

    @Query("SELECT COUNT(*) FROM Embedding WHERE model_id = :modelId") suspend fun embeddingCount(modelId: String): Int
    @Query("SELECT COUNT(*) FROM Embedding WHERE model_id != :modelId") suspend fun staleEmbeddingCount(modelId: String): Int
    @Query("SELECT * FROM Note WHERE trashed_at IS NULL AND text != ''") suspend fun liveNotes(): List<Note>

    @Query("SELECT * FROM Note WHERE trashed_at IS NULL AND text != '' AND id NOT IN (SELECT note_id FROM Chunk)")
    suspend fun notesWithoutChunks(): List<Note>
}

@Dao
interface LedgerDao {
    @Insert suspend fun insert(item: LedgerItem): Long
    @Query("UPDATE LedgerItem SET status = :status, payload_text = :payload, response_bytes = :responseBytes, model = :model WHERE id = :id")
    suspend fun finalize(id: Long, status: String, payload: String, responseBytes: Int, model: String)
    /** No answer came back: keep the request exactly as it was written before sending, so the log can show it. */
    @Query("UPDATE LedgerItem SET status = 'failed', response_bytes = 0, model = :model WHERE id = :id")
    suspend fun fail(id: Long, model: String)
    @Query("SELECT * FROM LedgerItem ORDER BY at DESC") fun observe(): Flow<List<LedgerItem>>
    @Query("SELECT COUNT(*) FROM LedgerItem WHERE status = 'sent'") fun observeSentCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM Job WHERE kind = 'extract' AND state = 'done'") fun observeOnDeviceExtractions(): Flow<Int>
}

@Dao
interface ActionDao {
    @Insert suspend fun insert(a: ActionItem): Long
    @Update suspend fun update(a: ActionItem)
    @Query("SELECT * FROM `Action` WHERE id = :id") suspend fun get(id: Long): ActionItem?
    @Query("SELECT * FROM `Action`") suspend fun all(): List<ActionItem>
    @Query("DELETE FROM `Action` WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT * FROM `Action` WHERE status = 'open' ORDER BY due_at IS NULL, due_at, created_at DESC") suspend fun open(): List<ActionItem>
    /** Ticks a to-do off ([done]) or opens it again, keeping when it was ticked. The app ticks through its reminders, which also stop. */
    @Query("UPDATE `Action` SET status = CASE WHEN :done THEN 'done' ELSE 'open' END, done_at = CASE WHEN :done THEN :at ELSE NULL END WHERE id = :id")
    suspend fun setDone(id: Long, done: Boolean, at: Long)
    /** The to-dos ticked off, with when (those ticked before this was kept have no time and aren't listed). */
    @Query("SELECT * FROM `Action` WHERE status = 'done' AND done_at IS NOT NULL") suspend fun ticked(): List<ActionItem>
    @Query("SELECT * FROM `Action` ORDER BY status = 'done', due_at IS NULL, due_at, created_at DESC") fun observeAll(): Flow<List<ActionItem>>
    @Insert suspend fun insertReminder(r: Reminder): Long
    @Query("DELETE FROM Reminder WHERE action_id = :actionId") suspend fun deleteReminders(actionId: Long)
}

@Dao
interface PlaceDao {
    @Query("SELECT * FROM Place ORDER BY name") suspend fun all(): List<Place>
    @Query("SELECT * FROM Place ORDER BY name") fun observe(): Flow<List<Place>>
    @Query("SELECT * FROM Place WHERE id = :id") suspend fun get(id: Long): Place?
    @Query("SELECT * FROM Place WHERE name = :name COLLATE NOCASE LIMIT 1") suspend fun named(name: String): Place?
    /** Saves [p]; a place of the same name is replaced (it moved, or the user stood somewhere better). */
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(p: Place): Long
    @Query("DELETE FROM Place WHERE id = :id") suspend fun delete(id: Long)
}

@Dao
interface GoalDao {
    @Query("SELECT * FROM Goal ORDER BY created_at") suspend fun all(): List<Goal>
    @Query("SELECT * FROM Goal ORDER BY created_at") fun observe(): Flow<List<Goal>>
    @Insert suspend fun insert(g: Goal): Long
    @Query("DELETE FROM Goal WHERE id = :id") suspend fun delete(id: Long)
}

@Dao
interface OutcomeDao {
    @Query("SELECT * FROM Outcome") suspend fun all(): List<Outcome>
    @Query("SELECT * FROM Outcome") fun observe(): Flow<List<Outcome>>
    @Query("SELECT * FROM Outcome WHERE `key` = :key") suspend fun get(key: String): Outcome?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(o: Outcome): Long
    /** Updates what may change when Plans is rebuilt (the wording), never the answer. */
    @Query("UPDATE Outcome SET question = :question, ask_on = :askOn, sentence = :sentence WHERE `key` = :key")
    suspend fun reword(key: String, question: String, askOn: String, sentence: String)
    @Query("UPDATE Outcome SET asks = asks + 1, asked_at = :at WHERE `key` = :key") suspend fun asked(key: String, at: Long)
    /** The user's answer, or a note's: kept, not_yet or dropped. A kept or dropped one is never asked again. */
    @Query("UPDATE Outcome SET answer = :answer, answer_at = :at, how = :how, evidence = :evidence, evidence_date = :evidenceDate WHERE `key` = :key")
    suspend fun answer(key: String, answer: String, at: Long, how: String, evidence: String?, evidenceDate: String?)
    @Query("DELETE FROM Outcome") suspend fun clear()
    /** Moves an outcome, with its answer and askings, to its sentence's new key after the note was edited. */
    @Query("UPDATE Outcome SET `key` = :to, sentence = :sentence, due = :due WHERE `key` = :from")
    suspend fun rekey(from: String, to: String, sentence: String, due: String?)
    /** Removes an outcome whose sentence or note is gone. */
    @Query("DELETE FROM Outcome WHERE `key` = :key") suspend fun delete(key: String)
    /** Undoes "done" that only a ticked to-do gave, after the to-do was opened again. */
    @Query("UPDATE Outcome SET answer = NULL, answer_at = NULL, how = NULL, evidence = NULL, evidence_date = NULL WHERE `key` = :key AND how = 'todo'")
    suspend fun untick(key: String)
}

@Dao
interface AuditDao {
    @Insert suspend fun insert(a: AuditLog): Long
    @Query("SELECT * FROM AuditLog WHERE id = :id") suspend fun get(id: Long): AuditLog?
    @Query("UPDATE AuditLog SET state = :state WHERE id = :id") suspend fun setState(id: Long, state: String)
    @Query("SELECT * FROM AuditLog ORDER BY at DESC") fun observe(): Flow<List<AuditLog>>
    @Query("SELECT * FROM AuditLog ORDER BY at") suspend fun all(): List<AuditLog>
    @Query("SELECT plan_id FROM AuditLog") suspend fun planIds(): List<String>
}

@Dao
interface NoteEditDao {
    @Query("UPDATE Note SET title = :title WHERE id = :id") suspend fun setTitle(id: Long, title: String?)
    @Query("UPDATE Note SET trashed_at = NULL WHERE id = :id") suspend fun restore(id: Long)
}

/** A stored photo, document or voice note with what Nodel knows about it (for typed retrieval). */
data class DocRow(
    @ColumnInfo(name = "note_id") val noteId: Long,
    val kind: String,
    val text: String,
    @ColumnInfo(name = "note_date") val noteDate: String,
    @ColumnInfo(name = "media_path") val mediaPath: String?,
    val type: String?,
    val title: String?,
    @ColumnInfo(name = "doc_date") val docDate: String?,
    val merchant: String?,
    val total: String?,
    @ColumnInfo(name = "appointment_at") val appointmentAt: String?,
    @ColumnInfo(name = "appointment_what") val appointmentWhat: String?,
)

@Dao
interface DocDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(d: NoteDoc)
    @Query("SELECT * FROM NoteDoc WHERE note_id = :noteId") suspend fun get(noteId: Long): NoteDoc?
    @Query("SELECT * FROM NoteDoc WHERE note_id = :noteId") fun observe(noteId: Long): Flow<NoteDoc?>

    /** Every stored item that has a file (photo, document, recording) or a document type. Small: filtered in code. */
    @Query("""
        SELECT n.id AS note_id, n.kind, n.text, n.note_date, n.media_path, d.type, d.title, d.doc_date, d.merchant, d.total,
               d.appointment_at, d.appointment_what
        FROM Note n LEFT JOIN NoteDoc d ON d.note_id = n.id
        WHERE n.trashed_at IS NULL AND (n.media_path IS NOT NULL OR d.note_id IS NOT NULL)
        ORDER BY n.note_date DESC, n.id DESC
    """)
    suspend fun stored(): List<DocRow>

    /** Photos and documents only (no voice), newest first, for the Documents page. */
    @Query("""
        SELECT n.id AS note_id, n.kind, n.text, n.note_date, n.media_path, d.type, d.title, d.doc_date, d.merchant, d.total,
               d.appointment_at, d.appointment_what
        FROM Note n LEFT JOIN NoteDoc d ON d.note_id = n.id
        WHERE n.trashed_at IS NULL AND n.kind IN ('photo', 'document')
        ORDER BY n.created_at DESC
    """)
    fun observeDocuments(): Flow<List<DocRow>>

    /** What each photo or document is, for titles in note lists. */
    @Query("SELECT note_id, type, title, merchant FROM NoteDoc") fun observeTitles(): Flow<List<DocTitle>>
}

data class DocTitle(@ColumnInfo(name = "note_id") val noteId: Long, val type: String, val title: String, val merchant: String? = null)

@Dao
interface HealthDao {
    @Query("SELECT * FROM HealthProfile WHERE id = 1") suspend fun profile(): HealthProfile?
    @Query("SELECT * FROM HealthProfile WHERE id = 1") fun observeProfile(): Flow<HealthProfile?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveProfile(p: HealthProfile)

    @Insert suspend fun insertFood(f: FoodEntry): Long
    @Update suspend fun updateFood(f: FoodEntry)
    @Query("DELETE FROM FoodEntry WHERE id = :id") suspend fun deleteFood(id: Long)
    @Query("SELECT * FROM FoodEntry WHERE id = :id") suspend fun food(id: Long): FoodEntry?
    @Query("SELECT * FROM FoodEntry WHERE day = :day ORDER BY at") suspend fun foodOn(day: String): List<FoodEntry>
    @Query("SELECT * FROM FoodEntry WHERE day = :day ORDER BY at") fun observeFoodOn(day: String): Flow<List<FoodEntry>>
    @Query("SELECT * FROM FoodEntry WHERE day BETWEEN :from AND :to ORDER BY at") suspend fun foodBetween(from: String, to: String): List<FoodEntry>
    @Query("SELECT * FROM FoodEntry WHERE day BETWEEN :from AND :to ORDER BY at") fun observeFoodBetween(from: String, to: String): Flow<List<FoodEntry>>

    @Insert suspend fun insertWeight(w: WeightEntry): Long
    @Query("DELETE FROM WeightEntry WHERE id = :id") suspend fun deleteWeight(id: Long)
    @Query("SELECT * FROM WeightEntry ORDER BY day DESC, at DESC") fun observeWeights(): Flow<List<WeightEntry>>
    @Query("SELECT * FROM WeightEntry ORDER BY day DESC, at DESC") suspend fun weights(): List<WeightEntry>
    @Query("SELECT * FROM WeightEntry WHERE source = :source AND day = :day LIMIT 1") suspend fun weightOn(source: String, day: String): WeightEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveActivity(a: ActivityDay)
    @Query("SELECT * FROM ActivityDay WHERE day = :day") suspend fun activity(day: String): ActivityDay?
    @Query("SELECT * FROM ActivityDay WHERE day = :day") fun observeActivity(day: String): Flow<ActivityDay?>
    @Query("SELECT * FROM ActivityDay WHERE day BETWEEN :from AND :to ORDER BY day") suspend fun activityBetween(from: String, to: String): List<ActivityDay>
    @Query("SELECT * FROM ActivityDay WHERE day BETWEEN :from AND :to ORDER BY day") fun observeActivityBetween(from: String, to: String): Flow<List<ActivityDay>>

    /** Removes the rows from one [source], e.g. a debug build's made-up "demo" rows; returns how many went. */
    @Query("DELETE FROM FoodEntry WHERE source = :source") suspend fun deleteFoodFrom(source: String): Int
    @Query("DELETE FROM WeightEntry WHERE source = :source") suspend fun deleteWeightsFrom(source: String): Int
    @Query("DELETE FROM ActivityDay WHERE source = :source") suspend fun deleteActivityFrom(source: String): Int
}
