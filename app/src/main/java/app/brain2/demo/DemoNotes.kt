package app.brain2.demo

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable data class SpikeNote(val id: String, val date: String, val kind: String, val text: String)

/** The bundled notes of Maya, the demo persona (assets/spike/notes.jsonl): the demo memory and the benchmarks read them. */
object DemoNotes {
    fun load(context: Context): List<SpikeNote> =
        context.assets.open("spike/notes.jsonl").bufferedReader().readLines()
            .filter { it.isNotBlank() }
            .map { Json.decodeFromString(SpikeNote.serializer(), it) }
}
