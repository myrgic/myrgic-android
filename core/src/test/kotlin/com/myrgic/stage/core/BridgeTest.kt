package com.myrgic.stage.core

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeTest {
    private class Grants : GrantStore {
        val held = ConcurrentHashMap<String, Grant>()
        override fun get(token: String) = held[token]
        override fun put(grant: Grant) { held[grant.token] = grant }
    }

    private var events = """{"cursor":"c1","events":[],"more":false}"""
    private val stage = FakeStage { tool, _ ->
        when (tool) {
            "attach_room" -> """{"binding_id":"b1"}"""
            "post_message" -> """{"message_id":"m1","run_id":null}"""
            "room_events" -> events
            else -> """{"error":"unexpected $tool"}"""
        }
    }
    private val api = StageApi(McpClient(stage.link))
    private val grants = Grants()
    private val bridge = Bridge(grants, BindingStore.InMemory())

    @After fun close() = stage.close()

    private fun grant(kind: Grant.Kind, wake: Boolean = false, ownerOnly: Boolean = true, cursor: String? = null) =
        Grant(Grant.newToken(), kind, "r1", "Room", wake, ownerOnly, cursor).also(grants::put)

    private fun run(token: String?, text: String? = null, api: StageApi? = this.api) = runBlocking { bridge.run(api, token, text) }

    private fun line(id: String, from: String, seat: String? = null, text: String = "hi") =
        """{"kind":"line","message":{"id":"$id","rev":1,"from":"$from","text":"$text"${seat?.let { ""","origin":{"actor":"$it"}""" }.orEmpty()}}}"""

    @Test fun anUnknownTokenReachesNothing() {
        grant(Grant.Kind.POST)
        assertTrue(run("guess", "hi") is Bridge.Answer.No)
        assertTrue(run(null, "hi") is Bridge.Answer.No)
        assertEquals(0, stage.calls.size)
    }

    @Test fun postsAsAnAutomationAndDoesNotWakeTheAgent() {
        assertEquals(Bridge.Answer.Posted("m1"), run(grant(Grant.Kind.POST).token, " battery low "))
        val post = stage.calls.first { it.first == "post_message" }.second
        assertEquals("battery low", post.string("text"))
        assertEquals("none", post.string("turn"))
        assertEquals(false, post.bool("relay"))
        assertEquals("automation", stage.calls.first { it.first == "attach_room" }.second.string("session"))
    }

    @Test fun wakesTheAgentOnlyWhenTheGrantSaysSo() {
        run(grant(Grant.Kind.POST, wake = true).token, "hi")
        assertEquals("reply", stage.calls.first { it.first == "post_message" }.second.string("turn"))
    }

    @Test fun refusesCommandsAndEmptyText() {
        val token = grant(Grant.Kind.POST).token
        for (text in listOf("/stop", "  !run", "", null, "x".repeat(4001))) assertTrue("$text", run(token, text) is Bridge.Answer.No)
        assertEquals(0, stage.count("post_message"))
    }

    @Test fun theFirstCheckOnlyMarksThePlace() {
        events = """{"cursor":"c1","events":[${line("old", OWNER)}],"more":false}"""
        val token = grant(Grant.Kind.CHECK).token
        assertEquals(Bridge.Answer.Lines(emptyList(), false), run(token))
        assertEquals("now", stage.calls.last().second.string("cursor"))
        assertEquals("c1", grants.get(token)!!.cursor)
    }

    @Test fun byDefaultOnlyTheOwnersLinesGetThrough() {
        events = """{"cursor":"c2","events":[${line("1", OWNER)},${line("2", "cog")},${line("3", "work")},
            ${line("4", "connector", "other")},${line("5", "claude-web")},${line("6", "connector", "stage-android")}],"more":false}"""
        val owner = run(grant(Grant.Kind.CHECK, cursor = "c1").token) as Bridge.Answer.Lines
        assertEquals(listOf("1"), owner.lines.map { it.id })
        val all = run(grant(Grant.Kind.CHECK, ownerOnly = false, cursor = "c1").token) as Bridge.Answer.Lines
        // Never this app's own, or a task that posts would set itself off.
        assertEquals(listOf("1", "2", "3", "4", "5"), all.lines.map { it.id })
    }

    @Test fun aFailedCheckKeepsItsPlace() {
        val token = grant(Grant.Kind.CHECK, cursor = "c1").token
        stage.status = 503
        assertTrue(run(token) is Bridge.Answer.No)
        assertEquals("c1", grants.get(token)!!.cursor)
    }

    @Test fun aGrantSurvivesStorageAndDoesNotPrintItsToken() {
        val g = grant(Grant.Kind.CHECK, cursor = "c9")
        assertEquals(g, Grant.parse(g.token, g.reveal()))
        assertTrue(g.token !in g.toString() && g.token !in g.reveal())
        assertNotEquals(Grant.newToken(), Grant.newToken())
    }

    @Test fun saysWhenNobodyIsSignedIn() = assertTrue(run(grant(Grant.Kind.POST).token, "hi", api = null) is Bridge.Answer.No)
}
