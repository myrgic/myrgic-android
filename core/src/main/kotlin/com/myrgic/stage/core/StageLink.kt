package com.myrgic.stage.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A Stage connector link: `https://<host>/mcp-connector/<key>/mcp`.
 * The key in the path is a credential, so [toString] never shows it.
 */
class StageLink private constructor(internal val endpoint: HttpUrl) {
    val host: String get() = endpoint.host

    /** The owner's approvals page on the same Stage. Approvals are only ever answered there. */
    val approvalsUrl: String get() = endpoint.newBuilder().encodedPath("/approvals").build().toString()

    /** The link in full, for encrypted storage only. */
    fun reveal(): String = endpoint.toString()

    override fun toString() = "StageLink($host)"

    sealed interface Parsed {
        data class Ok(val link: StageLink) : Parsed
        data class Bad(val reason: String) : Parsed
    }

    companion object {
        private val LOCAL = setOf("localhost", "127.0.0.1", "10.0.2.2")

        fun parse(raw: String): Parsed {
            val url = raw.trim().toHttpUrlOrNull()
                ?: return Parsed.Bad("Not a web address. A connector link starts with https://")
            if (!url.isHttps && url.host !in LOCAL) {
                return Parsed.Bad("The link holds a key, so it has to use https.")
            }
            val path = url.pathSegments.filter { it.isNotEmpty() }
            if (path.size !in 2..3 || path[0] != "mcp-connector" || (path.size == 3 && path[2] != "mcp")) {
                return Parsed.Bad("Not a connector link. The path should read /mcp-connector/<key>/mcp")
            }
            if (path[1] == "guest" || path[1] == "enroll") {
                return Parsed.Bad("Guest links do not open rooms yet. Use a connector link made by the owner.")
            }
            val clean = HttpUrl.Builder().scheme(url.scheme).host(url.host).port(url.port)
                .addPathSegment("mcp-connector").addPathSegment(path[1]).addPathSegment("mcp").build()
            return Parsed.Ok(StageLink(clean))
        }
    }
}
