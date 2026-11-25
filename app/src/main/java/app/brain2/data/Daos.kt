package app.brain2.data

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
    @ColumnInfo(name = "fact_count") val factCount: Int,
)

data class FactDepth(val id: Long, val depth: Int)
data class NoteSpan(@ColumnInfo(name = "note_id") val noteId: Long, val start: Int, val end: Int)
data class Superseded(val factId: Long, val changedOn: String)
data class SupersedePair(val olderId: Long, val newerId: Long, val olderNote: Long?, val newerNote: Long?)

data class EvidenceSpan(
    @ColumnInfo(name = "fact_id") val factId: Long,
    val start: Int,
    val end: Int,
    val match: String,
)

data class FactEntityName(
    @ColumnInfo(name = "fact_id") val factId: Long,
    @ColumnInfo(name = "entity_id") val entityId: Long,
    @ColumnInfo(name = "canonical_name") val name: String,
    val type: String,
)

@Dao
interface NoteDao {
    @Insert suspend fun insert(note: Note): Long
    @Update suspend fun update(note: Note)

    @Query("SELECT * FROM Note WHERE id = :id") suspend fun get(id: Long): Note?
    @Query("SELECT * FROM Note WHERE id = :id") fun observe(id: Long): Flow<Note?>

    @Query("UPDATE Note SET status = :status WHERE id = :id") suspend fun setStatus(id: Long, status: String)
    @Query("UPDATE Note SET text = :text WHERE id = :id") suspend fun setText(id: Long, text: String)

    @Query(
        """
        SELECT n.id, n.note_date, n.created_at, n.kind, n.text, n.mood, n.status, n.source_app, n.media_path,
               (SELECT COUNT(DISTINCT e.fact_id) FROM Evidence e JOIN Fact f ON f.id = e.fact_id
                 WHERE e.note_id = n.id AND f.state != 'rejected') AS fact_count
        FROM Note n WHERE n.trashed_at IS NULL
        ORDER BY n.note_date DESC, n.created_at DESC
        """
    )
    fun timeline(): Flow<List<NoteRow>>

    /** Full-text search over notes (lexical retrieval signal, design.md §7.1). */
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
    @Query("SELECT id FROM Note WHERE text = :text LIMIT 1") suspend fun idWithText(text: String): Long?
}

@Dao
interface GraphDao {
    // ---- entities ----
    @Insert suspend fun insertEntity(e: GraphEntity): Long
    @Update suspend fun updateEntity(e: GraphEntity)
    @Query("SELECT * FROM Entity") suspend fun allEntities(): List<GraphEntity>
    /** Cascades to its aliases, fact links and relationships. */
    @Query("DELETE FROM Entity WHERE id = :id") suspend fun deleteEntity(id: Long)
    @Query(
        """
        SELECT f.id, f.type, f.summary, f.fact_date, f.confidence, f.inference_source,
               e.note_id, e.quote, e.start, e.`end`, n.note_date
        FROM Fact f JOIN Evidence e ON e.fact_id = f.id JOIN Note n ON n.id = e.note_id
        WHERE f.state = 'review' AND n.trashed_at IS NULL GROUP BY f.id ORDER BY n.note_date DESC
        """
    )
    fun observeReview(): Flow<List<FactSource>>

    @Query("SELECT * FROM Entity WHERE id = :id") suspend fun entity(id: Long): GraphEntity?
    @Query("SELECT * FROM Entity ORDER BY last_seen DESC") fun observeEntities(): Flow<List<GraphEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAlias(a: EntityAlias): Long
    @Query("SELECT * FROM EntityAlias") suspend fun allAliases(): List<EntityAlias>
    @Query("SELECT * FROM MergeDecision") suspend fun mergeDecisions(): List<MergeDecision>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMergeDecision(d: MergeDecision): Long

    // ---- facts ----
    @Insert suspend fun insertFact(f: Fact): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertFactEntity(fe: FactEntity)
    @Insert suspend fun insertEvidence(e: Evidence): Long
    @Query("SELECT * FROM Fact WHERE id = :id") suspend fun fact(id: Long): Fact?
    @Query("UPDATE Fact SET state = :state WHERE id = :id") suspend fun setFactState(id: Long, state: String)

    @Query(
        """
        SELECT DISTINCT f.* FROM Fact f JOIN Evidence e ON e.fact_id = f.id
        WHERE e.note_id = :noteId AND f.state != 'rejected' ORDER BY e.start
        """
    )
    fun observeFactsForNote(noteId: Long): Flow<List<Fact>>

    @Query(
        """
        SELECT DISTINCT f.* FROM Fact f JOIN Evidence e ON e.fact_id = f.id
        WHERE e.note_id = :noteId AND f.state != 'rejected'
        """
    )
    suspend fun factsForNoteOnce(noteId: Long): List<Fact>

    @Query("SELECT e.fact_id, e.start, e.`end`, e.`match` FROM Evidence e WHERE e.note_id = :noteId ORDER BY e.start")
    fun observeEvidenceForNote(noteId: Long): Flow<List<EvidenceSpan>>

    @Query(
        """
        SELECT fe.fact_id, fe.entity_id, en.canonical_name, en.type FROM FactEntity fe
        JOIN Entity en ON en.id = fe.entity_id JOIN Evidence ev ON ev.fact_id = fe.fact_id
        WHERE ev.note_id = :noteId
        """
    )
    fun observeEntitiesForNote(noteId: Long): Flow<List<FactEntityName>>

    /** Model-produced facts whose evidence points at this note — replaced wholesale on re-extraction (§5.4). */
    @Query(
        """
        DELETE FROM Fact WHERE source = 'model'
          AND id IN (SELECT fact_id FROM Evidence WHERE note_id = :noteId)
        """
    )
    suspend fun deleteModelFactsForNote(noteId: Long): Int

    // ---- cleanup pass (design.md §4.2) ----
    @Query("DELETE FROM Fact WHERE source = 'model' AND id NOT IN (SELECT fact_id FROM Evidence)")
    suspend fun deleteOrphanModelFacts(): Int

    @Query(
        """
        DELETE FROM Entity WHERE user_confirmed = 0
          AND id NOT IN (SELECT entity_id FROM FactEntity)
          AND id NOT IN (SELECT subject_id FROM Relation) AND id NOT IN (SELECT object_id FROM Relation)
          AND id NOT IN (SELECT person_entity_id FROM Action WHERE person_entity_id IS NOT NULL)
        """
    )
    suspend fun deleteOrphanEntities(): Int

    @Query(
        """
        DELETE FROM Embedding WHERE (owner_kind = 'chunk' AND owner_id NOT IN (SELECT id FROM Chunk))
           OR (owner_kind = 'fact' AND owner_id NOT IN (SELECT id FROM Fact))
        """
    )
    suspend fun deleteOrphanEmbeddings(): Int

    // ---- graph queries (design.md §4.3) ----
    @Query(
        """
        WITH RECURSIVE hop(entity_id, depth) AS (
          SELECT id, 0 FROM Entity WHERE id IN (:seeds)
          UNION
          SELECT fe2.entity_id, hop.depth + 1
          FROM hop JOIN FactEntity fe1 ON fe1.entity_id = hop.entity_id
                   JOIN Fact f ON f.id = fe1.fact_id AND f.state = 'accepted'
                   JOIN FactEntity fe2 ON fe2.fact_id = f.id
          WHERE hop.depth < 2
        )
        SELECT f.id AS id, MIN(hop.depth) AS depth
        FROM hop JOIN FactEntity fe ON fe.entity_id = hop.entity_id
                 JOIN Fact f ON f.id = fe.fact_id AND f.state = 'accepted'
        GROUP BY f.id
        """
    )
    suspend fun twoHopFacts(seeds: List<Long>): List<FactDepth>

    /** Entities within one hop of the seeds (shared accepted fact), with their depth. */
    @Query(
        """
        SELECT fe2.entity_id AS id, MIN(CASE WHEN fe2.entity_id IN (:seeds) THEN 0 ELSE 1 END) AS depth
        FROM FactEntity fe1 JOIN Fact f ON f.id = fe1.fact_id AND f.state = 'accepted'
             JOIN FactEntity fe2 ON fe2.fact_id = f.id
        WHERE fe1.entity_id IN (:seeds)
        GROUP BY fe2.entity_id
        """
    )
    suspend fun oneHopEntities(seeds: List<Long>): List<FactDepth>

    @Query("SELECT COUNT(*) FROM Fact WHERE state = 'accepted'") fun observeAcceptedFactCount(): Flow<Int>

    // ---- relationships (R25) ----
    @Insert suspend fun insertRelation(r: Relation): Long
    @Query("DELETE FROM Relation WHERE note_id = :noteId AND source = 'model'") suspend fun deleteModelRelationsForNote(noteId: Long): Int
    @Query("SELECT * FROM Relation WHERE note_id = :noteId") suspend fun relationsForNote(noteId: Long): List<Relation>
    @Query("SELECT * FROM Relation WHERE state = 'accepted'") suspend fun allRelations(): List<Relation>

    /** Each fact with its first evidence quote and the note's text (for the summary script repair). */
    @Query("SELECT f.id AS fact_id, f.summary, f.reason, e.note_id, e.quote, n.text AS note_text FROM Fact f JOIN Evidence e ON e.fact_id = f.id JOIN Note n ON n.id = e.note_id GROUP BY f.id")
    suspend fun factTexts(): List<FactText>
    @Query("UPDATE Fact SET summary = :summary, reason = :reason WHERE id = :id") suspend fun setSummary(id: Long, summary: String, reason: String?)
    @Query("SELECT * FROM Relation WHERE state = 'accepted'") fun observeRelations(): kotlinx.coroutines.flow.Flow<List<Relation>>
    /** The user removed this relationship: stored as a user-sourced rejection so re-extraction never brings it back (R25.7). */
    @Query("UPDATE Relation SET state = 'rejected', source = 'user' WHERE id = :id") suspend fun rejectRelation(id: Long)
    @Query("SELECT * FROM Relation WHERE state = 'rejected' AND source = 'user'") suspend fun rejectedRelations(): List<Relation>
    @Query("DELETE FROM Relation WHERE id = :id") suspend fun deleteRelation(id: Long)
    @Query("UPDATE Relation SET valid_to = :validTo WHERE id = :id") suspend fun setRelationValidTo(id: Long, validTo: String?)
    @Query("SELECT * FROM FactLink WHERE relation = :kind") suspend fun linksOfKind(kind: String): List<FactLink>
    @Query("DELETE FROM FactLink WHERE relation = :kind") suspend fun deleteLinksOfKind(kind: String)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertLink(link: FactLink)
    @Query("SELECT * FROM FactLink WHERE from_fact_id IN (:ids) OR to_fact_id IN (:ids)") suspend fun linksTouching(ids: List<Long>): List<FactLink>
    /** Superseded facts → the date of the fact that replaced them (for "changed on …" marks). */
    @Query("""SELECT l.to_fact_id AS factId, COALESCE(f.fact_date, n.note_date) AS changedOn FROM FactLink l
              JOIN Fact f ON f.id = l.from_fact_id JOIN Evidence e ON e.fact_id = f.id JOIN Note n ON n.id = e.note_id
              WHERE l.relation = 'supersedes' GROUP BY l.to_fact_id""")
    suspend fun supersededFacts(): List<Superseded>

    @Query("""SELECT l.to_fact_id AS olderId, l.from_fact_id AS newerId,
              (SELECT note_id FROM Evidence WHERE fact_id = l.to_fact_id LIMIT 1) AS olderNote,
              (SELECT note_id FROM Evidence WHERE fact_id = l.from_fact_id LIMIT 1) AS newerNote
              FROM FactLink l WHERE l.relation = 'supersedes'""")
    suspend fun supersedePairs(): List<SupersedePair>

    @Query("SELECT reason FROM Fact WHERE id = :id") suspend fun factReason(id: Long): String?

    /** Exact spans of every accepted fact's evidence — the home timeline highlights them in the note text. */
    @Query("SELECT e.note_id, e.start, e.`end` FROM Evidence e JOIN Fact f ON f.id = e.fact_id WHERE f.state = 'accepted' AND e.`end` > e.start")
    fun observeEvidenceSpans(): kotlinx.coroutines.flow.Flow<List<NoteSpan>>

    /** Targets of a link kind → date of the linking fact (e.g. fulfilled promises → when they were fulfilled). */
    @Query("""SELECT l.to_fact_id AS factId, COALESCE(f.fact_date, n.note_date) AS changedOn FROM FactLink l
              JOIN Fact f ON f.id = l.from_fact_id JOIN Evidence e ON e.fact_id = f.id JOIN Note n ON n.id = e.note_id
              WHERE l.relation = :kind GROUP BY l.to_fact_id""")
    suspend fun linkTargets(kind: String): List<Superseded>

    @Query("SELECT * FROM FactLink WHERE relation = :kind AND from_fact_id = :fromId") suspend fun linksFrom(kind: String, fromId: Long): List<FactLink>
    @Query("SELECT * FROM FactLink WHERE relation = :kind AND to_fact_id = :toId") suspend fun linksTo(kind: String, toId: Long): List<FactLink>
    @Query("SELECT * FROM Entity WHERE attributes_json LIKE '%\"self\":true%' LIMIT 1") suspend fun selfEntity(): GraphEntity?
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

    /** Process-death recovery (R3.2): anything left running is retried. */
    @Query("UPDATE Job SET state = 'pending' WHERE state = 'running'") suspend fun resetRunning(): Int

    @Query("SELECT COUNT(*) FROM Job WHERE state IN ('pending','running')") fun observeOutstanding(): Flow<Int>
    @Query("SELECT COUNT(*) FROM Job WHERE state IN ('pending','running') AND kind IN (:kinds)")
    suspend fun outstanding(kinds: List<String>): Int
    @Query("SELECT * FROM Job WHERE note_id = :noteId ORDER BY id") suspend fun forNote(noteId: Long): List<Job>
    @Query("UPDATE Job SET state = 'pending', next_attempt_at = 0, attempts = 0 WHERE note_id = :noteId AND state = 'failed'")
    suspend fun retryFailed(noteId: Long)
}

/** A fact together with its evidence and note — the unit the ranker and context assembler work on. */
data class FactSource(
    val id: Long,
    val type: String,
    val summary: String,
    @ColumnInfo(name = "fact_date") val factDate: String?,
    val confidence: String,
    @ColumnInfo(name = "inference_source") val inferenceSource: String,
    @ColumnInfo(name = "note_id") val noteId: Long,
    val quote: String,
    val start: Int,
    val end: Int,
    @ColumnInfo(name = "note_date") val noteDate: String,
)

data class ChunkSource(
    val id: Long,
    @ColumnInfo(name = "note_id") val noteId: Long,
    val text: String,
    @ColumnInfo(name = "note_date") val noteDate: String,
)

data class FactText(
    @ColumnInfo(name = "fact_id") val factId: Long,
    val summary: String,
    val reason: String?,
    @ColumnInfo(name = "note_id") val noteId: Long,
    val quote: String,
    @ColumnInfo(name = "note_text") val noteText: String,
)

data class AliasRow(
    @ColumnInfo(name = "entity_id") val entityId: Long,
    val alias: String,
    @ColumnInfo(name = "normalized_alias") val normalizedAlias: String,
    @ColumnInfo(name = "canonical_name") val canonicalName: String,
    val type: String,
    @ColumnInfo(name = "attributes_json") val attributesJson: String,
)

@Dao
interface RetrievalDao {
    /** Accepted facts from live notes, with their first evidence span. */
    @Query(
        """
        SELECT f.id, f.type, f.summary, f.fact_date, f.confidence, f.inference_source,
               e.note_id, e.quote, e.start, e.`end`, n.note_date
        FROM Fact f JOIN Evidence e ON e.fact_id = f.id JOIN Note n ON n.id = e.note_id
        WHERE f.id IN (:ids) AND f.state = 'accepted' AND n.trashed_at IS NULL
        GROUP BY f.id
        """
    )
    suspend fun facts(ids: List<Long>): List<FactSource>

    @Query(
        """
        SELECT f.id, f.type, f.summary, f.fact_date, f.confidence, f.inference_source,
               e.note_id, e.quote, e.start, e.`end`, n.note_date
        FROM Fact f JOIN Evidence e ON e.fact_id = f.id JOIN Note n ON n.id = e.note_id
        WHERE e.note_id IN (:noteIds) AND f.state = 'accepted' AND n.trashed_at IS NULL
        GROUP BY f.id
        """
    )
    suspend fun factsForNotes(noteIds: List<Long>): List<FactSource>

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

    @Query(
        """
        SELECT a.entity_id, a.alias, a.normalized_alias, e.canonical_name, e.type, e.attributes_json
        FROM EntityAlias a JOIN Entity e ON e.id = a.entity_id
        """
    )
    suspend fun aliases(): List<AliasRow>

    @Query("SELECT fe.fact_id, fe.entity_id, en.canonical_name, en.type FROM FactEntity fe JOIN Entity en ON en.id = fe.entity_id WHERE fe.fact_id IN (:factIds)")
    suspend fun entitiesForFacts(factIds: List<Long>): List<FactEntityName>

    @Query(
        """
        SELECT f.id, f.type, f.summary, f.fact_date, f.confidence, f.inference_source,
               e.note_id, e.quote, e.start, e.`end`, n.note_date
        FROM Fact f JOIN Evidence e ON e.fact_id = f.id JOIN Note n ON n.id = e.note_id
        WHERE f.state = 'accepted' AND n.trashed_at IS NULL
          AND COALESCE(f.fact_date, n.note_date) BETWEEN :start AND :end
        GROUP BY f.id ORDER BY COALESCE(f.fact_date, n.note_date)
        """
    )
    suspend fun factsInRange(start: String, end: String): List<FactSource>

    @Query(
        """
        SELECT f.id, f.type, f.summary, f.fact_date, f.confidence, f.inference_source,
               e.note_id, e.quote, e.start, e.`end`, n.note_date
        FROM Fact f JOIN Evidence e ON e.fact_id = f.id JOIN Note n ON n.id = e.note_id
        WHERE f.state = 'accepted' AND n.trashed_at IS NULL AND f.type = :type
        GROUP BY f.id ORDER BY COALESCE(f.fact_date, n.note_date) DESC LIMIT :limit
        """
    )
    suspend fun factsOfType(type: String, limit: Int): List<FactSource>

    @Query("SELECT note_id FROM Evidence WHERE fact_id = :factId LIMIT 1") suspend fun noteIdForFact(factId: Long): Long?

    @Query("SELECT COUNT(*) FROM Embedding WHERE model_id = :modelId") suspend fun embeddingCount(modelId: String): Int
    @Query("SELECT COUNT(*) FROM Embedding WHERE model_id != :modelId") suspend fun staleEmbeddingCount(modelId: String): Int
    @Query("SELECT * FROM Note WHERE trashed_at IS NULL AND text != ''") suspend fun liveNotes(): List<Note>
    /** Notes whose model facts came from an older extraction prompt (R4.6) — re-extracted on start-up. */
    @Query(
        """
        SELECT DISTINCT n.* FROM Note n JOIN Evidence e ON e.note_id = n.id JOIN Fact f ON f.id = e.fact_id
        WHERE n.trashed_at IS NULL AND f.source = 'model' AND f.prompt_version != :version
        """
    )
    suspend fun notesWithOldPrompt(version: String): List<Note>

    /** Live notes with no embedded chunk (chunks may exist without a model: they're written for keyword search). */
    @Query("""
        SELECT * FROM Note WHERE trashed_at IS NULL AND text != '' AND id NOT IN (
            SELECT c.note_id FROM Chunk c JOIN Embedding e ON e.owner_kind = 'chunk' AND e.owner_id = c.id)
    """)
    suspend fun notesWithoutEmbeddings(): List<Note>

    @Query("SELECT canonical_name FROM Entity WHERE type = 'person' ORDER BY last_seen DESC LIMIT :n")
    suspend fun recentPeople(n: Int): List<String>
}

@Dao
interface LedgerDao {
    @Insert suspend fun insert(item: LedgerItem): Long
    @Query("UPDATE LedgerItem SET status = :status, payload_text = :payload, response_bytes = :responseBytes, model = :model WHERE id = :id")
    suspend fun finalize(id: Long, status: String, payload: String, responseBytes: Int, model: String)
    @Query("SELECT * FROM LedgerItem ORDER BY at DESC") fun observe(): Flow<List<LedgerItem>>
    @Query("SELECT COUNT(*) FROM LedgerItem WHERE status = 'sent'") fun observeSentCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM Job WHERE kind = 'extract' AND state = 'done'") fun observeOnDeviceExtractions(): Flow<Int>
}

@Dao
interface ActionDao {
    @Insert suspend fun insert(a: ActionItem): Long
    @Update suspend fun update(a: ActionItem)
    @Query("SELECT * FROM `Action` WHERE id = :id") suspend fun get(id: Long): ActionItem?
    @Query("DELETE FROM `Action` WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT * FROM `Action` WHERE status = 'open' ORDER BY due_at IS NULL, due_at, created_at DESC") suspend fun open(): List<ActionItem>
    @Query("SELECT * FROM `Action` ORDER BY status = 'done', due_at IS NULL, due_at, created_at DESC") fun observeAll(): Flow<List<ActionItem>>
    @Query("SELECT * FROM `Action` WHERE source_fact_id = :factId LIMIT 1") suspend fun forFact(factId: Long): ActionItem?
    @Query("SELECT source_fact_id FROM `Action` WHERE source_fact_id IS NOT NULL") fun observeFactIdsWithActions(): Flow<List<Long>>
    @Insert suspend fun insertReminder(r: Reminder): Long
    @Query("DELETE FROM Reminder WHERE action_id = :actionId") suspend fun deleteReminders(actionId: Long)
}

@Dao
interface AuditDao {
    @Insert suspend fun insert(a: AuditLog): Long
    @Query("SELECT * FROM AuditLog WHERE id = :id") suspend fun get(id: Long): AuditLog?
    @Query("UPDATE AuditLog SET state = :state WHERE id = :id") suspend fun setState(id: Long, state: String)
    @Query("SELECT * FROM AuditLog ORDER BY at DESC") fun observe(): Flow<List<AuditLog>>
}

@Dao
interface NoteEditDao {
    @Query("UPDATE Note SET title = :title WHERE id = :id") suspend fun setTitle(id: Long, title: String?)
    @Query("UPDATE Note SET trashed_at = NULL WHERE id = :id") suspend fun restore(id: Long)
}

data class EntityStat(
    val id: Long,
    @ColumnInfo(name = "canonical_name") val name: String,
    val type: String,
    @ColumnInfo(name = "attributes_json") val attributesJson: String,
    @ColumnInfo(name = "first_seen") val firstSeen: String,
    @ColumnInfo(name = "last_seen") val lastSeen: String,
    val facts: Int,
)

data class EntityEdge(val a: Long, val b: Long, val weight: Int)

/** Memory browser + graph view (R15). Only accepted facts from live notes count. */
@Dao
interface MemoryDao {
    @Query(
        """
        SELECT en.id, en.canonical_name, en.type, en.attributes_json, en.first_seen, en.last_seen,
               COUNT(DISTINCT f.id) AS facts
        FROM Entity en JOIN FactEntity fe ON fe.entity_id = en.id
             JOIN Fact f ON f.id = fe.fact_id AND f.state = 'accepted'
             JOIN Evidence ev ON ev.fact_id = f.id JOIN Note n ON n.id = ev.note_id AND n.trashed_at IS NULL
        GROUP BY en.id ORDER BY facts DESC, en.last_seen DESC
        """
    )
    fun observeEntityStats(): Flow<List<EntityStat>>

    @Query(
        """
        SELECT fe1.entity_id AS a, fe2.entity_id AS b, COUNT(DISTINCT f.id) AS weight
        FROM FactEntity fe1 JOIN FactEntity fe2 ON fe1.fact_id = fe2.fact_id AND fe1.entity_id < fe2.entity_id
             JOIN Fact f ON f.id = fe1.fact_id AND f.state = 'accepted'
        GROUP BY fe1.entity_id, fe2.entity_id
        """
    )
    fun observeEdges(): Flow<List<EntityEdge>>

    @Query(
        """
        SELECT f.id, f.type, f.summary, f.fact_date, f.confidence, f.inference_source,
               e.note_id, e.quote, e.start, e.`end`, n.note_date
        FROM Fact f JOIN FactEntity fe ON fe.fact_id = f.id JOIN Evidence e ON e.fact_id = f.id
             JOIN Note n ON n.id = e.note_id
        WHERE fe.entity_id = :entityId AND f.state = 'accepted' AND n.trashed_at IS NULL
        GROUP BY f.id ORDER BY COALESCE(f.fact_date, n.note_date) DESC
        """
    )
    suspend fun factsForEntity(entityId: Long): List<FactSource>

    @Query(
        """
        SELECT f.id, f.type, f.summary, f.fact_date, f.confidence, f.inference_source,
               e.note_id, e.quote, e.start, e.`end`, n.note_date
        FROM Fact f JOIN FactEntity a ON a.fact_id = f.id AND a.entity_id = :a
             JOIN FactEntity b ON b.fact_id = f.id AND b.entity_id = :b
             JOIN Evidence e ON e.fact_id = f.id JOIN Note n ON n.id = e.note_id
        WHERE f.state = 'accepted' AND n.trashed_at IS NULL
        GROUP BY f.id ORDER BY COALESCE(f.fact_date, n.note_date) DESC
        """
    )
    suspend fun factsForPair(a: Long, b: Long): List<FactSource>

    @Query("SELECT * FROM Entity WHERE id = :id") suspend fun entity(id: Long): GraphEntity?
    @Query("SELECT alias FROM EntityAlias WHERE entity_id = :id") suspend fun aliases(id: Long): List<String>
}

/** A stored photo, document or voice note with what Brain2 knows about it (for typed retrieval). */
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
}
