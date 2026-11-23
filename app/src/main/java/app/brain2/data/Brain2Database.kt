package app.brain2.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        Note::class, NoteFts::class, Chunk::class, Embedding::class,
        GraphEntity::class, EntityAlias::class, MergeDecision::class,
        Fact::class, FactEntity::class, FactLink::class, Evidence::class, FeedbackRule::class,
        ActionItem::class, Reminder::class, AuditLog::class, Job::class, LedgerItem::class, Relation::class, NoteDoc::class,
    ],
    version = 3,
    exportSchema = true,
    autoMigrations = [
        androidx.room.AutoMigration(from = 1, to = 2),  // v2: Relation table (context graph) — keeps user data
        androidx.room.AutoMigration(from = 2, to = 3),  // v3: NoteDoc (document types and details) — keeps user data
    ],
)
abstract class Brain2Database : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun graph(): GraphDao
    abstract fun chunks(): ChunkDao
    abstract fun embeddings(): EmbeddingDao
    abstract fun jobs(): JobDao
    abstract fun retrieval(): RetrievalDao
    abstract fun ledger(): LedgerDao
    abstract fun actions(): ActionDao
    abstract fun audit(): AuditDao
    abstract fun noteEdits(): NoteEditDao
    abstract fun memory(): MemoryDao
    abstract fun docs(): DocDao

    companion object {
        fun create(context: Context): Brain2Database =
            Room.databaseBuilder(context, Brain2Database::class.java, "brain2.db")
                // Pre-release: schema changes wipe local data. Replace with migrations before any public build.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()

        fun inMemory(context: Context): Brain2Database =
            Room.inMemoryDatabaseBuilder(context, Brain2Database::class.java).build()
    }
}
