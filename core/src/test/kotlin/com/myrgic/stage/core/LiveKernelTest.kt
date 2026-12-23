package com.myrgic.stage.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Against a real kernel. It writes to the first room, so never point it at a Stage in use. */
class LiveKernelTest {
    private val raw = System.getProperty("stage.link").orEmpty()

    @Test fun `follows a room of a real kernel`() {
        assumeTrue("no -PstageLink", raw.isNotEmpty())
        val link = (StageLink.parse(raw) as StageLink.Parsed.Ok).link
        runBlocking(Dispatchers.Default) {
            withTimeout(60_000) {
                val api = StageApi(McpClient(link))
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
}
