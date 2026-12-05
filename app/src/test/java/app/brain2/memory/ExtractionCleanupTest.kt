package app.brain2.memory

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionCleanupTest {
    private fun parse(s: String) = Json.parseToJsonElement(s).jsonObject
    private fun names(o: JsonObject, key: String, field: String) = (o[key] as JsonArray).map { it.jsonObject[field]!!.jsonPrimitive.content }

    @Test fun pronounAliasesAreDroppedAndRealOnesKept() {
        // What Qwen stored for Priya on the reference phone: "Priya: your she, her".
        val out = parse(ExtractionCleanup.clean("""{"entities":[{"name":"Priya","type":"PERSON","aliases":["she","Her","best friend"]}],"relations":[]}"""))
        val aliases = out["entities"]!!.jsonArray[0].jsonObject["aliases"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("best friend"), aliases)
    }

    @Test fun aPronounEntityGoesWithTheFactsThatUseIt() {
        val out = parse(ExtractionCleanup.clean("""{"entities":[{"name":"Anna","type":"PERSON"},{"name":"she","type":"PERSON"}],
            "relations":[{"source":"she","type":"KNOWS","target":"Anna","evidence":"she knows Anna"},
                         {"source":"user","type":"SIBLING_OF","target":"Anna","evidence":"my sister Anna"}],
            "ended":[{"source":"She","type":"RESIDES_AT","target":"Hove","evidence":"she moved"}]}"""))
        assertEquals(listOf("Anna"), names(out, "entities", "name"))
        assertEquals(listOf("user"), names(out, "relations", "source"))
        assertTrue((out["ended"] as JsonArray).isEmpty())
    }

    @Test fun aCleanAnswerAndOtherFieldsComeBackUnchanged() {
        val clean = """{"entities":[{"name":"Anna","type":"PERSON","aliases":["sister"]}],"relations":[],"extra":{"kept":true}}"""
        assertEquals(clean, ExtractionCleanup.clean(clean))
        val withPronoun = """{"entities":[{"name":"Anna","type":"PERSON","aliases":["her"]}],"extra":{"kept":true}}"""
        assertEquals("true", parse(ExtractionCleanup.clean(withPronoun))["extra"]!!.jsonObject["kept"]!!.jsonPrimitive.content)
    }

    @Test fun somethingThatIsNotJsonIsLeftAlone() {
        assertEquals("not json", ExtractionCleanup.clean("not json"))
    }
}
