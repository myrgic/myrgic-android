package com.myrgic.stage.core

import java.security.SecureRandom
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * One thing the person let an automation app do, in one room. The app holds
 * only [token]; what it stands for is kept here, so it cannot be widened from
 * outside. A caller of an exported entry point cannot be identified on
 * Android, so the token is what tells the automation app from any other app.
 */
data class Grant(
    val token: String,
    val kind: Kind,
    val roomId: String,
    val roomTitle: String,
    /** For [Kind.POST]: the line also wakes the room's agent. */
    val wakeAgent: Boolean = false,
    /** For [Kind.CHECK]: only lines the room's owner wrote. */
    val ownerOnly: Boolean = true,
    /** For [Kind.CHECK]: how far the automation app has read. */
    val cursor: String? = null,
) {
    enum class Kind { POST, CHECK }

    override fun toString() = "Grant($kind, $roomId)"

    fun reveal(): String = buildJsonObject {
        put("kind", kind.name)
        put("room", roomId)
        put("title", roomTitle)
        put("wake", wakeAgent)
        put("owner_only", ownerOnly)
        put("cursor", cursor)
    }.toString()

    companion object {
        fun newToken(): String = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

        fun parse(token: String, stored: String): Grant? {
            val o = runCatching { Json.parseToJsonElement(stored).jsonObject }.getOrNull() ?: return null
            return Grant(
                token, Kind.entries.firstOrNull { it.name == o.string("kind") } ?: return null,
                o.string("room") ?: return null, o.string("title").orEmpty(),
                o.bool("wake"), o.bool("owner_only"), o.string("cursor"),
            )
        }
    }
}

interface GrantStore {
    fun get(token: String): Grant?
    fun put(grant: Grant)
}

/** Carries out what an automation app asks for, within the grant it shows. */
class Bridge(private val grants: GrantStore, private val bindings: BindingStore) {
    private val checking = Mutex()

    sealed interface Answer {
        data class Posted(val messageId: String?) : Answer
        data class Lines(val lines: List<Line>, val more: Boolean) : Answer
        data class No(val reason: String) : Answer
    }

    suspend fun run(api: StageApi?, token: String?, text: String?): Answer {
        val grant = token?.let(grants::get) ?: return Answer.No("Not allowed. Set this action up again.")
        if (api == null) return Answer.No("Myrgic is not signed in.")
        return try {
            when (grant.kind) {
                Grant.Kind.POST -> post(api, grant, text.orEmpty().trim())
                Grant.Kind.CHECK -> checking.withLock { check(api, grants.get(token) ?: grant) }
            }
        } catch (e: StageException) {
            Answer.No(e.message.orEmpty())
        }
    }

    private suspend fun post(api: StageApi, grant: Grant, text: String): Answer {
        if (text.isEmpty()) return Answer.No("There is no text to post.")
        if (text.length > MAX_TEXT) return Answer.No("The text is longer than $MAX_TEXT characters.")
        // The kernel reads these as commands to the room's agent.
        if (text[0] == '/' || text[0] == '!') return Answer.No("A line from an automation cannot start with ${text[0]}")
        val posted = room(api, grant).use { api.post(it, text, grant.wakeAgent, typed = false) }
        return Answer.Posted(posted.messageId)
    }

    private suspend fun check(api: StageApi, grant: Grant): Answer {
        val room = room(api, grant)
        // The first check only marks the place, so that old lines set nothing off.
        var cursor = grant.cursor ?: return room.use { api.events(it, "now", 0) }.let {
            grants.put(grant.copy(cursor = it.cursor))
            Answer.Lines(emptyList(), more = false)
        }
        var pages = 0
        while (true) {
            val page = room.use { api.events(it, cursor, 0, PAGE) }
            cursor = page.cursor
            val lines = page.lines.filter { allows(grant, it) }
            if (lines.isNotEmpty() || !page.more || ++pages == MAX_PAGES) {
                grants.put(grant.copy(cursor = cursor))
                return Answer.Lines(lines, page.more)
            }
        }
    }

    private fun room(api: StageApi, grant: Grant) = RoomBinding(api, grant.roomId, bindings, SESSION)

    companion object {
        const val SESSION = "automation"
        const val MAX_TEXT = 4000
        private const val PAGE = 50
        private const val MAX_PAGES = 4

        /** This app's own lines never count, or an automation that posts would set itself off. */
        internal fun allows(grant: Grant, line: Line) =
            line.seat != "stage-android" && !line.isTurnError && (!grant.ownerOnly || line.from == OWNER)
    }
}
