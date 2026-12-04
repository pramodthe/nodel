package app.brain2.memory.sources

import android.util.Log
import app.brain2.memory.Brain2Memory
import app.brain2.memory.MemoryIndexDao

/**
 * Moves memory from Brain2's first design, where each note was saved as chat messages in a "note-<id>" conversation, to
 * sources (an edited or deleted note then really forgets what it taught).
 */
object SourceMigration {
    /**
     * If memory still holds notes the old way, empties this user's memory and Brain2's old bookkeeping, once. The next
     * [SourceSync.sync] adds every note again as a source, and learns from it again. Names found so far are kept.
     *
     * @param done Whether the migration already ran (a setting); [markDone] records that it has.
     * @return True if memory was emptied.
     */
    suspend fun run(memory: Brain2Memory, index: MemoryIndexDao, done: Boolean, markDone: () -> Unit): Boolean {
        if (done) return false
        val old = index.noteRows() > 0 ||
            memory.use { m -> m.client.shortTerm.listConversations(Brain2Memory.USER).any { it.sessionId.startsWith("note-") } }
        if (old) {
            memory.use { it.forget(Brain2Memory.USER) }
            index.clearMessages()
            Log.i(SourceSync.TAG, "migration: memory emptied; every note will be added again as a source")
        }
        markDone()
        return old
    }
}
