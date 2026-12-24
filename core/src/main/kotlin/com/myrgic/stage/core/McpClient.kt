package com.myrgic.stage.core

import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** What can go wrong between the app and the kernel, in words that can be shown. */
sealed class StageException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    /** The credential was refused. Trying again does not help. */
    open class Unauthorized(message: String) : StageException(message)

    /** The sign-in is over: it expired, or it was ended on the Stage. */
    class SignedOut : Unauthorized("The sign-in has ended. Sign in again.")

    /** No answer. Whether a write went through is not known. */
    class Unreachable(cause: Throwable? = null) : StageException("The Stage did not answer.", cause)

    /** The kernel answered with a refusal. */
    class Refused(message: String, val retryable: Boolean) : StageException(message)

    /** The kernel answered with something this client cannot read. */
    class Protocol(message: String) : StageException(message)
}

/**
 * The part of MCP's streamable HTTP transport that the Stage connector needs:
 * initialize once, call tools, and initialize again when the kernel has
 * forgotten the session (404).
 */
class McpClient(private val access: StageAccess, http: OkHttpClient = OkHttpClient(), private val version: String = "dev") {
    // A held room_events read lasts 25 s and stop_work can take 20 s.
    // No silent retries: post_message has no idempotency key.
    private val http = http.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .build()
    private val ids = AtomicLong()
    private val opening = Mutex()

    @Volatile
    private var session: Session? = null

    private class Session(val id: String?, val version: String)

    /** Calls a tool and returns the JSON object in its answer. */
    suspend fun callTool(name: String, arguments: JsonObject): JsonObject {
        val params = buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        }
        val first = openSession(stale = null)
        val result = try {
            request("tools/call", params, first)
        } catch (_: SessionGone) {
            // The kernel refused the request before it did anything, so one repeat is safe.
            try {
                request("tools/call", params, openSession(stale = first))
            } catch (_: SessionGone) {
                throw StageException.Protocol("The Stage keeps ending the session.")
            }
        }
        val text = result.array("content").firstNotNullOfOrNull { (it as? JsonObject)?.string("text") }
            ?: throw StageException.Protocol("$name answered without text.")
        if (result.bool("isError")) throw StageException.Refused(text, retryable = false)
        val answer = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw StageException.Protocol("$name answered with something other than JSON.")
        answer.string("error")?.let { throw StageException.Refused(it, answer.bool("retryable")) }
        return answer
    }

    /** Ends the session, so it does not count toward the key's 32. Best effort. */
    suspend fun close() {
        val s = opening.withLock { session.also { session = null } } ?: return
        if (s.id == null) return
        runCatching { http.exchange(builder(s, access.bearer()).delete().build()) }
    }

    private suspend fun openSession(stale: Session?): Session = opening.withLock {
        session?.takeIf { it !== stale }?.let { return it }
        session = null
        val params = buildJsonObject {
            put("protocolVersion", PROTOCOL)
            putJsonObject("capabilities") {}
            putJsonObject("clientInfo") {
                put("name", "myrgic-android")
                put("version", version)
            }
        }
        val id = ids.incrementAndGet()
        val (head, body) = post(message(id, "initialize", params), null)
        val result = readResult(head, body, id)
        val opened = Session(head.header("Mcp-Session-Id"), result.string("protocolVersion") ?: PROTOCOL)
        post(message(null, "notifications/initialized", null), opened)
        session = opened
        opened
    }

    private suspend fun request(method: String, params: JsonObject, s: Session): JsonObject {
        val id = ids.incrementAndGet()
        val (head, body) = post(message(id, method, params), s)
        return readResult(head, body, id)
    }

    private fun message(id: Long?, method: String, params: JsonObject?) = buildJsonObject {
        put("jsonrpc", "2.0")
        if (id != null) put("id", id)
        put("method", method)
        if (params != null) put("params", params)
    }

    private fun builder(s: Session?, token: String?) = Request.Builder().url(access.endpoint)
        .header("Accept", "application/json, text/event-stream")
        .apply {
            if (token != null) header("Authorization", "Bearer $token")
            if (s != null) {
                header("MCP-Protocol-Version", s.version)
                s.id?.let { header("Mcp-Session-Id", it) }
            }
        }

    private suspend fun post(message: JsonObject, s: Session?): Pair<Response, String> {
        // As bytes: for a string, OkHttp adds a charset to the type, and the kernel answers that with 415.
        val payload = message.toString().encodeToByteArray().toRequestBody(JSON)
        val token = access.bearer()
        var (head, body) = http.exchange(builder(s, token).post(payload).build())
        if (head.code == 401 && token != null) {
            // The kernel checks the token before it reads the request, so one repeat is safe.
            access.replace(token)?.let {
                val again = http.exchange(builder(s, it).post(payload).build())
                head = again.first
                body = again.second
            }
        }
        when {
            head.isSuccessful -> return head to body
            head.code == 404 && s?.id != null -> throw SessionGone()
            head.code == 401 && token != null -> throw StageException.SignedOut()
            head.code == 403 && token != null -> throw StageException.Unauthorized("The Stage knows this sign-in but does not let the app in.")
            head.code == 401 || head.code == 403 -> throw StageException.Unauthorized("The Stage refused this link. It may have been revoked.")
            head.code == 429 || head.code >= 500 -> throw StageException.Unreachable()
            else -> throw StageException.Protocol("The Stage answered with HTTP ${head.code}.")
        }
    }

    private fun readResult(head: Response, body: String, id: Long): JsonObject {
        val sse = head.header("Content-Type").orEmpty().startsWith("text/event-stream")
        val messages = if (sse) sseData(body) else sequenceOf(body)
        val answer = messages
            .mapNotNull { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
            .firstOrNull { it.long("id") == id }
            ?: throw StageException.Protocol("The Stage did not answer the request.")
        answer.obj("error")?.let {
            throw StageException.Refused(it.string("message") ?: "The Stage refused the call.", retryable = false)
        }
        return answer.obj("result") ?: throw StageException.Protocol("The Stage sent an empty answer.")
    }

    private class SessionGone : IOException()

    companion object {
        private const val PROTOCOL = "2025-06-18"
        private val JSON = "application/json".toMediaType()

        /** The data of each server-sent event in [body]; an event's data lines are joined. */
        internal fun sseData(body: String): Sequence<String> =
            body.replace("\r\n", "\n").split("\n\n").asSequence()
                .map { event ->
                    event.lineSequence().filter { it.startsWith("data:") }
                        .joinToString("\n") { it.removePrefix("data:").removePrefix(" ") }
                }
                .filter { it.isNotEmpty() }
    }
}

/** Sends [request] and reads the whole answer. No answer is [StageException.Unreachable]. */
internal suspend fun OkHttpClient.exchange(request: Request): Pair<Response, String> = withContext(Dispatchers.IO) {
    try {
        newCall(request).await().use { it to it.body.string() }
    } catch (e: IOException) {
        throw StageException.Unreachable(e)
    }
}

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) =
            cont.resume(response) { _, r, _ -> r.close() }
    })
}
