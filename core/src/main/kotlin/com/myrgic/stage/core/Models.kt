package com.myrgic.stage.core

import kotlinx.serialization.json.JsonObject

data class Room(val id: String, val title: String, val lastActivity: Long?)

data class RoomPage(val rooms: List<Room>, val total: Int, val more: Boolean)

data class Attachment(val name: String, val size: Long?)

/** The name `from` gives the room's owner. The contract calls it one fixed name; only the kernel sets it. */
const val OWNER = "chaz"

data class Line(
    val id: String,
    val rev: Long,
    val from: String,
    val text: String,
    val at: Long?,
    val truncated: Boolean,
    val files: List<Attachment>,
    /** The seat a `connector` line came through. */
    val seat: String?,
) {
    /** Contract, "Who spoke": the seat when `from` is `connector`, `from` otherwise. */
    val speaker: String get() = if (from == "connector") seat ?: from else from

    /** A turn that failed, was cut short or had no reply. */
    val isTurnError: Boolean get() = from == "sys" && text.startsWith("error: ")
}

data class Card(val id: String, val section: String, val state: String?, val text: String, val truncated: Boolean)

data class Run(
    val id: String,
    val title: String,
    val state: String,
    val reason: String?,
    val model: String?,
    val startedAt: Long?,
    val endedAt: Long?,
    val mine: Boolean,
)

data class RunText(val brief: String, val report: String?)

data class Activity(val agentBusy: Boolean, val workersBusy: Boolean)

internal data class Sync(val lines: List<Line>, val older: Boolean, val activity: Activity)

internal data class Events(val cursor: String, val lines: List<Line>, val boardTouched: Boolean, val more: Boolean, val gaps: Boolean)

data class Posted(val messageId: String?, val runId: String?)

internal fun JsonObject.toRoom() = string("id")?.let { Room(it, string("title").orEmpty().ifBlank { it }, seconds("last_activity_ts")) }

internal fun JsonObject.toLine(): Line? = string("id")?.let { id ->
    Line(
        id = id,
        rev = long("rev") ?: 0,
        from = string("from") ?: "unknown",
        text = string("text").orEmpty(),
        at = seconds("ts"),
        truncated = bool("truncated"),
        files = objects("files").map { Attachment(it.string("name") ?: "file", it.long("size")) },
        seat = obj("origin")?.let { it.string("actor") ?: it.string("label") },
    )
}

internal fun JsonObject.toCard() = string("id")?.let {
    Card(it, string("section") ?: "tasks", string("state"), string("text").orEmpty(), bool("truncated"))
}

internal fun JsonObject.toRun() = string("run_id")?.let {
    Run(
        it, string("title").orEmpty().ifBlank { it }, string("state") ?: "unknown", string("reason")?.ifBlank { null },
        string("model"), seconds("started_at"), seconds("ended_at"), bool("mine"),
    )
}
