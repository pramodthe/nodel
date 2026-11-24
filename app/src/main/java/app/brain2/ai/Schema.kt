@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package app.brain2.ai

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialInfo
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json

/** Describes a structured-output class to the model (stored with the class, read from its serial descriptor). */
@SerialInfo
@Target(AnnotationTarget.CLASS)
annotation class Generable(val description: String)

/** Describes one field. A description that starts with "One of: a, b, c" makes the field an enum in the grammar. */
@SerialInfo
@Target(AnnotationTarget.PROPERTY)
annotation class Guide(val description: String)

/** A list field the grammar requires to hold at least [n] items (e.g. every note states at least one fact). */
@SerialInfo
@Target(AnnotationTarget.PROPERTY)
annotation class MinItems(val n: Int)

/**
 * Structured output for the on-device model (and the cloud tier): from a @Serializable class it builds
 *  - a GBNF grammar that only admits JSON of exactly that shape (fixed keys in order, enums from "One of:" guides),
 *    so the model cannot return malformed JSON or an unknown type, and
 *  - a short field list for the prompt, so the model knows what each field means.
 */
object Schema {
    val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true; explicitNulls = false }

    fun <T> decode(serializer: KSerializer<T>, text: String): T {
        val start = text.indexOf('{'); val end = text.lastIndexOf('}')
        require(start >= 0 && end > start) { "no JSON object in model output" }
        return json.decodeFromString(serializer, text.substring(start, end + 1))
    }

    // ---------------------------------------------------------------- grammar

    /** Bumped when the grammar's shape changes (recorded with bench runs). */
    const val GRAMMAR_VERSION = "gbnf.v2"

    private val grammars = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun grammar(d: SerialDescriptor): String = grammars.getOrPut(d.serialName) {
        val rules = LinkedHashMap<String, String>()
        val root = objectRule(d, rules)
        buildString {
            appendLine("root ::= $root")
            rules.forEach { (name, body) -> appendLine("$name ::= $body") }
            appendLine("""str ::= "\"" ( [^"\\\x7F\x00-\x1F] | "\\" ["\\/bfnrt] )* "\"" """.trim())
            appendLine("""int ::= "-"? [0-9]{1,12}""")
            appendLine("""num ::= "-"? [0-9]{1,12} ( "." [0-9]{1,6} )?""")
            appendLine("""bool ::= "true" | "false"""")
            // Room for a newline plus the indentation the model prefers (it pretty-prints with 2–4 spaces per level).
            // At {0,3} the first element of a nested list didn't fit, and an empty list (two ws slots) always did, so
            // the model was steered into [] for every entity list. Still bounded, so whitespace can't run away.
            appendLine("""ws ::= [ \t\n]{0,12}""")
        }
    }

    private fun ruleName(s: String) = s.substringAfterLast('.').replace(Regex("[^A-Za-z0-9]"), "").lowercase().ifEmpty { "obj" }

    private fun objectRule(d: SerialDescriptor, rules: MutableMap<String, String>): String {
        val name = "o-" + ruleName(d.serialName)
        if (name in rules) return name
        rules[name] = ""   // reserve (recursion guard)
        val fields = (0 until d.elementsCount).joinToString(""" "," ws """) { i ->
            "\"\\\"${d.getElementName(i)}\\\":\" ws " + valueRule(d.getElementDescriptor(i), guide(d, i), rules, minItems(d, i))
        }
        rules[name] = if (d.elementsCount == 0) """"{" ws "}"""" else """"{" ws $fields ws "}""""
        return name
    }

    private fun valueRule(d: SerialDescriptor, guide: String?, rules: MutableMap<String, String>, min: Int = 0): String {
        val inner = when (d.kind) {
            PrimitiveKind.STRING -> oneOf(guide)?.joinToString(" | ", "(", ")") { "\"\\\"$it\\\"\"" } ?: "str"
            PrimitiveKind.INT, PrimitiveKind.LONG, PrimitiveKind.SHORT, PrimitiveKind.BYTE -> "int"
            PrimitiveKind.FLOAT, PrimitiveKind.DOUBLE -> "num"
            PrimitiveKind.BOOLEAN -> "bool"
            StructureKind.LIST -> {
                val e = valueRule(d.getElementDescriptor(0), null, rules)
                if (min >= 1) """( "[" ws $e ( "," ws $e )* ws "]" )""" else """( "[" ws ( $e ( "," ws $e )* )? ws "]" )"""
            }
            StructureKind.CLASS, StructureKind.OBJECT -> objectRule(d, rules)
            else -> "str"
        }
        return if (d.isNullable) """( $inner | "null" )""" else inner
    }

    /** "One of: device, memory, general" → [device, memory, general] (only when the guide starts with the list). */
    private fun oneOf(guide: String?): List<String>? {
        val g = guide?.trim() ?: return null
        if (!g.startsWith("One of:", ignoreCase = true)) return null
        val list = g.substringAfter(':').substringBefore('.').split(',').map { it.trim() }.filter { it.matches(Regex("[A-Za-z0-9_\\- ]+")) }
        return list.takeIf { it.size >= 2 }
    }

    private fun minItems(d: SerialDescriptor, i: Int) = d.getElementAnnotations(i).filterIsInstance<MinItems>().firstOrNull()?.n ?: 0

    private fun guide(d: SerialDescriptor, i: Int) = d.getElementAnnotations(i).filterIsInstance<Guide>().firstOrNull()?.description

    // ---------------------------------------------------------------- prompt

    /** The output contract appended to a prompt: one JSON object, its fields, what each means. */
    fun instructions(d: SerialDescriptor): String = buildString {
        val title = d.annotations.filterIsInstance<Generable>().firstOrNull()?.description
        appendLine("Answer with ONE JSON object only (no other text)${title?.let { ": $it" } ?: ""}. Fields, in this order:")
        fields(d, "", this)
        append("Fill every field from the input: include everything it states. Use null only for an optional value the input does not give, " +
            "and [] only when the input truly has nothing of that kind. Never invent values that are not in the input.")
    }

    private fun fields(d: SerialDescriptor, indent: String, out: StringBuilder) {
        for (i in 0 until d.elementsCount) {
            val e = d.getElementDescriptor(i)
            val type = when (e.kind) {
                StructureKind.LIST -> if (e.getElementDescriptor(0).kind == StructureKind.CLASS) "list of objects" else "list of strings"
                StructureKind.CLASS -> "object"
                PrimitiveKind.BOOLEAN -> "true/false"
                PrimitiveKind.INT, PrimitiveKind.LONG -> "integer"
                else -> "string"
            } + if (e.isNullable) " or null" else ""
            out.appendLine("$indent- \"${d.getElementName(i)}\" ($type): ${guide(d, i) ?: ""}".trimEnd())
            when {
                e.kind == StructureKind.LIST && e.getElementDescriptor(0).kind == StructureKind.CLASS -> fields(e.getElementDescriptor(0), "$indent    ", out)
                e.kind == StructureKind.CLASS -> fields(e, "$indent    ", out)
            }
        }
    }
}
