package app.nodel.memory

import app.nodel.graph.MemoryQueries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The memory browser's queries without search vectors ([MemoryQuery.lean]). */
class MemoryQueryLeanTest {
    private fun p(v: String) = "$v {.*, embedding: null, task_embedding: null, _element_id: elementId($v), _labels: labels($v)}"

    @Test fun `nodes returned alone or collected lose their vectors, relationships stay`() {
        assertEquals("MATCH (m:Message)-[r:NEXT_MESSAGE]->(n) RETURN ${p("m")} AS m, r, ${p("n")} AS x LIMIT 50",
            MemoryQuery.lean("MATCH (m:Message)-[r:NEXT_MESSAGE]->(n) RETURN m, r, n AS x LIMIT 50"))
        assertEquals("MATCH (m)-[hc:HAS_CHUNK]->(k:Chunk) RETURN ${p("m")} AS m, collect(hc) AS pieces, collect(${p("k")}) AS chunks",
            MemoryQuery.lean("MATCH (m)-[hc:HAS_CHUNK]->(k:Chunk) RETURN m, collect(hc) AS pieces, collect(k) AS chunks"))
    }

    @Test fun `left alone when no node is returned alone`() {
        assertNull(MemoryQuery.lean("MATCH (m:Message) RETURN count(m) AS n"))
        assertNull(MemoryQuery.lean("MATCH (m:Message) RETURN m.content LIMIT 5"))
        assertNull(MemoryQuery.lean("SHOW CONSTRAINTS"))
    }

    @Test fun `a word in a string is not Cypher`() {
        assertEquals("MATCH (e:Entity) WHERE e.name = 'RETURN (x), y' RETURN ${p("e")} AS e",
            MemoryQuery.lean("MATCH (e:Entity) WHERE e.name = 'RETURN (x), y' RETURN e"))
    }

    @Test fun `every ready-made query that returns nodes is rewritten`() {
        MemoryQueries.presets.forEach { (name, q) -> assertTrue(name, MemoryQuery.lean(q)?.contains("_element_id") == true) }
        assertTrue(MemoryQuery.lean(MemoryQueries.NEIGHBOURS)!!.contains("elementId(n) = \$id RETURN n {.*"))
    }
}
