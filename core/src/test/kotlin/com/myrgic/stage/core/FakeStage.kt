package com.myrgic.stage.core

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

/** A Stage that answers from a script. [answer] maps a tool call to its JSON answer. */
class FakeStage(var answer: (tool: String, args: JsonObject) -> String) : AutoCloseable {
    val calls = CopyOnWriteArrayList<Pair<String, JsonObject>>()
    var sessions = 0
    @Volatile var liveSession: String? = null
    @Volatile var status: Int? = null
    var sse = true
    private val server = MockWebServer()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = handle(request)
        }
        server.start()
    }

    val link get() = (StageLink.parse("http://127.0.0.1:${server.port}/mcp-connector/k/mcp") as StageLink.Parsed.Ok).link
    fun count(tool: String) = calls.count { it.first == tool }

    private fun handle(request: RecordedRequest): MockResponse {
        status?.let { return MockResponse(code = it) }
        if (request.headers["Content-Type"] != "application/json") return MockResponse(code = 415)
        val message = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        val method = message.string("method")
        if (method == "initialize") {
            liveSession = "s${++sessions}"
            return reply(message, """{"protocolVersion":"2025-06-18","capabilities":{},"serverInfo":{"name":"f","version":"1"}}""")
                .newBuilder().setHeader("Mcp-Session-Id", liveSession!!).build()
        }
        if (request.headers["Mcp-Session-Id"] != liveSession) return MockResponse(code = 404)
        if (method == "notifications/initialized") return MockResponse(code = 202)
        val params = message.obj("params")!!
        val tool = params.string("name")!!
        val args = params.obj("arguments")!!
        calls += tool to args
        val text = answer(tool, args)
        return reply(message, buildJsonObject {
            putJsonArray("content") { addJsonObject { put("type", "text"); put("text", text) } }
        }.toString())
    }

    private fun reply(message: JsonObject, result: String): MockResponse {
        val body = """{"jsonrpc":"2.0","id":${message["id"] as JsonPrimitive},"result":$result}"""
        return if (sse) {
            MockResponse.Builder().setHeader("Content-Type", "text/event-stream").body(": hi\n\nevent: message\ndata: $body\n\n").build()
        } else {
            MockResponse.Builder().setHeader("Content-Type", "application/json").body(body).build()
        }
    }

    override fun close() = server.close()
}
