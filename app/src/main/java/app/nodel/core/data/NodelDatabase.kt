package app.nodel.core.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        Note::class, NoteFts::class, Chunk::class, Embedding::class,
        ActionItem::class, Reminder::class, AuditLog::class, Job::class, LedgerItem::class, NoteDoc::class,
        HealthProfile::class, FoodEntry::class, WeightEntry::class, ActivityDay::class, Outcome::class, Goal::class, Place::class,
    ],
    version = 9,
    exportSchema = true,
    autoMigrations = [
        androidx.room.AutoMigration(from = 1, to = 2),  // v2: Relation table (context graph) — keeps user data
        androidx.room.AutoMigration(from = 2, to = 3),  // v3: NoteDoc (document types and details) — keeps user data
        androidx.room.AutoMigration(from = 3, to = 4),  // v4: health profile, food, weight, activity — keeps user data
        // v5: Nodel's own fact tables are gone (long-term memory holds entities and facts now) — keeps notes and the rest
        androidx.room.AutoMigration(from = 4, to = 5, spec = NodelDatabase.DropOwnFacts::class),
        androidx.room.AutoMigration(from = 5, to = 6),  // v6: Outcome (follow-ups' answers) — keeps user data
        androidx.room.AutoMigration(from = 6, to = 7),  // v7: Action.done_at (when a to-do was ticked) — keeps user data
        androidx.room.AutoMigration(from = 7, to = 8),  // v8: Goal (the user's goals) — keeps user data
        androidx.room.AutoMigration(from = 8, to = 9),  // v9: Place (where the user's places are) — keeps user data
    ],
)
abstract class NodelDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun chunks(): ChunkDao
    abstract fun embeddings(): EmbeddingDao
    abstract fun jobs(): JobDao
    abstract fun retrieval(): RetrievalDao
    abstract fun ledger(): LedgerDao
    abstract fun actions(): ActionDao
    abstract fun audit(): AuditDao
    abstract fun noteEdits(): NoteEditDao
    abstract fun docs(): DocDao
    abstract fun health(): HealthDao
    abstract fun outcomes(): OutcomeDao
    abstract fun goals(): GoalDao
    abstract fun places(): PlaceDao

    /** v4 to v5: drops the tables Nodel's own extraction wrote, and the vectors of those facts. Notes stay. */
    @androidx.room.DeleteTable.Entries(
        androidx.room.DeleteTable(tableName = "Entity"), androidx.room.DeleteTable(tableName = "EntityAlias"),
        androidx.room.DeleteTable(tableName = "MergeDecision"), androidx.room.DeleteTable(tableName = "Fact"),
        androidx.room.DeleteTable(tableName = "FactEntity"), androidx.room.DeleteTable(tableName = "FactLink"),
        androidx.room.DeleteTable(tableName = "Evidence"), androidx.room.DeleteTable(tableName = "FeedbackRule"),
        androidx.room.DeleteTable(tableName = "Relation"),
    )
    class DropOwnFacts : androidx.room.migration.AutoMigrationSpec {
        override fun onPostMigrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("DELETE FROM Embedding WHERE owner_kind = 'fact'")
        }
    }

    companion object {
        fun create(context: Context): NodelDatabase =
            Room.databaseBuilder(context, NodelDatabase::class.java, "nodel.db")
                // Pre-release: schema changes wipe local data. Replace with migrations before any public build.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()

        fun inMemory(context: Context): NodelDatabase =
            Room.inMemoryDatabaseBuilder(context, NodelDatabase::class.java).build()
    }
}
