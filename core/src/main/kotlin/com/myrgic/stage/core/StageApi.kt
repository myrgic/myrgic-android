package com.myrgic.stage.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The connector tools this app uses, typed. The contract is cogos `docs/stage-connector-contract.md`. */
class StageApi(private val mcp: McpClient) {
    private suspend fun call(tool: String, args: JsonObjectBuilder.() -> Unit = {}) =
        mcp.callTool(tool, buildJsonObject(args))

    suspend fun listRooms(offset: Int = 0): RoomPage {
        val r = call("list_rooms") {
            put("limit", 50)
            put("offset", offset)
        }
        return RoomPage(r.objects("rooms").mapNotNull { it.toRoom() }, r.long("total")?.toInt() ?: 0, r.bool("more"))
    }

    /** [session] is recorded on what the binding writes, so that lines sent another way can be told apart. */
    suspend fun attach(roomId: String, session: String? = null): String =
        call("attach_room") {
            put("room", roomId)
            if (session != null) put("session", session)
        }.string("binding_id")
            ?: throw StageException.Protocol("attach_room answered without a binding.")

    internal suspend fun newest(binding: String): Sync {
        val r = call("stage_sync") {
            put("binding_id", binding)
            put("limit", 50)
        }
        return Sync(r.objects("inbox").mapNotNull { it.toLine() }, r.bool("older"), activityOf(r))
    }

    /** Also slides the binding, which room_events does not. */
    suspend fun activity(binding: String): Activity = activityOf(call("stage_sync") {
        put("binding_id", binding)
        put("limit", 1)
    })

    private fun activityOf(r: JsonObject) =
        Activity(r.bool("front_busy"), r.obj("work")?.bool("busy") ?: false)

    internal suspend fun events(binding: String, cursor: String, waitS: Int, limit: Int = 200): Events {
        val r = call("room_events") {
            put("binding_id", binding)
            put("cursor", cursor)
            put("limit", limit)
            put("wait_s", waitS)
        }
        val events = r.objects("events")
        return Events(
            cursor = r.string("cursor") ?: throw StageException.Protocol("room_events answered without a cursor."),
            lines = events.filter { it.string("kind") == "line" }.mapNotNull { it.obj("message")?.toLine() },
            // A withheld event may be about a card that left the board, so it counts too.
            boardTouched = events.any { it.bool("withheld") || it.string("kind").orEmpty().startsWith("item.") },
            more = r.bool("more"),
            gaps = r.has("gaps"),
        )
    }

    suspend fun board(binding: String): List<Card> {
        val cards = LinkedHashMap<String, Card>()
        var offset = 0
        while (true) {
            val r = call("read_board") {
                put("binding_id", binding)
                put("limit", 50)
                put("offset", offset)
            }
            val items = r.objects("items")
            items.mapNotNull { it.toCard() }.forEach { cards[it.id] = it }
            offset += items.size
            if (!r.bool("more") || items.isEmpty()) return cards.values.toList()
        }
    }

    suspend fun fullText(binding: String, messageId: String): String =
        call("fetch_message") {
            put("binding_id", binding)
            put("message_id", messageId)
        }.string("text") ?: throw StageException.Protocol("fetch_message answered without text.")

    /** Never repeated by this client: the kernel has no idempotency key for a post. */
    suspend fun post(binding: String, text: String, wakeAgent: Boolean, typed: Boolean = true): Posted {
        val r = call("post_message") {
            put("binding_id", binding)
            put("text", text)
            // The person typed it here. The kernel honours this for key links, which all share one seat.
            put("relay", typed)
            put("turn", if (wakeAgent) "reply" else "none")
        }
        return Posted(r.string("message_id"), r.string("run_id"))
    }

    suspend fun runs(binding: String): List<Run> =
        call("list_runs") { put("binding_id", binding) }.objects("runs").mapNotNull { it.toRun() }

    suspend fun runText(binding: String, runId: String): RunText {
        val text = StringBuilder()
        var reportAt: Int? = null
        var offset = 0L
        // The offsets count characters as the kernel does (code points), not UTF-16 units.
        while (true) {
            val r = call("read_work_brief") {
                put("binding_id", binding)
                put("run_id", runId)
                put("offset", offset)
            }
            text.append(r.string("content").orEmpty())
            reportAt = r.long("report_at")?.toInt() ?: reportAt
            val next = r.long("next_offset") ?: break
            if (next <= offset) break
            offset = next
        }
        val at = reportAt ?: return RunText(text.toString(), null)
        val cut = text.offsetByCodePoints(0, at.coerceAtMost(text.codePointCount(0, text.length)))
        return RunText(text.substring(0, cut).trimEnd(), text.substring(cut).trim())
    }

    suspend fun stopRun(binding: String, runId: String) {
        call("stop_work") {
            put("binding_id", binding)
            put("run_id", runId)
            put("reason", "stopped from the Android app")
        }
    }

    suspend fun close() = mcp.close()
}
