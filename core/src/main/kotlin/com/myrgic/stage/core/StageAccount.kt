package com.myrgic.stage.core

import java.time.Clock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** What a sign-in yields. Both tokens are credentials, so [toString] never shows them. */
class StageTokens internal constructor(internal val access: String, internal val refresh: String, internal val expiresAt: Long) {
    /** The tokens in full, for encrypted storage only. */
    fun reveal(): String = buildJsonObject {
        put("access", access)
        put("refresh", refresh)
        put("expires_at", expiresAt)
    }.toString()

    override fun toString() = "StageTokens"

    companion object {
        /** Reads what [reveal] wrote, or null when [stored] is something else. */
        fun parse(stored: String): StageTokens? {
            val o = runCatching { Json.parseToJsonElement(stored).jsonObject }.getOrNull() ?: return null
            return StageTokens(o.string("access") ?: return null, o.string("refresh") ?: return null, o.long("expires_at") ?: 0)
        }

        internal fun fromAnswer(o: JsonObject, now: Long): StageTokens? = StageTokens(
            o.string("access_token") ?: return null,
            o.string("refresh_token") ?: return null,
            now + (o.long("expires_in") ?: 0),
        )
    }
}

/**
 * A signed-in phone. The access token lives an hour and is exchanged with the
 * refresh token, which works once: the kernel takes a second use for theft and
 * ends the sign-in. So one exchange runs at a time, it is not interrupted when
 * the app leaves the screen, and [save] has the new pair before it is used.
 */
class StageAccount(
    tokens: StageTokens,
    http: OkHttpClient = OkHttpClient(),
    private val clock: Clock = Clock.systemUTC(),
    private val save: (StageTokens) -> Unit,
) : StageAccess() {
    private val http = OAuthHttp(http)
    private val turn = Mutex()
    private var tokens = tokens

    override val endpoint: HttpUrl get() = StageSite.mcp

    override suspend fun bearer(): String = turn.withLock {
        if (clock.instant().epochSecond >= tokens.expiresAt - EARLY) refresh()
        tokens.access
    }

    override suspend fun replace(token: String): String = turn.withLock {
        // Another call may have refreshed while this one was on its way.
        if (tokens.access == token) refresh()
        tokens.access
    }

    private suspend fun refresh() = withContext(NonCancellable) {
        val answer = http.token(
            "grant_type" to "refresh_token", "refresh_token" to tokens.refresh,
            "client_id" to StageSite.CLIENT_ID, "resource" to StageSite.mcp.toString(),
        )
        if (answer.code == 400 || answer.code == 401) throw StageException.SignedOut()
        if (answer.code != 200) throw StageException.Unreachable()
        val next = answer.json?.let { StageTokens.fromAnswer(it, clock.instant().epochSecond) }
            ?: throw StageException.Protocol("The Stage renewed the sign-in without a token.")
        save(next)
        tokens = next
    }

    private companion object {
        /** Seconds before the end at which a token is replaced. */
        const val EARLY = 60
    }
}
