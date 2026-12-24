package com.myrgic.stage.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Against a real kernel. It writes to the first room, so never point it at a Stage in use. */
class LiveKernelTest {
    private val raw = System.getProperty("stage.link").orEmpty()

    @Test fun `follows a room of a real kernel`() {
        assumeTrue("no -PstageLink", raw.isNotEmpty())
        val link = (StageLink.parse(raw) as StageLink.Parsed.Ok).link
        runBlocking(Dispatchers.Default) { talk(StageApi(McpClient(link))) }
    }

    /** Needs a kernel that lists this app's callback, and someone who approves the code on its paired screen. */
    @Test fun `signs in to a real kernel, talks, refreshes and is signed out`() {
        val at = System.getProperty("stage.address").orEmpty()
        assumeTrue("no -PstageAddress", at.isNotEmpty())
        val http = stageAt(at.toHttpUrl())
        runBlocking(Dispatchers.Default) {
            val signIn = StageSignIn(http)
            val pending = signIn.start()
            println("approve ${pending.code}")
            lateinit var first: StageTokens
            signIn.finish(pending) { first = it }
            talk(StageApi(McpClient(StageAccount(first, http) {}, http)))

            // An access token that is used up is exchanged. A second use of its refresh token ends the sign-in.
            val spent = StageTokens(first.access, first.refresh, 0)
            var saved: StageTokens? = null
            val api = StageApi(McpClient(StageAccount(spent, http) { saved = it }, http))
            api.listRooms()
            assertNotEquals(first.refresh, saved!!.refresh)
            for (tokens in listOf(spent, saved)) {
                val e = runCatching { StageApi(McpClient(StageAccount(tokens, http) {}, http)).listRooms() }.exceptionOrNull()
                assertTrue("$e", e is StageException.SignedOut)
            }
        }
    }

    private suspend fun talk(api: StageApi) = coroutineScope {
        withTimeout(60_000) {
            val room = RoomFollower(api, api.listRooms().rooms.first().id)
            val job = launch { room.follow() }
            room.state.first { it.loaded }
            val text = "android check ${System.nanoTime()}"
            room.post(text, wakeAgent = false)
            val mine = room.state.first { s -> s.lines.any { it.text == text } }.lines.last { it.text == text }
            println("speaker=${mine.speaker} runs=${room.runs()} cards=${room.state.value.cards}")
            room.post("$text, answered", wakeAgent = true)
            val answered = room.state.first { s -> s.lines.any { it.from == "cog" } }
            println("lines=${answered.lines.map { it.speaker to it.text.take(80) }}")
            assertTrue(answered.problem == null)
            job.cancel()
            api.close()
        }
    }
}
