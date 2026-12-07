package app.brain2.memory

import app.brain2.memory.NoteMemory.Link
import org.junit.Assert.assertEquals
import org.junit.Test

/** The graph finds the way: the people memory links to the people a question names, to search the notes for. */
class LinkedPeopleTest {
    // The current links between people on the phone after learning Maya's 40 notes, 7 Dec (names as a small model stored them).
    private val maya = listOf(
        Link("Priya", listOf("Pri's", "sounds", "dinner", "surname"), "KNOWS", "sam", emptyList()),
        Link("Jonah", listOf("studio opening"), "KNOWS", "Tom", emptyList()),
        Link("Rang Daniel", listOf("Rang"), "KNOWS", "Tom", emptyList()),
        Link("Rang Daniel", listOf("Rang"), "RELATIVE_OF", "Priya", listOf("Pri's")),
        Link("Rang Daniel", listOf("Rang"), "RELATIVE_OF", "Rosa", listOf("best friend", "sister")),
    )

    @Test fun aFamilyQuestionFollowsFamilyLinks() {
        assertEquals(listOf("Priya", "Rosa"), NoteMemory.linked("What's the phone number for Daniel's sister?", maya))
        assertEquals(listOf("Priya", "Rosa"), NoteMemory.linked("How much have I paid towards the deposit on the flat owned by Daniel's sister?", maya))
    }

    @Test fun otherQuestionsFollowEveryLink() {
        assertEquals(listOf("Tom", "Priya", "Rosa"), NoteMemory.linked("What does Daniel do?", maya))
        assertEquals(listOf("Tom"), NoteMemory.linked("Did Jonah pay me back?", maya))
    }

    @Test fun nobodyNamedOrEveryoneNamedFindsNoOne() {
        assertEquals(emptyList<String>(), NoteMemory.linked("Why did I cancel my gym membership?", maya))
        // A word a small model attached as an alias ("sister") isn't a name.
        assertEquals(emptyList<String>(), NoteMemory.linked("What did my sister say?", maya))
        assertEquals(listOf("Tom", "Priya"), NoteMemory.linked("Does Rosa know Daniel?", maya))
    }
}
