package app.brain2.memory

import android.content.Context
import android.util.Log
import io.github.pramodthe.relatememory.ontology.Ontology
import io.github.pramodthe.relatememory.ontology.parseOntology

/**
 * Brain2's ontology: what memory may store. It is relate-memory's "personal" ontology plus what a second brain needs to
 * know about the user themself (their name, work, field, studies, interests and goals), so "I'm an engineer" or "my
 * dream is to work for Google" become facts. The file is `assets/memory/brain2-ontology.yaml`.
 */
object Brain2Ontology {
    const val ASSET = "memory/brain2-ontology.yaml"

    /**
     * Returns Brain2's ontology, read from the app's assets.
     *
     * @return The ontology; null if the file can't be read or parsed (then memory uses the library's own).
     */
    fun load(context: Context): Ontology? = runCatching { parse(context.assets.open(ASSET).bufferedReader().use { it.readText() }) }
        .onFailure { Log.e(Brain2Memory.TAG, "Brain2's ontology couldn't be read; memory uses the library's, without the user's work and goals", it) }
        .getOrNull()?.also { o -> o.validate().takeIf { it.isNotEmpty() }?.let { Log.e(Brain2Memory.TAG, "Brain2's ontology has problems: ${it.joinToString()}") } }

    /** Returns the ontology in [yaml]. Throws if it isn't a valid ontology. */
    fun parse(yaml: String): Ontology = parseOntology(yaml)
}
