package com.myrgic.stage.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Instant
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The Stage this app signs in to. The kernel admits a fixed list of clients by
 * these exact addresses (cogos `serve_stage_ui_oauth_door.go`), so they are
 * not settings.
 */
internal object StageSite {
    val mcp: HttpUrl = "https://stage.myrgic.com/mcp".toHttpUrl()
    const val CLIENT_ID = "https://stage.myrgic.com/oauth/clients/stage-android"

    /** Names this app to the kernel. Nothing opens it: the code arrives over [StageSignIn.finish]'s own connection. */
    const val REDIRECT = "com.myrgic.stage:/oauth/callback"
    const val SCOPE = "mcp:connector"

    fun at(path: String): HttpUrl = mcp.newBuilder().encodedPath(path).build()
}

/** A sign-in that waits for the owner's answer on a paired screen. */
class PendingSignIn internal constructor(
    /** Shown on both screens, so the owner can tell that the request is this phone's. */
    val code: String,
    internal val status: HttpUrl,
    internal val secret: String,
    internal val verifier: String,
    internal val state: String,
    internal val expires: Instant,
) {
    /** The Stage page that lists the request and takes the answer. */
    val consentUrl: String get() = StageSite.at("/oauth/consent").toString()

    override fun toString() = "PendingSignIn"
}

/** The authorization code flow with PKCE, with the kernel's own status poll in place of a browser redirect. */
class StageSignIn(http: OkHttpClient = OkHttpClient(), private val clock: Clock = Clock.systemUTC()) {
    private val http = OAuthHttp(http)

    /** Asks the Stage to raise a sign-in request. */
    suspend fun start(): PendingSignIn {
        val verifier = random()
        val state = random()
        val challenge = base64(MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray()))
        val url = StageSite.at("/oauth/authorize").newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", StageSite.CLIENT_ID)
            .addQueryParameter("redirect_uri", StageSite.REDIRECT)
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("resource", StageSite.mcp.toString())
            .addQueryParameter("scope", StageSite.SCOPE)
            .addQueryParameter("state", state)
            .build()
        val answer = http.send(Request.Builder().url(url).header("Accept", "application/json").build())
        if (answer.code == 429 || answer.code >= 500) throw StageException.Unreachable()
        if (answer.code != 200) {
            val why = answer.json?.string("error_description") ?: "HTTP ${answer.code}"
            throw StageException.Refused("This Stage does not take sign-ins from the app yet ($why).", retryable = false)
        }
        val o = answer.json ?: throw unreadable()
        return PendingSignIn(
            code = o.string("user_code") ?: throw unreadable(),
            status = o.string("status_path")?.takeIf { it.startsWith("/oauth/authorize/status/") }?.let(StageSite::at) ?: throw unreadable(),
            secret = o.string("poll_secret") ?: throw unreadable(),
            verifier = verifier,
            state = state,
            expires = o.string("expires_at")?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: throw unreadable(),
        )
    }

    /**
     * Waits for the owner's answer, collects the tokens and gives them to
     * [keep]. Once the answer is here, a cancellation no longer loses it.
     *
     * The kernel hands the answer over once, and the code in it lives 60
     * seconds. So this may be cancelled and called again while it waits, but
     * only a phone that is awake should wait: an answer sent to a suspended
     * app is lost.
     */
    suspend fun finish(pending: PendingSignIn, keep: (StageTokens) -> Unit) {
        while (true) {
            val answer = try {
                http.send(Request.Builder().url(pending.status).header("X-Poll-Secret", pending.secret).build())
            } catch (_: StageException.Unreachable) {
                null
            }
            when (answer?.code) {
                200 -> return withContext(NonCancellable) { keep(redeem(pending, answer.json ?: throw unreadable())) }
                202 -> continue
                404, 410 -> throw ended("The request is no longer open.")
            }
            // Its own clock may be off, so the phone gives the kernel two more minutes to say that the request expired.
            if (clock.instant() > pending.expires.plusSeconds(120)) throw ended("The request expired.")
            delay(RETRY_MS)
        }
    }

    private suspend fun redeem(pending: PendingSignIn, outcome: JsonObject): StageTokens {
        // HttpUrl reads only http addresses, and only the query matters here.
        val back = outcome.string("redirect")?.takeIf { it.startsWith("${StageSite.REDIRECT}?") }
            ?.let { "https://callback.invalid/?${it.substringAfter('?')}".toHttpUrlOrNull() } ?: throw unreadable()
        if (back.queryParameter("state") != pending.state) throw ended("The answer belongs to another request.")
        val code = back.queryParameter("code") ?: throw when (outcome.string("status")) {
            "denied" -> ended("The request was denied.")
            "approved" -> ended("The approval was more than a minute old when the app came back.")
            else -> ended("The request expired.")
        }
        val answer = http.token(
            "grant_type" to "authorization_code", "code" to code, "code_verifier" to pending.verifier,
            "client_id" to StageSite.CLIENT_ID, "redirect_uri" to StageSite.REDIRECT, "resource" to StageSite.mcp.toString(),
        )
        if (answer.code != 200) throw ended("The Stage approved the request but gave no token (HTTP ${answer.code}).")
        return answer.json?.let { StageTokens.fromAnswer(it, clock.instant().epochSecond) } ?: throw unreadable()
    }

    private fun ended(why: String) = StageException.Refused("$why Sign in again.", retryable = false)
    private fun unreadable() = StageException.Protocol("The Stage answered the sign-in with something this app cannot read.")
    private fun random() = base64(ByteArray(32).also(SecureRandom()::nextBytes))
    private fun base64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private companion object {
        const val RETRY_MS = 2_000L
    }
}

/** Requests to the kernel's sign-in routes. */
internal class OAuthHttp(http: OkHttpClient) {
    // The status poll is held for 25 s. A code or a refresh token works once, so nothing is repeated silently.
    private val http = http.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .build()

    class Answer(val code: Int, val json: JsonObject?)

    suspend fun token(vararg form: Pair<String, String>): Answer {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        return send(Request.Builder().url(StageSite.at("/oauth/token")).post(body).build())
    }

    suspend fun send(request: Request): Answer = withContext(Dispatchers.IO) {
        val (head, body) = http.exchange(request)
        Answer(head.code, runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull())
    }
}
