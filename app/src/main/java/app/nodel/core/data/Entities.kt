package app.nodel.core.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Room schema. Enum-like columns are stored as lowercase strings; the allowed values
 * live in the companion objects so SQL and Kotlin agree.
 */

@Entity(tableName = "Note", indices = [Index("note_date"), Index("status")])
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** ISO yyyy-MM-dd; can be back-dated by the user. */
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

@Entity(tableName = "Action", indices = [Index("status")])
data class ActionItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    @ColumnInfo(name = "due_at") val dueAt: String? = null,
    @ColumnInfo(name = "person_entity_id") val personEntityId: Long? = null,
    val status: String = "open",
    @ColumnInfo(name = "source_fact_id") val sourceFactId: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** When it was ticked off (epoch ms); null while open. Check-ins count a ticked to-do as a promise done. */
    @ColumnInfo(name = "done_at") val doneAt: Long? = null,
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

/**
 * A follow-up's outcome: one of the user's promises or deadlines (from Plans) or a promise in a text they opened, what
 * Nodel asked about it and what the user answered, or the note or text that showed it done. User data: it is what "Did I
 * keep my promises?" is answered from (`agent/loop/FollowUpRules`).
 *
 * @property key Stable across Plans' rebuilds: its note, its sentence (hashed), its kind and its day, e.g.
 *     "promise:note-37:1a2b3c4d:promise:2026-11-22"; "message:audit-83" for a text.
 * @property question What Nodel asks, e.g. "Did you send the Leeds deck to Tom?".
 * @property askOn The day Nodel first asks, yyyy-MM-dd.
 * @property asks How many times it was asked (at most 2).
 * @property answer "kept", "not_yet", "dropped", or null while unanswered.
 * @property how How the answer came: "checkin" (a button), "note" or "message" (a later note or text showed it done),
 *     "todo" (the user ticked off a to-do about it).
 * @property evidence For "note" or "message": the words that showed it, e.g. "Paid Rosa my half of the holding deposit".
 */
@Entity(tableName = "Outcome", indices = [Index(value = ["key"], unique = true)])
data class Outcome(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    val kind: String,
    val question: String,
    val person: String,
    val due: String?,
    val source: String,
    val sentence: String,
    val written: String,
    @ColumnInfo(name = "ask_on") val askOn: String,
    val asks: Int = 0,
    @ColumnInfo(name = "asked_at") val askedAt: Long? = null,
    val answer: String? = null,
    @ColumnInfo(name = "answer_at") val answerAt: Long? = null,
    val how: String? = null,
    val evidence: String? = null,
    @ColumnInfo(name = "evidence_date") val evidenceDate: String? = null,
)

/**
 * A goal the user set, e.g. 8,000 steps on 5 days a week. Its progress is worked out from Nodel's records each time
 * (`goals/GoalRules`), never stored.
 *
 * @property kind "steps", "notes", "promises", "todos", "contact" or "save".
 * @property target Steps a day, notes or to-dos a week, the share of promises kept (e.g. 80), or pounds to save.
 * @property days For steps: on how many days a week, e.g. 5.
 * @property about For notes: words a note must have, e.g. "gym"; for contact: the person, e.g. "Mum".
 * @property until For save: the day, e.g. "2027-03-31".
 */
@Entity(tableName = "Goal")
data class Goal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val target: Double,
    val days: Int? = null,
    val about: String? = null,
    val until: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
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

// ---------------------------------------------------------------- Health: stays on the phone

/** The user's own health profile and goals: one row (id = 1). Never sent anywhere. */
@Entity(tableName = "HealthProfile")
data class HealthProfile(
    @PrimaryKey val id: Long = 1,
    @ColumnInfo(name = "height_cm") val heightCm: Double? = null,
    @ColumnInfo(name = "weight_kg") val weightKg: Double? = null,
    @ColumnInfo(name = "birth_year") val birthYear: Int? = null,
    /** female | male | other */
    val sex: String? = null,
    /** sedentary | light | moderate | active | very_active */
    val activity: String = "light",
    /** lose | maintain | gain */
    val goal: String = "maintain",
    @ColumnInfo(name = "target_weight_kg") val targetWeightKg: Double? = null,
    /** kg per week for lose/gain: 0.25, 0.5 or 0.75 */
    @ColumnInfo(name = "weekly_rate_kg") val weeklyRateKg: Double = 0.5,
    @ColumnInfo(name = "step_goal") val stepGoal: Int = 8000,
    /** A target the user typed themselves; null means "work it out from my profile". */
    @ColumnInfo(name = "calorie_target") val calorieTarget: Int? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0,
)

/** One meal or snack. Nutrition is estimated by the phone's model from what the user says, or typed. */
@Entity(tableName = "FoodEntry", indices = [Index("day")])
data class FoodEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    /** yyyy-MM-dd */
    val day: String,
    /** breakfast | lunch | dinner | snack */
    val meal: String,
    val title: String,
    val kcal: Int,
    @ColumnInfo(name = "kcal_low") val kcalLow: Int,
    @ColumnInfo(name = "kcal_high") val kcalHigh: Int,
    @ColumnInfo(name = "protein_g") val proteinG: Double = 0.0,
    @ColumnInfo(name = "carbs_g") val carbsG: Double = 0.0,
    @ColumnInfo(name = "fat_g") val fatG: Double = 0.0,
    @ColumnInfo(name = "fiber_g") val fiberG: Double = 0.0,
    @ColumnInfo(name = "sugar_g") val sugarG: Double = 0.0,
    @ColumnInfo(name = "sodium_mg") val sodiumMg: Int = 0,
    /** The items as JSON: [{name, portion, grams, kcal}] */
    @ColumnInfo(name = "items_json") val itemsJson: String = "[]",
    /** How much of the analysed plate was eaten (0.5 = half). Nutrition above is already scaled. */
    val portion: Double = 1.0,
    @ColumnInfo(name = "photo_path") val photoPath: String? = null,
    /** on_device | typed (cloud in entries from before Nodel ran only on the phone) */
    val source: String,
    val model: String = "",
    val confidence: String = "medium",
    /** One neutral line about the meal (not advice). */
    val note: String? = null,
)

/** Weight over time: typed by the user, or read from Health Connect. */
@Entity(tableName = "WeightEntry", indices = [Index("day")])
data class WeightEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: String,
    val kg: Double,
    /** you | health_connect */
    val source: String,
    val at: Long,
)

/** Movement for one day, cached from Health Connect or the phone's step counter, so answers work offline. */
@Entity(tableName = "ActivityDay")
data class ActivityDay(
    @PrimaryKey val day: String,
    val steps: Int = 0,
    @ColumnInfo(name = "active_kcal") val activeKcal: Int? = null,
    @ColumnInfo(name = "exercise_min") val exerciseMin: Int = 0,
    /** health_connect | step_counter */
    val source: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/**
 * A place the user goes, with where it is: learned from where the user was ("I'm here" on a place memory knows), never
 * looked up online. [name] is how memory names it, e.g. "Boots Pharmacy". Check-ins remind the user of what's due there
 * when they arrive ([app.nodel.places.PlaceRules]).
 *
 * @property radiusM How close counts as there, in metres.
 * @property source How Nodel learned where it is: "here" (the user was there) or "demo" (Maya's synthetic places).
 */
@Entity(tableName = "Place", indices = [Index(value = ["name"], unique = true)])
data class Place(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val lat: Double,
    val lon: Double,
    @ColumnInfo(name = "radius_m") val radiusM: Int = 150,
    val source: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)
