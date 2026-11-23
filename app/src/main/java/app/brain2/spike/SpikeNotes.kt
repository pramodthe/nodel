package app.brain2.spike

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable data class SpikeNote(val id: String, val date: String, val kind: String, val text: String)

/** The bundled Maya test notes (assets/spike/notes.jsonl). */
object SpikeNotes {
    fun load(context: Context): List<SpikeNote> =
        context.assets.open("spike/notes.jsonl").bufferedReader().readLines()
            .filter { it.isNotBlank() }
            .map { Json.decodeFromString(SpikeNote.serializer(), it) }
}
