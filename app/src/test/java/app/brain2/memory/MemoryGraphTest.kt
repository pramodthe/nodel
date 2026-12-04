package app.brain2.memory

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Memory's graph as Brain2's cards read it, from relate-memory's graph data. */
class MemoryGraphTest {
    private val g = MemoryGraph.parse(Json.parseToJsonElement("""
        {"entities": [
          {"id": "u", "name": "Maya Hart", "type": "PERSON", "aliases": [], "you": true},
          {"id": "p", "name": "Priya", "type": "PERSON", "aliases": [], "you": false},
          {"id": "p2", "name": "Paid Priya", "type": "PERSON", "aliases": ["best friend"], "you": false},
          {"id": "d", "name": "Daniel", "type": "PERSON", "aliases": [], "you": false},
          {"id": "c", "name": "Aunt Carol", "type": "PERSON", "aliases": [], "you": false},
          {"id": "c2", "name": "Carol", "type": "PERSON", "aliases": [], "you": false},
          {"id": "s", "name": "sister", "type": "PERSON", "aliases": [], "you": false},
          {"id": "t", "name": "Told", "type": "PERSON", "aliases": [], "you": false},
          {"id": "h", "name": "hove", "type": "LOCATION", "aliases": [], "you": false}],
         "facts": [
          {"id": "f1", "type": "KNOWS", "source": "p", "target": "u", "value": null, "validFrom": "2026-11-02T12:00:00+00:00",
           "validUntil": null, "ended": null, "replacedBy": null, "quote": "Priya is my best friend", "chat": "source:me:note-12"},
          {"id": "f2", "type": "KNOWS", "source": "p", "target": "d", "value": null, "validFrom": "2026-10-12T12:00:00+00:00",
           "validUntil": null, "ended": null, "replacedBy": null, "quote": "Her friend Daniel", "chat": "source:me:note-9"},
          {"id": "f3", "type": "RESIDES_AT", "source": "u", "target": "h", "value": null, "validFrom": null, "saidAt": "2026-03-01T09:00:00+00:00",
           "validUntil": null, "ended": null, "replacedBy": "f4", "quote": null, "chat": "chat-1"},
          {"id": "f4", "type": "RESIDES_AT", "source": "u", "target": null, "value": "Brighton", "validFrom": "2026-06-01T09:00:00+00:00",
           "validUntil": null, "ended": null, "replacedBy": null, "quote": "moved to Brighton", "chat": "source:me:note-40"}]}
    """).jsonObject)

    @Test fun factsCarryTheirDayWordsAndNote() {
        val f1 = g.fact("f1")!!
        assertEquals(java.time.LocalDate.of(2026, 11, 2), f1.from)
        assertEquals(12L, f1.noteId)
        assertTrue(f1.current)
        val f3 = g.fact("f3")!!
        assertFalse("replaced", f3.current)
        assertNull("not from a note", f3.noteId)
        assertEquals("the day it was said, when it has no other", java.time.LocalDate.of(2026, 3, 1), f3.from)
    }

    @Test fun factsReadAsSentences() {
        assertEquals("Priya knows you", g.sentence(g.fact("f1")!!))
        assertEquals("You live in Hove", g.sentence(g.fact("f3")!!))
        assertEquals("You live in Brighton", g.sentence(g.fact("f4")!!))
        val family = MemoryGraph.parse(Json.parseToJsonElement("""
            {"entities": [{"id": "u", "name": "user", "type": "PERSON", "aliases": [], "you": true},
                          {"id": "a", "name": "Anna", "type": "PERSON", "aliases": ["sister"], "you": false}],
             "facts": [{"id": "s", "type": "SIBLING_OF", "source": "a", "target": "u"}]}
        """).jsonObject)
        assertEquals("Anna is your sibling", family.sentence(family.facts.single()))
    }

    @Test fun peopleAreFoundInTheOrderNamedAndOnce() {
        assertEquals(listOf("Daniel", "Priya"), g.peopleIn("How is Daniel connected to Priya?").map { g.display(it) })
        assertEquals("a name inside a longer one is the longer one's", listOf("Aunt Carol"), g.peopleIn("Call Aunt Carol").map { g.display(it) })
        assertEquals("an alias names them", listOf("Priya"), g.peopleIn("what about my best friend").map { g.display(it) })
        assertTrue("a relation word is nobody", g.peopleIn("my sister").isEmpty())
        assertEquals("a sentence's opening verb is nobody", listOf("Priya"), g.peopleIn("What I told Priya").map { g.display(it) })
        assertEquals(listOf("best friend"), g.aliasesOf(g.entity("p")!!))
    }

    @Test fun thePathRunsFromTheFirstToTheSecond() {
        val path = g.path(g.entity("d")!!, g.entity("u")!!)!!
        assertEquals(listOf("Daniel", "Priya", "You"), path.map { g.display(it.first) })
        assertEquals(listOf("", "knows", "knows"), path.map { it.second })
        assertNull(g.path(g.entity("d")!!, g.entity("c")!!))
    }

    @Test fun whatTheUserToldReadsFromTheirSide() {
        val told = MemoryGraph.parse(Json.parseToJsonElement("""
            {"entities": [
              {"id": "u", "name": "user", "type": "PERSON", "aliases": [], "you": true},
              {"id": "n", "name": "Pramod", "type": "PERSON", "aliases": [], "you": false},
              {"id": "r", "name": "engineer", "type": "OBJECT", "aliases": [], "you": false},
              {"id": "g", "name": "Google", "type": "ORGANIZATION", "aliases": [], "you": false}],
             "facts": [
              {"id": "a", "type": "ALIAS_OF", "source": "n", "target": "u", "chat": "source:me:said-17"},
              {"id": "b", "type": "WORKS_AS", "source": "u", "target": "r", "chat": "source:me:said-17"},
              {"id": "c", "type": "WANTS_TO_WORK_AT", "source": "u", "target": "g", "chat": "source:me:said-18"}],
             "preferences": [{"id": "p", "category": "career", "text": "wants to work for Google as an AI researcher",
               "validUntil": null, "replacedBy": null, "chat": "source:me:said-18"}]}
        """).jsonObject)
        assertEquals(listOf("You are called Pramod", "You work as an engineer", "You want to work at Google"), told.facts.map { told.sentence(it) })
        assertEquals(listOf("an", "an", "a", "a"), listOf("engineer", "AI researcher", "nurse", "UX designer").map { MemoryGraph.article(it) })
        // The name folded into the user's aliases, the other entry gone.
        val folded = MemoryGraph.parse(Json.parseToJsonElement("""
            {"entities": [{"id": "u", "name": "user", "type": "PERSON", "aliases": ["Pramod"], "you": true}],
             "facts": [{"id": "a", "type": "ALIAS_OF", "source": "u", "target": "gone"}]}
        """).jsonObject)
        assertEquals("You are called Pramod", folded.sentence(folded.facts.single()))
        assertEquals("the user's own name is not another person", emptyList<String>(), told.people.map { told.display(it) })
        assertEquals("source:me:said-18", told.preferences.single().origin)
        assertEquals("source:me:said-17", told.fact("b")!!.origin)
    }

    @Test fun brain2sOntologyParsesAndHasTheUsersWorkAndGoals() {
        val yaml = java.io.File("src/main/assets/" + Brain2Ontology.ASSET).readText()
        val o = Brain2Ontology.parse(yaml)
        val text = o.toString()
        listOf("WORKS_AS", "WORKS_IN", "STUDIED_AT", "INTERESTED_IN", "WANTS_TO_BE", "WANTS_TO_WORK_AT", "EMPLOYED_BY", "ALIAS_OF", "Role", "Field")
            .forEach { assertTrue(it, it in text) }
        // The library's own check of the rulebook: every rule names a known type, no type or rule is defined twice.
        assertEquals(emptyList<String>(), o.validate())
        // The rules Brain2 relies on: the user's job (a Role, base OBJECT) and their goals.
        assertTrue(o.permits("PERSON", "WORKS_AS", "OBJECT"))
        assertTrue(o.permits("PERSON", "WANTS_TO_BE", "OBJECT"))
        assertTrue(o.permits("PERSON", "SIBLING_OF", "PERSON"))
        assertTrue(!o.permits("LOCATION", "SIBLING_OF", "PERSON"))
        // Brain2's own additions: wider family, a manager, and a gift.
        assertTrue(o.permits("PERSON", "RELATIVE_OF", "PERSON"))
        assertTrue("RELATIVE_OF" in o.symmetricTypes())
        assertTrue(o.permits("PERSON", "MANAGES", "PERSON"))
        assertTrue(o.permits("PERSON", "GAVE", "OBJECT"))
        assertTrue(!o.permits("PERSON", "GAVE", "PERSON"))
    }
}
