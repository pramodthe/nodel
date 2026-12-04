package app.brain2.graph

import app.brain2.memory.MemoryQuery
import app.brain2.memory.MemoryQuery.GraphNode
import app.brain2.memory.MemoryQuery.GraphRelationship
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryMapTest {
    private val result = MemoryQuery.Result(
        nodes = listOf(
            GraphNode("n1", listOf("Entity"), listOf("key" to "tom", "name" to "Tom", "type" to "PERSON")),
            GraphNode("n2", listOf("Fact"), listOf("confidence" to "1.0", "type" to "RESIDES_AT")),
            GraphNode("n3", listOf("Fact"), listOf("type" to "RESIDES_AT", "valid_until" to "2026-11-28")),
            GraphNode("n4", listOf("Message"), listOf("content" to "Tom moved to Lewes last week and says the commute is fine", "id" to "msg-1")),
            GraphNode("n5", emptyList(), listOf("weight" to "3")),
        ),
        relationships = listOf(
            GraphRelationship("r1", "n1", "n2", "SUBJECT_OF", emptyList()),
            GraphRelationship("r2", "n2", "missing", "OBJECT", emptyList()),
            GraphRelationship("r3", "n4", "n2", "STATES", listOf("evidence" to "moved to Lewes")),
        ),
        rows = 3, values = emptyList(),
    )

    @Test fun aNodeKeepsItsLabelsAndPropertiesAndIsCaptionedByOneOfThem() {
        val v = MemoryMap.of(result)
        val tom = v.nodes.single { it.id == "n1" }
        assertEquals(listOf("Entity"), tom.labels)
        assertEquals("Tom", tom.caption)                                   // the name is a property, shown as the caption
        assertEquals("PERSON", tom.props.toMap()["type"])
        assertEquals("RESIDES_AT", v.nodes.single { it.id == "n2" }.caption)   // a fact is captioned by its type
        assertEquals("Tom moved to Lewes last week and says the…", v.nodes.single { it.id == "n4" }.caption)
    }

    @Test fun aNodeWithoutAKnownCaptionPropertyShowsItsLabel() {
        assertEquals("Node", MemoryMap.of(result).nodes.single { it.id == "n5" }.caption)
        assertEquals("Widget", MemoryMap.captionOf(listOf("Widget"), listOf("weight" to "3")))
        assertEquals("Lamp", MemoryMap.captionOf(listOf("Widget"), listOf("title" to "Lamp")))
        // A message shows who wrote it.
        assertEquals("user: Hi, I'm Pramod", MemoryMap.captionOf(listOf("Message"), listOf("role" to "user", "content" to "Hi, I'm Pramod")))
        assertEquals("assistant: Nice to meet you", MemoryMap.captionOf(listOf("Message"), listOf("content" to "Nice to meet you", "role" to "assistant")))
    }

    @Test fun aRelationshipNeedsBothItsEnds() {
        val v = MemoryMap.of(result)
        assertEquals(listOf("r1", "r3"), v.edges.map { it.id })
        assertEquals("STATES", v.edges.last().type)
        assertEquals("moved to Lewes", v.edges.last().props.toMap()["evidence"])
    }

    @Test fun anEndedFactIsMarked() {
        val v = MemoryMap.of(result)
        assertTrue(v.nodes.single { it.id == "n3" }.ended)
        assertFalse(v.nodes.single { it.id == "n2" }.ended)
    }

    @Test fun queriesThatWouldChangeMemoryAreSpotted() {
        assertNull(MemoryQuery.writeClause("MATCH (e:Entity) WHERE e.name = 'Create Set' RETURN e"))
        assertNull(MemoryQuery.writeClause("MATCH (n) RETURN n // delete nothing"))
        assertEquals("DELETE", MemoryQuery.writeClause("MATCH (n) DETACH DELETE n")?.let { if (it == "DETACH") "DELETE" else it })
        assertEquals("SET", MemoryQuery.writeClause("match (e:Entity) set e.name = 'x' return e"))
        assertEquals("CREATE", MemoryQuery.writeClause("CREATE (n:Thing)"))
        // Words that only look like clauses: a variable named call, a label ending in Call, a property named set.
        assertNull(MemoryQuery.writeClause("MATCH (s)-[u:USES_TOOL]->(call:ToolCall) RETURN call.tool_name, s.set"))
        assertEquals("CALL", MemoryQuery.writeClause("CALL db.ontology.set('x')"))
        assertEquals("REMOVE", MemoryQuery.writeClause("MATCH (n) REMOVE n:Old"))
    }

    @Test fun everyPresetOnlyReads() {
        (MemoryQueries.presets.map { it.second } + MemoryQueries.NEIGHBOURS).forEach { assertNull(it, MemoryQuery.writeClause(it)) }
    }
}
