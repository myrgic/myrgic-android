package com.myrgic.stage.core

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoomFollowerTest {
    private fun line(id: String, rev: Int, text: String) = """{"id":"$id","rev":$rev,"from":"cog","text":"$text","ts":1}"""
    private val pages = LinkedBlockingQueue<String>()
    @Volatile private var board = "[]"
    @Volatile private var goodBinding = "b1"

    private fun stage() = FakeStage { tool, args ->
        if (tool != "attach_room" && args.string("binding_id") != goodBinding) {
            """{"error":"unknown binding 'x'; call attach_room first","retryable":false}"""
        } else when (tool) {
            "attach_room" -> """{"binding_id":"$goodBinding"}"""
            "stage_sync" -> """{"cursor":"r1","inbox":[${line("m1", 1, "first")}],"older":true,"front_busy":true,"work":{"busy":false}}"""
            "read_board" -> """{"board_rev":"1","items":$board,"more":false}"""
            "room_events" -> if (args.string("cursor") == "now") """{"cursor":"c0","events":[],"more":false}"""
                else pages.poll(200, TimeUnit.MILLISECONDS) ?: """{"cursor":"${args.string("cursor")}","events":[],"more":false}"""
            "post_message" -> """{"message_id":"m9","run_id":null}"""
            else -> error(tool)
        }
    }

    private fun following(stage: FakeStage, block: suspend (RoomFollower) -> Unit) = runBlocking(Dispatchers.Default) {
        val room = RoomFollower(StageApi(McpClient(stage.link)), "a1")
        val job = launch { room.follow() }
        try {
            withTimeout(10_000) { block(room) }
        } finally {
            job.cancel()
        }
    }

    @Test fun `starts at the newest lines and folds what comes after`() = stage().use { stage ->
        following(stage) { room ->
            val start = room.state.first { it.loaded }
            assertEquals(listOf("first"), start.lines.map { it.text })
            assertEquals(true, start.older)
            pages += """{"cursor":"c1","more":false,"events":[
                {"kind":"line","message":${line("m2", 2, "second")}},
                {"kind":"line","message":${line("m1", 3, "first, edited")}}]}"""
            val next = room.state.first { it.lines.size == 2 }
            assertEquals(listOf("first, edited", "second"), next.lines.map { it.text })
        }
    }

    @Test fun `reads the board again after a withheld event, once the pages are in`() = stage().use { stage ->
        following(stage) { room ->
            room.state.first { it.loaded }
            board = """[{"id":"t1","section":"tasks","state":"running","text":"Build"}]"""
            pages += """{"cursor":"c1","more":true,"events":[{"withheld":true}]}"""
            pages += """{"cursor":"c2","more":false,"events":[]}"""
            assertEquals("Build", room.state.first { it.cards.isNotEmpty() }.cards.single().text)
        }
    }

    @Test fun `attaches again when the binding lapsed, and posts once`() = stage().use { stage ->
        following(stage) { room ->
            room.state.first { it.loaded }
            goodBinding = "b2"
            assertEquals("m9", room.post("hi", wakeAgent = false).messageId)
            assertEquals(2, stage.count("attach_room"))
            assertNull(room.state.value.problem)
        }
    }

    @Test fun `stops when the link is refused`() = stage().use { stage ->
        stage.status = 401
        runBlocking {
            val room = RoomFollower(StageApi(McpClient(stage.link)), "a1")
            withTimeout(10_000) { room.follow() }
            assertEquals(StageException.Unauthorized::class, room.state.value.problem!!::class)
        }
    }

    @Test fun `an older edit never replaces a newer one`() {
        val now = Line("m", 5, "cog", "new", 1, false, emptyList(), null)
        assertEquals(listOf(now), RoomFollower.merge(listOf(now), listOf(now.copy(rev = 4, text = "old"))))
    }
}
