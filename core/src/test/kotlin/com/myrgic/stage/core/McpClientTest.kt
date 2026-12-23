package com.myrgic.stage.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class McpClientTest {
    private val rooms = """{"count":1,"total":1,"more":false,"rooms":[{"id":"a1","title":"Home","last_activity_ts":1797909835}]}"""

    @Test fun `reads answers sent as events and as plain json`() = FakeStage { _, _ -> rooms }.use { stage ->
        for (sse in listOf(true, false)) {
            stage.sse = sse
            val page = runBlocking { StageApi(McpClient(stage.link)).listRooms() }
            assertEquals(Room("a1", "Home", 1797909835), page.rooms.single())
        }
    }

    @Test fun `opens one session for many calls, and a new one when the kernel forgot it`() =
        FakeStage { _, _ -> rooms }.use { stage ->
            val api = StageApi(McpClient(stage.link))
            runBlocking { repeat(3) { api.listRooms() } }
            assertEquals(1, stage.sessions)
            stage.liveSession = "after-a-restart"
            runBlocking { api.listRooms() }
            assertEquals(2, stage.sessions)
            assertEquals(4, stage.count("list_rooms"))
        }

    @Test fun `tells a refused key from a silent kernel`(): Unit = FakeStage { _, _ -> rooms }.use { stage ->
        val api = StageApi(McpClient(stage.link))
        stage.status = 403
        assertThrows(StageException.Unauthorized::class.java) { runBlocking { api.listRooms() } }
        stage.status = 503
        assertThrows(StageException.Unreachable::class.java) { runBlocking { api.listRooms() } }
    }

    @Test fun `passes a refusal on`() = FakeStage { _, _ -> """{"error":"slow down","retryable":true}""" }.use { stage ->
        val e = assertThrows(StageException.Refused::class.java) { runBlocking { StageApi(McpClient(stage.link)).listRooms() } }
        assertEquals("slow down", e.message)
        assertTrue(e.retryable)
    }

    @Test fun `a post whose answer is lost is sent once`() {
        var posts = 0
        FakeStage { _, _ -> posts++; error("connection dies") }.use { stage ->
            assertThrows(StageException::class.java) {
                runBlocking { StageApi(McpClient(stage.link)).post("b", "hello", wakeAgent = true) }
            }
            assertEquals(1, posts)
        }
    }

    @Test fun `splits a run's text where the report starts, counting code points`() =
        FakeStage { _, args ->
            if (args.long("offset") == 0L) """{"content":"𝒜 do","next_offset":4,"report_at":6}"""
            else """{"content":"\n\nDone.","next_offset":null,"report_at":6}"""
        }.use { stage ->
            val text = runBlocking { StageApi(McpClient(stage.link)).runText("b", "r") }
            assertEquals(RunText("𝒜 do", "Done."), text)
        }
}
