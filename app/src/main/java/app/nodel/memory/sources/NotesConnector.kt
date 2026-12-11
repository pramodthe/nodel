package app.nodel.memory.sources

import app.nodel.core.data.NodelDatabase
import app.nodel.core.data.Note
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * The user's notes and documents, for memory: every note that is not in the trash, with its final text (typed, a voice
 * transcript, or the words read from a photo or a PDF).
 *
 * A note the document reader recognised (a receipt, a letter, a prescription) is a "document", named by the reader;
 * anything else is a "note". A note about health is learned on the phone only.
 */
class NotesConnector(private val db: NodelDatabase) : Connector {
    override val prefix = PREFIX

    override suspend fun items(): List<SourceItem> = db.retrieval().liveNotes().mapNotNull { item(it) }

    /**
     * Returns a note as a source item.
     *
     * @param note The note, with its final text.
     * @return The item; null if the note is in the trash or has no words to learn from.
     */
    suspend fun item(note: Note): SourceItem? {
        val text = learnable(note.text).trim()
        if (note.trashedAt != null || text.length < 3 || text == NO_SPEECH) return null
        val doc = db.docs().get(note.id)
        val document = doc != null || note.kind == Note.Kind.DOCUMENT
        return SourceItem(
            id = idOf(note.id),
            text = text,
            kind = if (document) "document" else "note",
            title = doc?.title?.takeIf { it.isNotBlank() } ?: note.title?.takeIf { it.isNotBlank() }
                ?: note.mediaPath?.substringAfterLast('/')?.takeIf { document } ?: firstLine(text),
            createdAt = printedOn(doc, note) ?: writtenAt(note),
            docType = doc?.type,
        )
    }

    companion object {
        const val PREFIX = "note-"
        private const val NO_SPEECH = "(no speech detected)"

        // A line saying the document is a sample: "SAMPLE REPORT - fictional data made for the Maya demo. Not a real
        // patient.", "Sample for demonstration only.". Learned, it became an event, "Maya demo", that involved every
        // lab result. The line stays on the document; memory doesn't learn it.
        private val SAMPLE_LINE = Regex("(?im)^[^\\n]*(?:\\bsample\\b[^\\n]*\\b(?:demo|demonstration|fictional|not a real)\\b|" +
            "\\bfictional data\\b|\\bnot a real (?:patient|person|customer)\\b|\\bfor demonstration only\\b)[^\\n]*(?:\\n|$)")

        /** [text] without the lines that say it is a sample, which say nothing about the user (see [SAMPLE_LINE]). */
        fun learnable(text: String): String = SAMPLE_LINE.replace(text, "")

        /** The source id of a note, e.g. "note-42". */
        fun idOf(noteId: Long) = "$PREFIX$noteId"

        /** The note a source id belongs to, e.g. 42 for "note-42"; null for any other source. */
        fun noteOf(sourceId: String): Long? = sourceId.removePrefix(PREFIX).takeIf { it != sourceId }?.toLongOrNull()

        /**
         * When a note was written: the moment it was made, or noon of the day it is dated if the user dated it
         * another day (a note back-dated to Monday tells memory about Monday).
         */
        /**
         * A document's own day, as printed on it (a receipt of 14 November photographed on the 20th): its facts are true
         * from then, not from the day it was added. Null without one, or when it is after the day the document was added
         * (a ticket's travel day, an appointment's day: not when the document was made).
         */
        fun printedOn(doc: app.nodel.core.data.NoteDoc?, note: Note, zone: ZoneId = ZoneId.systemDefault()): OffsetDateTime? {
            val printed = doc?.docDate?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return null
            val added = runCatching { LocalDate.parse(note.noteDate.take(10)) }.getOrNull() ?: return null
            return printed.takeIf { !it.isAfter(added) }?.atTime(12, 0)?.atZone(zone)?.toOffsetDateTime()
        }

        fun writtenAt(note: Note, zone: ZoneId = ZoneId.systemDefault()): OffsetDateTime {
            val made = Instant.ofEpochMilli(note.createdAt).atZone(zone)
            val day = runCatching { LocalDate.parse(note.noteDate.take(10)) }.getOrNull()
            return if (day == null || day == made.toLocalDate()) made.toOffsetDateTime() else day.atTime(12, 0).atZone(zone).toOffsetDateTime()
        }

        // A plain note's name: its first line, cut at a word to about 60 characters.
        private fun firstLine(text: String): String {
            val line = text.lineSequence().first().trim()
            return if (line.length <= 60) line else line.take(60).substringBeforeLast(' ').trimEnd(',', ';', ':') + "…"
        }
    }
}
