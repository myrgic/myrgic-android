package com.myrgic.stage.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StageLinkTest {
    private fun ok(raw: String) = (StageLink.parse(raw) as StageLink.Parsed.Ok).link

    @Test fun `accepts a connector link with or without the mcp part, and drops the rest`() {
        val full = "https://stage.example/mcp-connector/k3y/mcp"
        assertEquals(full, ok(" $full\n").reveal())
        assertEquals(full, ok("https://stage.example/mcp-connector/k3y/").reveal())
        assertEquals(full, ok("$full?x=1#y").reveal())
    }

    @Test fun `never shows the key`() {
        assertFalse(ok("https://stage.example/mcp-connector/k3y/mcp").toString().contains("k3y"))
        assertFalse(ok("https://stage.example/mcp-connector/k3y/mcp").approvalsUrl.contains("k3y"))
    }

    @Test fun `refuses what is not a usable link`() {
        listOf(
            "", "hello", "https://stage.example/", "https://stage.example/mcp",
            "http://stage.example/mcp-connector/k3y/mcp", "https://stage.example/mcp-connector/guest/mcp",
            "https://stage.example/mcp-connector/k3y/other",
        ).forEach { assertTrue(it, StageLink.parse(it) is StageLink.Parsed.Bad) }
    }

    @Test fun `allows plain http only on this machine`() {
        assertEquals("http://127.0.0.1:81/mcp-connector/k/mcp", ok("http://127.0.0.1:81/mcp-connector/k/mcp").reveal())
    }
}
