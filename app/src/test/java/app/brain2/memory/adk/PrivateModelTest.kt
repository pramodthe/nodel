package app.brain2.memory.adk

import app.brain2.core.data.LedgerDao
import app.brain2.core.data.LedgerItem
import app.brain2.core.privacy.ScopeEntity
import app.brain2.memory.HealthGuard
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionCall
import com.google.adk.kt.types.FunctionResponse
import com.google.adk.kt.types.GenerateContentConfig
import com.google.adk.kt.types.Part
import io.github.pramodthe.relatememory.providers.LLMException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The ADK memory agent's privacy wrapper: what reaches the cloud model, and what comes back. */
class PrivateModelTest {
    private val scope = listOf(ScopeEntity(1, "person", "Anna", listOf("Anna")), ScopeEntity(2, "place", "Tokyo", listOf("Tokyo")))
    private val guard = HealthGuard(listOf("Rx: Zolvex 50 mg"), listOf("Zolvex"))

    /** A model that records the request it is given and answers with [reply]. */
    private class Fake(private val reply: LlmResponse?, private val error: Exception? = null) : Model {
        override val name = "fake-model"
        val seen = mutableListOf<LlmRequest>()
        override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> {
            seen += request
            error?.let { throw it }
            return reply?.let { flowOf(it) } ?: emptyFlow()
        }
    }

    private class Ledger : LedgerDao {
        val items = mutableListOf<LedgerItem>(); val finished = mutableListOf<String>()
        override suspend fun insert(item: LedgerItem): Long { items += item; return items.size.toLong() }
        override suspend fun finalize(id: Long, status: String, payload: String, responseBytes: Int, model: String) { finished += status }
        override suspend fun fail(id: Long, model: String) { finished += "failed" }
        override fun observe() = emptyFlow<List<LedgerItem>>()
        override fun observeSentCount() = emptyFlow<Int>()
        override fun observeOnDeviceExtractions() = emptyFlow<Int>()
    }

    private fun request() = LlmRequest(
        contents = listOf(
            Content(role = "user", parts = listOf(Part(text = "Where does Anna live?"))),
            Content(role = "model", parts = listOf(Part(functionCall = FunctionCall("get_entity_relations", mapOf("name" to "Anna"))))),
            Content(role = "user", parts = listOf(Part(functionResponse = FunctionResponse("get_entity_relations",
                mapOf("result" to "Anna LIVES_IN Tokyo\nRx: Zolvex 50 mg"))))),
        ),
        config = GenerateContentConfig(systemInstruction = Content(parts = listOf(Part(text = "Memory: Anna is your sister. She takes Zolvex.")))),
    )

    @Test fun namesAndHealthLinesNeverReachTheModel() = runBlocking {
        val fake = Fake(LlmResponse(content = Content(role = "model", parts = listOf(Part(text = "She lives in [PLACE_1].")))))
        val ledger = Ledger()
        PrivateModel(listOf(fake), ledger, { scope }, guard, log = {}).generateContent(request()).toList()
        val sent = fake.seen.single().toString()
        listOf("Anna", "Tokyo", "Zolvex").forEach { assertFalse("$it reached the model: $sent", it in sent) }
        assertTrue("tokens stand in for the names", "[PERSON_1]" in sent && "[PLACE_1]" in sent)
        assertEquals("one ledger entry, then sent", 1, ledger.items.size); assertEquals(listOf("sent"), ledger.finished)
        assertFalse("the ledger shows what was sent, without names", "Anna" in ledger.items.single().payloadText)
    }

    @Test fun namesComeBackInTheAnswerAndInToolArguments() = runBlocking {
        val call = Part(functionCall = FunctionCall("get_entity_relations", mapOf("name" to "[PERSON_1]", "all" to listOf("[PLACE_1]"))))
        val fake = Fake(LlmResponse(content = Content(role = "model", parts = listOf(Part(text = "[PERSON_1] lives in [PLACE_1]."), call))))
        val out = PrivateModel(listOf(fake), Ledger(), { scope }, guard, log = {}).generateContent(request()).toList().single()
        assertEquals("Anna lives in Tokyo.", out.content!!.parts[0].text)
        assertEquals(mapOf("name" to "Anna", "all" to listOf("Tokyo")), out.content!!.parts[1].functionCall!!.args)
    }

    @Test fun anOverloadedModelHandsOverToTheFallback() = runBlocking {
        val busy = Fake(null, RuntimeException("503 The model is overloaded"))
        val spare = Fake(LlmResponse(content = Content(role = "model", parts = listOf(Part(text = "ok")))))
        val ledger = Ledger()
        val out = PrivateModel(listOf(busy, spare), ledger, { scope }, guard, log = {}).generateContent(request()).toList()
        assertEquals("ok", out.single().content!!.parts.single().text); assertEquals(listOf("sent"), ledger.finished)
    }

    @Test fun anotherFailureIsNotRetriedAndIsLogged() = runBlocking {
        val broken = Fake(null, RuntimeException("400 bad request")); val spare = Fake(null)
        val ledger = Ledger()
        try { PrivateModel(listOf(broken, spare), ledger, { scope }, guard, log = {}).generateContent(request()).toList(); fail("expected a failure") }
        catch (e: LLMException) { assertTrue(e.message!!.contains("400")) }
        assertTrue("the fallback isn't tried", spare.seen.isEmpty()); assertEquals(listOf("failed"), ledger.finished)
    }

    @Test fun aPartThatFailsTheLeakChecksStopsTheRequest() = runBlocking {
        val fake = Fake(null); val ledger = Ledger()
        val huge = request().copy(contents = listOf(Content(role = "user", parts = listOf(Part(text = "x".repeat(30_000))))))
        try { PrivateModel(listOf(fake), ledger, { scope }, guard, log = {}).generateContent(huge).toList(); fail("expected it to be blocked") }
        catch (e: LLMException) { assertTrue(e.message!!.startsWith("Brain2 stopped this")) }
        assertTrue("nothing was sent", fake.seen.isEmpty()); assertEquals("blocked", ledger.items.single().status)
    }
}
