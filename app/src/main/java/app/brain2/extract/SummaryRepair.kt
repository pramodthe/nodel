package app.brain2.extract

import app.brain2.data.Brain2Database

/**
 * Repairs facts stored before the validator's script check: a summary (or reason) written in a writing system the
 * note never uses is replaced by the user's own quote. Cheap; runs at start-up and returns the notes it changed.
 */
object SummaryRepair {
    suspend fun run(db: Brain2Database): Set<Long> {
        val changed = HashSet<Long>()
        for (f in db.graph().factTexts()) {
            val badSummary = Validator.foreignScript(f.summary, f.noteText)
            val badReason = f.reason != null && Validator.foreignScript(f.reason, f.noteText)
            if (!badSummary && !badReason) continue
            db.graph().setSummary(f.factId, if (badSummary) f.quote.trim().take(200) else f.summary, if (badReason) null else f.reason)
            changed += f.noteId
        }
        return changed
    }
}
