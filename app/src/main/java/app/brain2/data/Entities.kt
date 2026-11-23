package app.brain2.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Room schema — design.md §4.1. Enum-like columns are stored as lowercase strings; the allowed values
 * live in the companion objects so SQL and Kotlin agree.
 */

@Entity(tableName = "Note", indices = [Index("note_date"), Index("status")])
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** ISO yyyy-MM-dd; can be back-dated by the user (R1.3). */
    @ColumnInfo(name = "note_date") val noteDate: String,
    val kind: String,
    val text: String,
    val title: String? = null,
    val mood: String? = null,
    @ColumnInfo(name = "source_app") val sourceApp: String? = null,
    @ColumnInfo(name = "media_path") val mediaPath: String? = null,
    val status: String = Status.CAPTURED,
    @ColumnInfo(name = "trashed_at") val trashedAt: Long? = null,
) {
    object Kind { const val TEXT = "text"; const val VOICE = "voice"; const val PHOTO = "photo"; const val SHARED = "shared"; const val DOCUMENT = "document" }
    object Status {
        const val CAPTURED = "captured"; const val QUEUED = "queued"; const val PROCESSING = "processing"
        const val PROCESSED = "processed"; const val FAILED = "failed"; const val PENDING_MODEL = "pending_model"
    }
}

/**
 * What a photo or document *is* (receipt, medical letter, ticket…) and its key details, read on the phone at capture.
 * Retrieval filters on [type] and dates before ranking, so "the receipt for the kettle" only looks at receipts.
 */
@Entity(
    tableName = "NoteDoc",
    foreignKeys = [ForeignKey(entity = Note::class, parentColumns = ["id"], childColumns = ["note_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("type"), Index("doc_date")],
)
data class NoteDoc(
    @PrimaryKey @ColumnInfo(name = "note_id") val noteId: Long,
    /** One of [Type]. */
    val type: String,
    val title: String,
    /** The date printed on it (YYYY-MM-DD), if any. */
    @ColumnInfo(name = "doc_date") val docDate: String? = null,
    val merchant: String? = null,
    val total: String? = null,
    /** An appointment it mentions (ISO date-time), resolved on the phone — offered as "Add to calendar". */
    @ColumnInfo(name = "appointment_at") val appointmentAt: String? = null,
    @ColumnInfo(name = "appointment_what") val appointmentWhat: String? = null,
    val pages: Int = 1,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
) {
    object Type {
        const val RECEIPT = "receipt"; const val MEDICAL = "medical"; const val PRESCRIPTION = "prescription"; const val TICKET = "ticket"
        const val INVOICE = "invoice"; const val WARRANTY = "warranty"; const val LETTER = "letter"; const val ID = "id"; const val PHOTO = "photo"; const val OTHER = "other"
        val ALL = listOf(RECEIPT, MEDICAL, PRESCRIPTION, TICKET, INVOICE, WARRANTY, LETTER, ID, PHOTO, OTHER)
        fun label(t: String) = when (t) {
            RECEIPT -> "Receipt"; MEDICAL -> "Medical"; PRESCRIPTION -> "Prescription"; TICKET -> "Ticket"; INVOICE -> "Invoice / bill"
            WARRANTY -> "Warranty"; LETTER -> "Letter"; ID -> "ID document"; PHOTO -> "Photo"; else -> "Document"
        }
    }
}

/** External-content FTS4 index over Note.text; Room keeps it in sync with triggers. */
@Fts4(contentEntity = Note::class)
@Entity(tableName = "NoteFts")
data class NoteFts(val text: String)

@Entity(
    tableName = "Chunk",
    foreignKeys = [ForeignKey(entity = Note::class, parentColumns = ["id"], childColumns = ["note_id"], onDelete = CASCADE)],
    indices = [Index("note_id")],
)
data class Chunk(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "note_id") val noteId: Long,
    val idx: Int,
    val text: String,
    val start: Int,
    val end: Int,
)

@Entity(tableName = "Embedding", indices = [Index(value = ["owner_kind", "owner_id"], unique = true)])
data class Embedding(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "owner_kind") val ownerKind: String,
    @ColumnInfo(name = "owner_id") val ownerId: Long,
    @ColumnInfo(name = "model_id") val modelId: String,
    val dims: Int,
    val vector: ByteArray,
) {
    object Owner { const val CHUNK = "chunk"; const val FACT = "fact"; const val PHOTO = "photo" }
    override fun equals(other: Any?) = other is Embedding && other.id == id
    override fun hashCode() = id.hashCode()
}

@Entity(tableName = "Entity", indices = [Index("type")])
data class GraphEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    @ColumnInfo(name = "canonical_name") val canonicalName: String,
    @ColumnInfo(name = "attributes_json") val attributesJson: String = "{}",
    @ColumnInfo(name = "first_seen") val firstSeen: String,
    @ColumnInfo(name = "last_seen") val lastSeen: String,
    @ColumnInfo(name = "user_confirmed") val userConfirmed: Boolean = false,
)

@Entity(
    tableName = "EntityAlias",
    foreignKeys = [ForeignKey(entity = GraphEntity::class, parentColumns = ["id"], childColumns = ["entity_id"], onDelete = CASCADE)],
    indices = [Index("entity_id"), Index(value = ["normalized_alias", "entity_id"], unique = true)],
)
data class EntityAlias(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "entity_id") val entityId: Long,
    val alias: String,
    @ColumnInfo(name = "normalized_alias") val normalizedAlias: String,
)

@Entity(tableName = "MergeDecision", indices = [Index(value = ["alias_a", "alias_b"], unique = true)])
data class MergeDecision(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "alias_a") val aliasA: String,
    @ColumnInfo(name = "alias_b") val aliasB: String,
    val decision: String,
    @ColumnInfo(name = "decided_at") val decidedAt: Long,
) { object Decision { const val SAME = "same"; const val DIFFERENT = "different" } }

@Entity(tableName = "Fact", indices = [Index("state"), Index("fact_date"), Index("type")])
data class Fact(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val summary: String,
    @ColumnInfo(name = "fact_date") val factDate: String? = null,
    @ColumnInfo(name = "date_precision") val datePrecision: String = "day",
    val due: String? = null,
    val reason: String? = null,
    val confidence: String,
    val state: String,
    val source: String,
    /** e.g. "Qwen3.5-4B · NPU" — the model or rule that produced the fact (R4.6). */
    val producer: String,
    @ColumnInfo(name = "prompt_version") val promptVersion: String,
    /** ON_DEVICE | IN_CLOUD | LOCAL (rule/user) — drives the badge (R10.1). */
    @ColumnInfo(name = "inference_source") val inferenceSource: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
) {
    object State { const val ACCEPTED = "accepted"; const val REVIEW = "review"; const val REJECTED = "rejected" }
    object Source { const val MODEL = "model"; const val RULE = "rule"; const val USER = "user" }
    object Confidence { const val HIGH = "high"; const val MEDIUM = "medium"; const val LOW = "low" }
}

@Entity(
    tableName = "FactEntity",
    primaryKeys = ["fact_id", "entity_id", "role"],
    foreignKeys = [
        ForeignKey(entity = Fact::class, parentColumns = ["id"], childColumns = ["fact_id"], onDelete = CASCADE),
        ForeignKey(entity = GraphEntity::class, parentColumns = ["id"], childColumns = ["entity_id"], onDelete = CASCADE),
    ],
    indices = [Index("entity_id")],
)
data class FactEntity(
    @ColumnInfo(name = "fact_id") val factId: Long,
    @ColumnInfo(name = "entity_id") val entityId: Long,
    val role: String = "about",
)

@Entity(
    tableName = "FactLink",
    primaryKeys = ["from_fact_id", "to_fact_id", "relation"],
    foreignKeys = [
        ForeignKey(entity = Fact::class, parentColumns = ["id"], childColumns = ["from_fact_id"], onDelete = CASCADE),
        ForeignKey(entity = Fact::class, parentColumns = ["id"], childColumns = ["to_fact_id"], onDelete = CASCADE),
    ],
    indices = [Index("to_fact_id")],
)
data class FactLink(
    @ColumnInfo(name = "from_fact_id") val fromFactId: Long,
    @ColumnInfo(name = "to_fact_id") val toFactId: Long,
    val relation: String,
)

@Entity(
    tableName = "Evidence",
    foreignKeys = [
        ForeignKey(entity = Fact::class, parentColumns = ["id"], childColumns = ["fact_id"], onDelete = CASCADE),
        ForeignKey(entity = Note::class, parentColumns = ["id"], childColumns = ["note_id"], onDelete = CASCADE),
    ],
    indices = [Index("fact_id"), Index("note_id")],
)
data class Evidence(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "fact_id") val factId: Long,
    @ColumnInfo(name = "note_id") val noteId: Long,
    val start: Int,
    val end: Int,
    val quote: String,
    val match: String,
) { object Match { const val EXACT = "exact"; const val TOLERANT = "tolerant" } }

@Entity(tableName = "FeedbackRule")
data class FeedbackRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "fact_type") val factType: String,
    @ColumnInfo(name = "normalized_pattern") val normalizedPattern: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val active: Boolean = true,
)

@Entity(tableName = "Action", indices = [Index("status")])
data class ActionItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    @ColumnInfo(name = "due_at") val dueAt: String? = null,
    @ColumnInfo(name = "person_entity_id") val personEntityId: Long? = null,
    val status: String = "open",
    @ColumnInfo(name = "source_fact_id") val sourceFactId: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(
    tableName = "Reminder",
    foreignKeys = [ForeignKey(entity = ActionItem::class, parentColumns = ["id"], childColumns = ["action_id"], onDelete = CASCADE)],
    indices = [Index("action_id")],
)
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "action_id") val actionId: Long,
    @ColumnInfo(name = "trigger_at") val triggerAt: Long,
    val state: String,
)

@Entity(tableName = "AuditLog")
data class AuditLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    @ColumnInfo(name = "plan_id") val planId: String,
    val tool: String,
    @ColumnInfo(name = "args_json") val argsJson: String,
    val preview: String,
    @ColumnInfo(name = "inference_source") val inferenceSource: String,
    @ColumnInfo(name = "undo_json") val undoJson: String,
    val state: String,
)

@Entity(
    tableName = "Job",
    foreignKeys = [ForeignKey(entity = Note::class, parentColumns = ["id"], childColumns = ["note_id"], onDelete = CASCADE)],
    indices = [Index("note_id"), Index(value = ["dedupe_key"], unique = true), Index(value = ["kind", "state"])],
)
data class Job(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "note_id") val noteId: Long,
    val kind: String,
    val state: String = State.PENDING,
    val attempts: Int = 0,
    @ColumnInfo(name = "next_attempt_at") val nextAttemptAt: Long = 0,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "dedupe_key") val dedupeKey: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
) {
    object Kind { const val TRANSCRIBE = "transcribe"; const val OCR = "ocr"; const val EXTRACT = "extract"; const val EMBED = "embed" }
    object State { const val PENDING = "pending"; const val RUNNING = "running"; const val DONE = "done"; const val FAILED = "failed" }
}

@Entity(tableName = "LedgerItem")
data class LedgerItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val feature: String,
    @ColumnInfo(name = "consent_level") val consentLevel: String,
    val model: String,
    @ColumnInfo(name = "payload_text") val payloadText: String,
    @ColumnInfo(name = "payload_bytes") val payloadBytes: Int,
    @ColumnInfo(name = "response_bytes") val responseBytes: Int,
    @ColumnInfo(name = "assertion_report_json") val assertionReportJson: String,
    val status: String,
)

/**
 * Typed relationship between two entities (context graph edge, R25.1–25.2). The pipeline's record; mirrored into the
 * Relate graph as typed edges. `valid_to` null = true now; supersession sets it (R25.3).
 */
@Entity(
    tableName = "Relation",
    foreignKeys = [
        ForeignKey(entity = GraphEntity::class, parentColumns = ["id"], childColumns = ["subject_id"], onDelete = CASCADE),
        ForeignKey(entity = GraphEntity::class, parentColumns = ["id"], childColumns = ["object_id"], onDelete = CASCADE),
        ForeignKey(entity = Note::class, parentColumns = ["id"], childColumns = ["note_id"], onDelete = CASCADE),
    ],
    indices = [Index("subject_id"), Index("object_id"), Index("note_id")],
)
data class Relation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "subject_id") val subjectId: Long,
    val predicate: String,
    val qualifier: String? = null,
    @ColumnInfo(name = "object_id") val objectId: Long,
    @ColumnInfo(name = "note_id") val noteId: Long,
    val quote: String,
    val start: Int,
    val end: Int,
    @ColumnInfo(name = "valid_from") val validFrom: String,
    @ColumnInfo(name = "valid_to") val validTo: String? = null,
    val confidence: String = "medium",
    val state: String = "accepted",
    val source: String = "model",
    @ColumnInfo(name = "created_at") val createdAt: Long,
)
