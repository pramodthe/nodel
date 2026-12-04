package app.brain2.memory

import app.brain2.core.privacy.NameSpotter
import java.util.concurrent.ConcurrentHashMap

/** The names found in the user's words so far; all of them are hidden in every cloud request. */
interface NameBook {
    /** Returns every remembered name. Empty if none yet. */
    suspend fun all(): List<NameSpotter.Name>

    /** Remembers [names], e.g. listOf(Name("Anna", "person")); a name already known keeps its first type. */
    suspend fun add(names: List<NameSpotter.Name>)
}

/**
 * The book's names as entities to hide in a cloud request, longest name first. Each is tidied first (see
 * NameSpotter.tidy): ordinary words learned by mistake ("in", "Hi") are left out, and so is a single role or kind
 * ("manager", "museum"). Empty if the book is empty.
 */
suspend fun NameBook.scope(): List<app.brain2.core.privacy.ScopeEntity> = all()
    // Tidied as they are read, so names an older, looser rule stored ("Called Daniel") are hidden as "Daniel".
    .mapNotNull { n -> NameSpotter.tidy(n.text, n.type)?.let { n.copy(text = it) } }
    // A role or kind stored as a name ("manager", "museum") would hide that word everywhere as a token of its own, so
    // the cloud could no longer tie "the museum" to the museum it knows.
    .filterNot { ' ' !in it.text && app.brain2.core.privacy.Redactor.isGeneric(it.text) }
    // Nor a country (see Countries): "Which country do I live in?" needs it, and it says little about the user.
    .filterNot { app.brain2.core.privacy.Countries.isCountry(it.text) }
    .distinctBy { it.text.lowercase() }
    .sortedByDescending { it.text.length }
    .mapIndexed { i, n -> app.brain2.core.privacy.ScopeEntity(id = -1L - i, type = n.type, canonical = n.text, aliases = listOf(n.text)) }

/** A name book that lasts as long as the object: for tests and throwaway runs. */
class InMemoryNameBook : NameBook {
    private val names = ConcurrentHashMap<String, NameSpotter.Name>()
    override suspend fun all(): List<NameSpotter.Name> = names.values.toList()
    override suspend fun add(names: List<NameSpotter.Name>) { names.forEach { this.names.putIfAbsent(it.text.lowercase(), it) } }
}

/** The app's name book, kept on the phone in `memory-index.db`, so names stay hidden after a restart. */
class StoredNameBook(private val dao: MemoryIndexDao) : NameBook {
    override suspend fun all(): List<NameSpotter.Name> = dao.names().map { NameSpotter.Name(it.text, it.type) }
    override suspend fun add(names: List<NameSpotter.Name>) {
        val names = names.mapNotNull { n -> NameSpotter.tidy(n.text, n.type)?.let { n.copy(text = it) } }
        if (names.isEmpty()) return
        val now = System.currentTimeMillis()
        dao.addNames(names.map { KnownName(it.text.lowercase(), it.text, it.type, now) })
    }
}
