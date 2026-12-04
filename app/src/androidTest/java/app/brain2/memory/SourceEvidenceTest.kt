package app.brain2.memory

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.brain2.core.data.LedgerDao
import app.brain2.core.data.LedgerItem
import app.brain2.core.privacy.CloudPayload
import app.brain2.core.privacy.ScopeEntity
import app.brain2.memory.sources.SourceItem
import app.brain2.memory.sources.SourceSync
import io.github.pramodthe.relatememory.Memory
import io.github.pramodthe.relatememory.providers.AssistantReply
import io.github.pramodthe.relatememory.providers.ChatMessage
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.Embedder
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sqrt

/**
 * Evidence that memory's sources behave as Brain2 needs, on the phone with a scripted model (no network):
 *
 * 1. a note "I moved to Osaka" ends "user RESIDES_AT Tokyo";
 * 2. editing the move out of that note makes Tokyo current again;
 * 3. deleting a note removes only its facts (what the chat also said stays);
 * 4. an email with author "Anna" adds her facts, never the user's;
 * 5. a name never reaches the cloud model (Brain2's privacy layer);
 * 6. health text never leaves the phone.
 *
 * Each test logs what memory held before and after under the tag "Brain2Evidence".
 */
@RunWith(AndroidJUnit4::class)
class SourceEvidenceTest {
    private val user = Brain2Memory.USER
    private val files = mutableListOf<File>()
    private val opened = mutableListOf<AutoCloseable>()

    @After fun cleanUp() {
        opened.forEach { runCatching { it.close() } }
        files.forEach { it.deleteRecursively() }
    }

    private fun tempFile(): File = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "evidence-${System.nanoTime()}.rl").also { files += it }

    private fun log(case: Int, what: String) = Log.i("Brain2Evidence", "case $case: $what")

    // Facts as "Anna RESIDES_AT Lisbon", with "(ended)" on those no longer true.
    private suspend fun facts(m: Memory) = m.facts(user, includeEnded = true).map { f -> "${f.source} ${f.type} ${f.target}" + if (f.ended != null) " (ended)" else "" }.sorted()

    /** Answers memory's extraction calls from a script: the message's text → the JSON a careful model would write. */
    private class ScriptedChat(private val script: Map<String, String>) : ChatModel {
        override suspend fun complete(messages: List<ChatMessage>, tools: List<JsonObject>?, temperature: Double?): AssistantReply {
            val text = messages.lastOrNull { it.role == "user" }?.content.orEmpty().trim()
            return AssistantReply(script[text] ?: "{}")
        }
    }

    /** A stand-in embedder: words hashed into 32 numbers, so the same words give the same vector. */
    private object WordHash : Embedder {
        override val name = "test:word-hash-32"
        override suspend fun dimensions() = 32
        override suspend fun embedMany(texts: List<String>): List<List<Double>> = texts.map { t ->
            val v = DoubleArray(32) { 0.01 }
            t.lowercase().split(Regex("\\W+")).filter { it.isNotEmpty() }.forEach { w -> v[Math.floorMod(w.hashCode(), 32)] += 1.0 }
            val n = sqrt(v.sumOf { it * it }); v.map { it / n }
        }
    }

    private suspend fun memory(script: Map<String, String>): Memory =
        Memory.open(tempFile().path, llm = ScriptedChat(script), embedder = WordHash).also { opened += it }

    private fun rel(s: String, t: String, o: String, ev: String) = """{"source":"$s","type":"$t","target":"$o","evidence":"$ev"}"""
    private fun ent(n: String, t: String) = """{"name":"$n","type":"$t"}"""

    @Test fun case1_aMoveEndsTheOldHome() = runBlocking {
        val m = memory(mapOf(
            "I live in Tokyo." to """{"entities":[${ent("Tokyo", "LOCATION")}],"relations":[${rel("user", "RESIDES_AT", "Tokyo", "I live in Tokyo")}]}""",
            "I moved to Osaka." to """{"entities":[${ent("Osaka", "LOCATION")}],"relations":[${rel("user", "RESIDES_AT", "Osaka", "I moved to Osaka")}],
                "ended":[${rel("user", "RESIDES_AT", "Tokyo", "I moved to Osaka")}]}""",
        ))
        m.addSource("note-1", "I live in Tokyo.", user, kind = "note")
        log(1, "after note-1 \"I live in Tokyo.\": ${facts(m)}")
        m.addSource("note-2", "I moved to Osaka.", user, kind = "note")
        val after = facts(m)
        log(1, "after note-2 \"I moved to Osaka.\": $after")
        assertTrue(after.contains("user RESIDES_AT Osaka"))
        assertTrue(after.contains("user RESIDES_AT Tokyo (ended)"))
    }

    @Test fun case2_editingTheMoveOutBringsTokyoBack() = runBlocking {
        val m = memory(mapOf(
            "I live in Tokyo." to """{"entities":[${ent("Tokyo", "LOCATION")}],"relations":[${rel("user", "RESIDES_AT", "Tokyo", "I live in Tokyo")}]}""",
            "I moved to Osaka." to """{"entities":[${ent("Osaka", "LOCATION")}],"relations":[${rel("user", "RESIDES_AT", "Osaka", "I moved to Osaka")}],
                "ended":[${rel("user", "RESIDES_AT", "Tokyo", "I moved to Osaka")}]}""",
        ))
        m.addSource("note-1", "I live in Tokyo.", user, kind = "note")
        m.addSource("note-2", "I moved to Osaka.", user, kind = "note")
        log(2, "before the edit: ${facts(m)}")
        val edited = m.addSource("note-2", "Lovely weather today.", user, kind = "note")
        val after = facts(m)
        log(2, "after editing note-2 to \"Lovely weather today.\" (changed=${edited.changed}, forgot ${edited.removed?.factsRemoved} fact(s), " +
            "${edited.removed?.factsRestored} current again): $after")
        assertEquals(listOf("user RESIDES_AT Tokyo"), after)
    }

    @Test fun case3_deletingANoteRemovesOnlyItsFacts() = runBlocking {
        val m = memory(mapOf(
            "My sister Anna lives in Lisbon. Anna recommended the Hotel Avenida." to
                """{"entities":[${ent("Anna", "PERSON")},${ent("Lisbon", "LOCATION")},${ent("Hotel Avenida", "ORGANIZATION")}],
                "relations":[${rel("Anna", "SIBLING_OF", "user", "My sister Anna")},${rel("Anna", "RESIDES_AT", "Lisbon", "Anna lives in Lisbon")},
                ${rel("Anna", "RECOMMENDED", "Hotel Avenida", "Anna recommended the Hotel Avenida")}]}""",
            "Anna lives in Lisbon." to """{"entities":[${ent("Anna", "PERSON")},${ent("Lisbon", "LOCATION")}],"relations":[${rel("Anna", "RESIDES_AT", "Lisbon", "Anna lives in Lisbon")}]}""",
        ))
        m.addSource("note-3", "My sister Anna lives in Lisbon. Anna recommended the Hotel Avenida.", user, kind = "note")
        m.add("Anna lives in Lisbon.", user, sessionId = "chat", extract = true)
        log(3, "note-3 and the chat: ${facts(m)}")
        val removed = m.deleteSource("note-3", user)
        val after = facts(m)
        log(3, "after deleting note-3 (${removed.factsRemoved} fact(s) removed, names gone: ${removed.entitiesRemoved}): $after")
        assertTrue("the chat said it too", after.contains("Anna RESIDES_AT Lisbon"))
        assertFalse("only the note said it", after.any { it.startsWith("Anna RECOMMENDED") })
        assertFalse("only the note said it", after.any { it.startsWith("Anna SIBLING_OF") })
    }

    @Test fun case4_anEmailFromAnnaNeverChangesTheUser() = runBlocking {
        val m = memory(mapOf(
            "I live in Osaka." to """{"entities":[${ent("Osaka", "LOCATION")}],"relations":[${rel("user", "RESIDES_AT", "Osaka", "I live in Osaka")}]}""",
            // A model that gets it wrong: it ends the user's home and gives the user Anna's hobby. Memory must refuse both.
            "I moved to Porto last month. I love hiking." to """{"entities":[${ent("Anna", "PERSON")},${ent("Porto", "LOCATION")}],
                "relations":[${rel("Anna", "RESIDES_AT", "Porto", "I moved to Porto last month")}],
                "ended":[${rel("user", "RESIDES_AT", "Osaka", "I moved to Porto last month")}],
                "preferences":[{"category":"hobby","preference":"loves hiking","evidence":"I love hiking"}]}""",
        ))
        m.addSource("note-4", "I live in Osaka.", user, kind = "note")
        log(4, "the user's own note: ${facts(m)}; preferences ${m.preferences(user).map { it.preference }}")
        m.addSource("gmail:18c2f0", "I moved to Porto last month. I love hiking.", user, kind = "email", title = "Moving!", author = "Anna")
        val after = facts(m)
        val prefs = m.preferences(user).map { it.preference }
        log(4, "after the email from Anna: $after; preferences $prefs")
        assertTrue(after.contains("Anna RESIDES_AT Porto"))
        assertTrue("the user's home is untouched", after.contains("user RESIDES_AT Osaka"))
        assertTrue("Anna's hobby is not the user's", prefs.isEmpty())
    }

    /** Stands in for Gemini Nano and cloud Gemini, and records what each was given. */
    private class Recording : MemoryModels {
        val cloudSent = mutableListOf<String>()
        val phoneSent = mutableListOf<String>()
        override val cloudModel = "fake-cloud"
        override val lastCloudModel = "fake-cloud"
        override suspend fun phoneModelName() = "fake-nano"
        override suspend fun textOnPhone(prompt: String): String { phoneSent += prompt; return "" }
        override suspend fun spotNames(text: String) = SpottedNames(listOf("Anna", "Lisbon").filter { it in text }.map { SpottedName(it, if (it == "Anna") "person" else "place") })
        override suspend fun extractOnPhone(prompt: String): MemExtraction { phoneSent += prompt; return MemExtraction() }
        // Answers like a careful model, using the tokens it was given.
        override suspend fun cloudText(payload: CloudPayload): String {
            cloudSent += payload.text
            val message = payload.text.substringAfterLast("## The message\n").trim()
            val person = Regex("\\[PERSON_\\d+]").find(message)?.value ?: return "{}"
            val place = Regex("\\[PLACE_\\d+]").find(message)?.value ?: return "{}"
            return """{"entities":[{"name":"$person","type":"PERSON"},{"name":"$place","type":"LOCATION"}],
                "relations":[{"source":"$person","type":"RESIDES_AT","target":"$place","evidence":"$person lives in $place"}]}"""
        }
    }

    private class Ledger : LedgerDao {
        val items = mutableListOf<LedgerItem>()
        override suspend fun insert(item: LedgerItem): Long { items += item; return items.size.toLong() }
        override suspend fun finalize(id: Long, status: String, payload: String, responseBytes: Int, model: String) {}
        override suspend fun fail(id: Long, model: String) {}
        override fun observe() = emptyFlow<List<LedgerItem>>()
        override fun observeSentCount() = emptyFlow<Int>()
        override fun observeOnDeviceExtractions() = emptyFlow<Int>()
    }

    private fun kept(models: Recording, ledger: Ledger): Pair<Brain2Memory, SourceSync> {
        val scope = listOf(ScopeEntity(1, "person", "Anna", listOf("Anna")), ScopeEntity(2, "place", "Lisbon", listOf("Lisbon")))
        val names = InMemoryNameBook()
        val model = Brain2ChatModel(models, ledger, scope = { scope }, names = names, where = { Brain2ChatModel.Where.CLOUD })
        val memory = Brain2Memory(tempFile(), model, WordHash)
        return memory to SourceSync(memory, model, names, connectors = emptyList())
    }

    @Test fun case5_namesNeverReachTheCloud() = runBlocking {
        val models = Recording(); val ledger = Ledger()
        val (memory, sources) = kept(models, ledger)
        sources.put(SourceItem("note-5", "My sister Anna lives in Lisbon.", "note"))
        assertEquals(0L, sources.step())
        log(5, "sent to the cloud model: ${models.cloudSent.map { it.substringAfterLast("## The message\n").trim() }}")
        log(5, "the privacy ledger records: ${ledger.items.map { it.payloadText.substringAfterLast("## The message\n").trim() }}")
        val learned = memory.use { m -> facts(m) }
        log(5, "memory learned, with the names put back on the phone: $learned")
        assertTrue(models.cloudSent.isNotEmpty())
        models.cloudSent.forEach { assertFalse(it, "Anna" in it || "Lisbon" in it) }
        assertTrue(learned.contains("Anna RESIDES_AT Lisbon"))
        memory.onBackground()
    }

    @Test fun case6_healthTextNeverLeavesThePhone() = runBlocking {
        val models = Recording(); val ledger = Ledger()
        val (memory, sources) = kept(models, ledger)
        sources.put(SourceItem("note-6", "Rx: Zolvex 50 mg each morning with food.", "note", onPhoneOnly = true))
        assertEquals(0L, sources.step())
        log(6, "calls to the cloud model: ${models.cloudSent.size}; ledger entries: ${ledger.items.size}; " +
            "learned on the phone from: ${models.phoneSent.map { it.substringAfterLast("## The message\n").trim() }}")
        assertTrue(models.cloudSent.isEmpty())
        assertTrue(ledger.items.isEmpty())
        assertTrue(models.phoneSent.any { "Zolvex" in it })
        memory.onBackground()
    }
}
