package app.brain2.memory

import org.junit.Assert.assertEquals
import org.junit.Test

/** An embedding is shown in a node's details as its size and first values. */
class MemoryQueryVectorTest {
    @Test fun aListOfNumbers() {
        assertEquals("256 numbers: 0.012, -0.046, 0.079, …", MemoryQuery.vector(listOf(0.0123, -0.0456, 0.0789) + List(253) { 0.5 }))
    }

    @Test fun floatAndDoubleArrays() {
        assertEquals("3 numbers: 0.500, 0.250, -1.000", MemoryQuery.vector(floatArrayOf(0.5f, 0.25f, -1f)))
        assertEquals("2 numbers: 1.000, 2.000", MemoryQuery.vector(doubleArrayOf(1.0, 2.0)))
    }

    @Test fun notAVector() {
        assertEquals("[a, b]", MemoryQuery.vector(listOf("a", "b")))
        assertEquals("0 numbers", MemoryQuery.vector(emptyList<Double>()))
    }
}
