package app.nodel.graph

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentLayerTest {
    private fun rec(label: String, props: Map<String, String?>, ents: List<Pair<String, String>> = emptyList(), chat: String? = null) =
        AgentLayer.Record("4:rl-id:n1", label, props, ents, emptyList(), chat, chat?.let { "Paid Rosa my half…" }, chat?.let { "2026-11-04T12:00:00+11:00" })

    @Test fun everyChangeAppliesToTheLibrarysPage() {
        val html = javaClass.getResourceAsStream("/io/github/pramodthe/relatememory/viewer/memory_graph.html")!!.bufferedReader().readText()
        val missing = mutableListOf<String>()
        val page = AgentLayer.page(html) { missing += it }
        assertEquals(emptyList<String>(), missing)
        assertTrue("var NODEL_RECORDS = new Set([" in page)
        assertTrue("hiddenKinds: new Set([\"NOTE\"])" in page)
    }

    @Test fun captionsSayWhatARecordIsAndNeverASecret() {
        assertEquals("Promise: send the Leeds deck", AgentLayer.caption(rec("Promise", mapOf("what" to "send the Leeds deck", "by" to "me"))))
        assertEquals("Jonah's promise: pay you back", AgentLayer.caption(rec("Promise", mapOf("what" to "pay me back", "by" to "Jonah"))))
        assertEquals("£150 paid · your half of the holding…", AgentLayer.caption(rec("Payment", mapOf("amount" to "150.0", "purpose" to "my half of the holding deposit", "received" to "false"))))
        assertEquals("Lent £60 · his train back to Leeds", AgentLayer.caption(rec("Loan", mapOf("amount" to "60.0", "purpose" to "his train back to Leeds", "lent" to "true"))))
        assertEquals("Mum's 60th lunch · 13 Dec", AgentLayer.caption(rec("Plan", mapOf("what" to "Mum's 60th lunch", "on" to "2026-12-13", "month" to "false"))))
        assertEquals("Wi-Fi password", AgentLayer.caption(rec("Secret", mapOf("label" to "Wi-Fi password", "whose" to "me", "value" to "hunter2"))))
        assertEquals("Rosa's phone number", AgentLayer.caption(rec("ContactPoint", mapOf("label" to "phone number", "whose" to "Rosa"))))
        assertEquals("Passport expiry", AgentLayer.caption(rec("Expiry", mapOf("label" to "passport", "whose" to "me"))))
        assertEquals("Text · Daniel · 19 Oct", AgentLayer.caption(rec("Action", mapOf("tool" to "send_message", "person" to "Daniel", "content" to "Thanks, but no", "on" to "2026-10-19"))))
        assertEquals("Alarm · 6:30 tomorrow · 26 Nov", AgentLayer.caption(rec("Action", mapOf("tool" to "set_alarm", "content" to "6:30 tomorrow", "on" to "2026-11-26"))))
        assertEquals("£12.99", AgentLayer.pounds(12.99)); assertEquals("£1,150", AgentLayer.pounds(1150.0)); assertEquals("£84.20", AgentLayer.pounds(84.2))
    }

    @Test fun aRecordThatNamesNoOneIsTheUsersAndItsNoteIsANode() {
        val data = buildJsonObject {
            put("entities", JsonArray(listOf(
                buildJsonObject { put("id", "u"); put("name", "user"); put("you", true) },
                buildJsonObject { put("id", "rosa"); put("name", "Rosa"); put("you", false) })))
            put("facts", JsonArray(emptyList())); put("chats", JsonArray(emptyList()))
        }
        val withRosa = rec("Payment", mapOf("amount" to "150.0", "what" to "Paid Rosa my half of the holding deposit, £150."), listOf("WITH" to "rosa", "WITH" to "gone"), chat = "source:me:note-9")
        val alone = rec("Secret", mapOf("label" to "Wi-Fi password", "whose" to "me", "sentence" to "Wi-Fi password: hunter2")).copy(id = "4:rl-id:n2")
        val out = AgentLayer.add(data, listOf(withRosa, alone))
        val facts = out["facts"]!!.jsonArray.map { it.jsonObject }
        fun of(id: String) = facts.filter { it["source"]!!.jsonPrimitive.content == "rec:$id" }.map { it["type"]!!.jsonPrimitive.content to it["target"]!!.jsonPrimitive.content }
        // Linked to Rosa (the entity the viewer doesn't have is dropped) and to its note; not to the user.
        assertEquals(listOf("WITH" to "rosa", "READ_FROM" to "note:source:me:note-9"), of("4:rl-id:n1"))
        assertEquals(listOf("BELONGS_TO" to "u"), of("4:rl-id:n2"))
        // The password's link never carries the sentence with its value.
        assertFalse(facts.any { "hunter2" in it["quote"]!!.jsonPrimitive.content })
        val kinds = out["entities"]!!.jsonArray.map { it.jsonObject["type"]?.let { t -> (t as JsonPrimitive).content } }
        assertTrue("MONEY" in kinds && "DETAIL" in kinds && "NOTE" in kinds)
    }
}
