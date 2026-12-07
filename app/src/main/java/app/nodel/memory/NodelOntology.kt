package app.nodel.memory

import android.content.Context
import android.util.Log
import io.github.pramodthe.relatememory.ontology.Ontology
import io.github.pramodthe.relatememory.ontology.parseOntology

/**
 * Nodel's ontology: what memory may store. It is relate-memory's "personal" ontology plus what a second brain needs to
 * know about the user themself (their name, work, field, studies, interests and goals), so "I'm an engineer" or "my
 * dream is to work for Google" become facts. The file is `assets/memory/nodel-ontology.yaml`.
 */
object NodelOntology {
    const val ASSET = "memory/nodel-ontology.yaml"

    /**
     * Returns Nodel's ontology, read from the app's assets.
     *
     * @return The ontology; null if the file can't be read or parsed (then memory uses the library's own).
     */
    fun load(context: Context): Ontology? = runCatching { parse(context.assets.open(ASSET).bufferedReader().use { it.readText() }) }
        .onFailure { Log.e(NodelMemory.TAG, "Nodel's ontology couldn't be read; memory uses the library's, without the user's work and goals", it) }
        .getOrNull()?.also { o -> o.validate().takeIf { it.isNotEmpty() }?.let { Log.e(NodelMemory.TAG, "Nodel's ontology has problems: ${it.joinToString()}") } }

    /** Returns the ontology in [yaml]. Throws if it isn't a valid ontology. */
    fun parse(yaml: String): Ontology = parseOntology(yaml)
}
