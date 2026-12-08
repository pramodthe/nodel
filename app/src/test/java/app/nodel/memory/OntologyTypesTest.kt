package app.nodel.memory

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The agents' ontologies are added to one memory file, where a relationship type can be defined only once: Actions'
 * WITH_PERSON, also Plans' type, was refused ("duplicate identifying label") and its graph never built.
 */
class OntologyTypesTest {
    @Test fun noTwoAgentsDefineTheSameRelationshipOrLabel() {
        val files = File("src/main/assets/memory").listFiles { f -> f.name.endsWith("-ontology.yaml") && f.name != "nodel-ontology.yaml" }!!.toList()
        // Relationship types: the "type:" lines of each file's relationships section (properties have types too).
        val types = files.flatMap { f -> Regex("(?m)^\\s+type:\\s*([A-Z_]+)\\s*$").findAll(f.readText().substringAfter("\nrelationships:")).map { it.groupValues[1] to f.name }.toList() }
        val labels = files.flatMap { f -> Regex("(?m)^\\s+identifier:\\s*(\\w+)\\s*$").findAll(f.readText()).map { it.groupValues[1] to f.name }.toList() }
        assertEquals(emptyMap<String, List<String>>(), types.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 })
        assertEquals(emptyMap<String, List<String>>(), labels.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 })
    }
}
