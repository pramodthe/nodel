package app.nodel.demo

import android.content.Context
import app.nodel.AppGraph
import app.nodel.core.data.Note
import app.nodel.demo.DemoNotes
import java.time.LocalDate

/**
 * Loads Maya's synthetic diary (testdata/maya) as real notes so judges can try Nodel without typing
 * (R24). The notes go through the normal pipeline — extraction still happens on-device.
 */
object DemoMemoryLoader {
    suspend fun load(context: Context, graph: AppGraph): Int {
        // Idempotent: adds only the demo notes that are not already present (matched by text).
        val notes = DemoNotes.load(context).filter { graph.db.notes().idWithText(it.text.trim()) == null }
        notes.forEach { n ->
            val kind = if (n.kind == "voice") Note.Kind.VOICE else Note.Kind.TEXT   // photo notes arrive with OCR on Day 5
            graph.notes.addText(n.text, LocalDate.parse(n.date), kind = kind)
        }
        return notes.size
    }
}
