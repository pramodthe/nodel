package app.brain2.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SchemaTest {
    private val g = Schema.grammar(Extraction.serializer().descriptor)

    @Test fun grammarHasFixedKeysInOrder() {
        val root = g.lines().first { it.startsWith("o-extraction ::=") }
        val keys = listOf("entities", "facts", "relations").map { root.indexOf("\\\"$it\\\"") }
        assertTrue("all keys present: $root", keys.all { it >= 0 })
        assertEquals("keys in declared order", keys.sorted(), keys)
    }

    @Test fun oneOfGuidesBecomeEnums() {
        val fact = g.lines().first { it.startsWith("o-xfact ::=") }
        listOf("Event", "Decision", "Commitment", "Instruction", "Feeling", "Observation", "Purchase").forEach {
            assertTrue("fact type $it is an alternative", fact.contains("\"\\\"$it\\\"\""))
        }
        val device = Schema.grammar(DeviceIntent.serializer().descriptor)
        assertTrue(device.contains("\"\\\"turn_on_flashlight\\\"\"") && device.contains("\"\\\"none\\\"\""))
        // A guide that doesn't start with "One of:" stays a free string.
        assertFalse(device.contains("\"\\\"open_settings:"))
    }

    @Test fun nullableFieldsAdmitNull() {
        val entity = g.lines().first { it.startsWith("o-xentity ::=") }
        assertTrue(entity.contains("( str | \"null\" )"))
    }

    @Test fun decodeToleratesSurroundingText() {
        val e = Schema.decode(Extraction.serializer(),
            """noise {"entities":[{"name":"Sam","type":"Person","relationship":null}],"facts":[],"relations":[]} trailing""")
        assertEquals("Sam", e.entities.single().name)
    }

    @Test fun instructionsListEveryField() {
        val text = Schema.instructions(Extraction.serializer().descriptor)
        listOf("\"entities\"", "\"facts\"", "\"quote\"", "\"predicate\"").forEach { assertTrue("mentions $it", text.contains(it)) }
    }

    @Test fun compactJsonWithOmittedFieldsMatches() {
        val ok = """{"entities":[{"name":"Tom","type":"Person"}],"facts":[{"type":"Commitment","summary":"Call Tom","entities":["Tom"],""" +
            """"quote":"call Tom","due":"Friday","confidence":"high"}],"relations":[]}"""
        assertTrue(Gbnf.matches(g, ok))
        assertEquals("Friday", Schema.decode(Extraction.serializer(), ok).facts.single().due)
        // null is still accepted for a field the model starts writing; one space after a separator is fine
        assertTrue(Gbnf.matches(g, """{"entities": [], "facts": [{"type": "Event", "summary": "Ran", "entities": [], "quote": "ran", "date": null, "confidence": "high"}], "relations": []}"""))
        // required keys can't be dropped, and keys can't be reordered
        assertFalse(Gbnf.matches(g, """{"entities":[],"facts":[{"type":"Event","quote":"ran"}],"relations":[]}"""))
        assertFalse(Gbnf.matches(g, """{"entities":[],"facts":[{"type":"Event","summary":"Ran","entities":[],"quote":"ran","reason":"x","due":"y","confidence":"high"}],"relations":[]}"""))
        assertFalse("facts needs one item", Gbnf.matches(g, """{"entities":[],"facts":[],"relations":[]}"""))
    }

    @Test fun prettyPrintingIsNotAllowed() {
        assertFalse(Gbnf.matches(g, "{\n  \"entities\": [],\n  \"facts\": [{\"type\":\"Event\",\"summary\":\"Ran\",\"quote\":\"ran\"}],\n  \"relations\": []\n}"))
    }

    @Test fun leadingOptionalFieldsCanAllBeOmitted() {
        val r = Schema.grammar(ReceiptFields.serializer().descriptor)
        assertTrue(Gbnf.matches(r, """{"caption":"Lunch"}"""))
        assertTrue(Gbnf.matches(r, """{"merchant":"Tesco","total":"£12","caption":"Lunch"}"""))
        assertFalse("no comma before the first written field", Gbnf.matches(r, """{,"caption":"Lunch"}"""))
        val q = Schema.grammar(AgentCall.serializer().descriptor)
        assertTrue(Gbnf.matches(q, """{"tool":"none"}"""))
    }

    @Test fun instructionsMarkOptionalFields() {
        val text = Schema.instructions(Extraction.serializer().descriptor)
        assertTrue(text.contains("\"due\" (string, optional)"))
        assertTrue(text.contains("compactly on one line"))
    }

    @Test fun minItemsMakesAListNonEmpty() {
        val root = g.lines().first { it.startsWith("o-extraction ::=") }
        val facts = root.substring(root.indexOf("\\\"facts\\\""))
        assertFalse("facts list has no optional group", facts.substringBefore("\\\"relations").contains("( o-xfact ( \",\" ws o-xfact )* )?"))
        assertTrue("entities may still be empty", root.contains("( o-xentity ( \",\" ws o-xentity )* )?"))
    }
}

/** Test-only GBNF matcher: our grammars aren't recursive, so each expands into one regular expression. */
private object Gbnf {
    fun matches(grammar: String, text: String) = Regex(toRegex(grammar)).matches(text)

    fun toRegex(grammar: String): String {
        val rules = grammar.lines().filter { "::=" in it }.associate { it.substringBefore("::=").trim() to it.substringAfter("::=").trim() }
        val memo = HashMap<String, String>()
        fun expand(name: String): String = memo.getOrPut(name) { convert(rules.getValue(name), ::expand) }
        return expand("root")
    }

    private fun convert(body: String, expand: (String) -> String): String {
        val out = StringBuilder(); var i = 0
        while (i < body.length) {
            val c = body[i]
            when {
                c == '"' -> {
                    val lit = StringBuilder(); i++
                    while (body[i] != '"') { if (body[i] == '\\') i++; lit.append(body[i]); i++ }
                    out.append(Regex.escape(lit.toString())); i++
                }
                c == '[' -> { val end = classEnd(body, i); out.append(body, i, end + 1); i = end + 1 }
                c == '(' -> { out.append("(?:"); i++ }
                c == '{' -> { val end = body.indexOf('}', i); out.append(body, i, end + 1); i = end + 1 }
                c in ")|?*+" -> { out.append(c); i++ }
                c.isWhitespace() -> i++
                else -> {
                    var j = i; while (j < body.length && (body[j].isLetterOrDigit() || body[j] == '-')) j++
                    out.append("(?:").append(expand(body.substring(i, j))).append(")"); i = j
                }
            }
        }
        return out.toString()
    }

    private fun classEnd(s: String, start: Int): Int {
        var i = start + 1
        while (s[i] != ']') { if (s[i] == '\\') i++; i++ }
        return i
    }
}
