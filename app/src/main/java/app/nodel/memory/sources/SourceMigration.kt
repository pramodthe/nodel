package app.nodel.memory.sources

import android.util.Log
import app.nodel.memory.NodelMemory
import app.nodel.memory.MemoryIndexDao

/**
 * Moves memory from Nodel's first design, where each note was saved as chat messages in a "note-<id>" conversation, to
 * sources (an edited or deleted note then really forgets what it taught).
 */
object SourceMigration {
    /**
     * If memory still holds notes the old way, empties this user's memory and Nodel's old bookkeeping, once. The next
     * [SourceSync.sync] adds every note again as a source, and learns from it again. Names found so far are kept.
     *
     * @param done Whether the migration already ran (a setting); [markDone] records that it has.
     * @return True if memory was emptied.
     */
    suspend fun run(memory: NodelMemory, index: MemoryIndexDao, done: Boolean, markDone: () -> Unit): Boolean {
        if (done) return false
        val old = index.noteRows() > 0 ||
            memory.use { m -> m.client.shortTerm.listConversations(NodelMemory.USER).any { it.sessionId.startsWith("note-") } }
        if (old) {
            memory.use { it.forget(NodelMemory.USER) }
            index.clearMessages()
            Log.i(SourceSync.TAG, "migration: memory emptied; every note will be added again as a source")
        }
        markDone()
        return old
    }
}
