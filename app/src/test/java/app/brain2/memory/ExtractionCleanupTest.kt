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

class ExtractionQuoteChecksTest {
    private fun relations(answer: String) = Json.parseToJsonElement(ExtractionCleanup.clean(answer)).jsonObject["relations"]!!.jsonArray
        .map { it.jsonObject.let { o -> "${o["source"]!!.jsonPrimitive.content} ${o["type"]!!.jsonPrimitive.content} ${o["target"]!!.jsonPrimitive.content}" } }

    @Test fun aNegatedQuoteDoesNotMakeAFact() {
        val out = relations("""{"entities":[{"name":"Microsoft","type":"ORGANIZATION"},{"name":"Raj","type":"PERSON"},{"name":"Infosys","type":"ORGANIZATION"}],
            "relations":[{"source":"user","type":"EMPLOYED_BY","target":"Microsoft","evidence":"I never worked at Microsoft"},
                         {"source":"Raj","type":"EMPLOYED_BY","target":"Infosys","evidence":"My friend Raj works at Infosys"}]}""")
        assertEquals(listOf("Raj EMPLOYED_BY Infosys"), out)
    }

    @Test fun onlyTheClauseWithTheTargetCounts() {
        val out = relations("""{"entities":[{"name":"Tokyo","type":"LOCATION"},{"name":"Japan","type":"LOCATION"},{"name":"USA","type":"LOCATION"}],
            "relations":[{"source":"Tokyo","type":"LOCATED_IN","target":"Japan","evidence":"Tokyo is not in the USA, it's in Japan"},
                         {"source":"Tokyo","type":"LOCATED_IN","target":"USA","evidence":"Tokyo is not in the USA, it's in Japan"}]}""")
        assertEquals(listOf("Tokyo LOCATED_IN Japan"), out)
    }

    @Test fun someoneElsesActionIsNotTheUsers() {
        val out = relations("""{"entities":[{"name":"Anna","type":"PERSON"},{"name":"Hotel Granvia","type":"LOCATION"}],
            "relations":[{"source":"user","type":"RECOMMENDED","target":"Hotel Granvia","evidence":"Anna recommended Hotel Granvia"},
                         {"source":"user","type":"SIBLING_OF","target":"Anna","evidence":"My sister Anna"},
                         {"source":"user","type":"VISITED","target":"Hotel Granvia","evidence":"Anna and I stayed at Hotel Granvia"}]}""")
        assertEquals(listOf("user SIBLING_OF Anna", "user VISITED Hotel Granvia"), out)
    }

    @Test fun endedFactsKeepTheirNoLonger() {
        val answer = """{"entities":[],"relations":[],"ended":[{"source":"user","type":"EMPLOYED_BY","target":"Acme","evidence":"I no longer work at Acme"}]}"""
        assertEquals(1, Json.parseToJsonElement(ExtractionCleanup.clean(answer)).jsonObject["ended"]!!.jsonArray.size)
    }
}
