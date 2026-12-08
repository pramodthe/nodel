package app.nodel.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YourNameTest {
    @Test fun theWholeNameWithOrWithoutATitleIsYou() {
        assertTrue(YourName.isYou("Ms Maya Hart", "Maya Hart"))
        assertTrue(YourName.isYou("Maya Hart", "maya hart"))
        assertTrue(YourName.isYou("Dr. Maya A. Hart", "Maya Hart"))
        assertEquals(setOf("maya", "hart"), YourName.words("Ms Maya A. Hart"))
    }

    @Test fun partOfTheNameOrAnotherNameIsnt() {
        assertFalse(YourName.isYou("Maya", "Maya Hart"))
        assertFalse(YourName.isYou("Hart", "Maya Hart"))
        assertFalse(YourName.isYou("Maya demo", "Maya Hart"))
        assertFalse(YourName.isYou("Ms Maya Hart", ""))
    }

    @Test fun relateMemorysMergeIsThere() {
        // The library keeps its merge internal; YourName reads it by name. A new library version that renames it fails here.
        assertTrue("MERGED_INTO" in YourName.MERGE && "\$keep_id" in YourName.MERGE && "\$old_id" in YourName.MERGE)
    }
}
