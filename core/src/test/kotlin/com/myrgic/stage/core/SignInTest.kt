package com.myrgic.stage.core

import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Sends requests for the Stage's fixed address to [to] instead, and keeps the Host header, as the tunnel does. */
internal fun stageAt(to: HttpUrl): OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
    val r = chain.request()
    val url = r.url.newBuilder().scheme(to.scheme).host(to.host).port(to.port).build()
    chain.proceed(r.newBuilder().url(url).header("Host", r.url.host).build())
}.build()

class SignInTest {
    private class MovingClock(var now: Instant) : Clock() {
        override fun instant() = now
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
    }

    private val clock = MovingClock(Instant.parse("2026-12-24T06:00:00Z"))
    private val server = MockWebServer()
    private val http get() = stageAt("http://127.0.0.1:${server.port}/".toHttpUrl())

    /** What the status poll answers, in order; the last one repeats. */
    private val polls = CopyOnWriteArrayList<(state: String) -> MockResponse>()
    private val forms = CopyOnWriteArrayList<Map<String, String>>()
    private var asked: HttpUrl? = null
    private var tokenAnswer: (Map<String, String>) -> MockResponse = { pair("2") }

    /** Access tokens the connector takes. */
    @Volatile private var good = setOf("oat_1", "oat_2")
    @Volatile private var mcpCalls = 0

    private fun json(body: String, code: Int = 200) = MockResponse(code = code, body = body)
    private fun pair(n: String) = json("""{"access_token":"oat_$n","token_type":"Bearer","expires_in":3600,"refresh_token":"ort_$n","scope":"mcp:connector"}""")
    private fun outcome(status: String, query: String) = json("""{"status":"$status","redirect":"com.myrgic.stage:/oauth/callback?$query"}""")

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (val path = request.url.encodedPath) {
                "/oauth/authorize" -> {
                    asked = request.url
                    json("""{"request_id":"oar-1","user_code":"K7M2QX","poll_secret":"psst","status_path":"/oauth/authorize/status/oar-1","expires_at":"2026-12-24T06:10:00Z","status":"pending"}""")
                }
                "/oauth/authorize/status/oar-1" -> {
                    assertEquals("psst", request.headers["X-Poll-Secret"])
                    val next = if (polls.size > 1) polls.removeAt(0) else polls[0]
                    next(asked!!.queryParameter("state")!!)
                }
                "/oauth/token" -> {
                    val form = "https://x.invalid/?${request.body!!.utf8()}".toHttpUrl()
                    val fields = form.queryParameterNames.associateWith { form.queryParameter(it)!! }
                    forms += fields
                    tokenAnswer(fields)
                }
                "/mcp" -> {
                    mcpCalls++
                    val token = request.headers["Authorization"]?.removePrefix("Bearer ")
                    if (token !in good) MockResponse(code = 401) else answer(request)
                }
                else -> error("unexpected $path")
            }
        }
        server.start()
    }

    private fun answer(request: RecordedRequest): MockResponse {
        val body = request.body!!.utf8()
        val id = Regex(""""id":(\d+)""").find(body)?.groupValues?.get(1) ?: return MockResponse(code = 202)
        val result = if ("initialize" in body) """{"protocolVersion":"2025-06-18"}"""
        else """{"content":[{"type":"text","text":"{\"rooms\":[],\"more\":false}"}]}"""
        return MockResponse.Builder().setHeader("Content-Type", "application/json").body("""{"jsonrpc":"2.0","id":$id,"result":$result}""").build()
    }

    @After fun stop() = server.close()

    private fun signIn(): StageTokens? = runBlocking {
        val s = StageSignIn(http, clock)
        var kept: StageTokens? = null
        s.finish(s.start()) { kept = it }
        kept
    }

    private fun account(tokens: StageTokens, saved: MutableList<StageTokens> = mutableListOf()) =
        StageAccount(tokens, http, clock) { saved += it }

    private val tokens get() = StageTokens("oat_1", "ort_1", clock.now.epochSecond + 3600)

    @Test fun `signs in once the owner approves`() {
        polls += { json("""{"status":"pending"}""", 202) }
        polls += { MockResponse(code = 502) }
        polls += { outcome("approved", "code=c0de&state=$it") }
        tokenAnswer = { pair("1") }
        val got = signIn()!!
        assertEquals(listOf("oat_1", "ort_1"), listOf(got.access, got.refresh))
        assertEquals(clock.now.epochSecond + 3600, got.expiresAt)

        val q = asked!!
        assertEquals("https://stage.myrgic.com/oauth/clients/stage-android", q.queryParameter("client_id"))
        assertEquals("https://stage.myrgic.com/mcp", q.queryParameter("resource"))
        val form = forms.single()
        assertEquals("c0de", form["code"])
        assertEquals(q.queryParameter("redirect_uri"), form["redirect_uri"])
        val hash = MessageDigest.getInstance("SHA-256").digest(form["code_verifier"]!!.encodeToByteArray())
        assertEquals(q.queryParameter("code_challenge"), Base64.getUrlEncoder().withoutPadding().encodeToString(hash))
    }

    @Test fun `says why a sign-in ended, and asks for no token`() {
        for ((status, query, words) in listOf(
            Triple("denied", "error=access_denied", "denied"),
            Triple("expired", "error=access_denied", "expired"),
            Triple("approved", "error=access_denied", "more than a minute"),
        )) {
            polls.clear()
            polls += { outcome(status, "$query&state=$it") }
            val e = assertThrows(StageException.Refused::class.java) { signIn() }
            assertTrue(e.message, words in e.message!!)
        }
        polls.clear()
        polls += { outcome("approved", "code=c0de&state=someone-else") }
        assertThrows(StageException.Refused::class.java) { signIn() }
        polls.clear()
        polls += { json("{}", 410) }
        assertThrows(StageException.Refused::class.java) { signIn() }
        assertTrue(forms.isEmpty())
    }

    @Test fun `waiting can stop and start again`() = runBlocking {
        polls += { json("""{"status":"pending"}""", 202) }
        val s = StageSignIn(http, clock)
        val p = s.start()
        var kept: StageTokens? = null
        val first = launch(Dispatchers.Default) { s.finish(p) { kept = it } }
        delay(100)
        first.cancel()
        first.join()
        assertNull(kept)
        polls.clear()
        polls += { outcome("approved", "code=c0de&state=$it") }
        s.finish(p) { kept = it }
        assertEquals("oat_2", kept!!.access)
    }

    @Test fun `many calls share one refresh, and the new pair is saved`() {
        clock.now += Duration.ofHours(1)
        val saved = mutableListOf<StageTokens>()
        val account = account(StageTokens("oat_1", "ort_1", clock.now.epochSecond), saved)
        runBlocking(Dispatchers.Default) { List(8) { async { account.bearer() } }.awaitAll() }.forEach { assertEquals("oat_2", it) }
        assertEquals("ort_1", forms.single()["refresh_token"])
        assertEquals("ort_2", StageTokens.parse(saved.single().reveal())!!.refresh)
    }

    @Test fun `a refused token is replaced once`() {
        good = setOf("oat_2")
        runBlocking { StageApi(McpClient(account(tokens), http)).listRooms() }
        assertEquals(1, forms.size)
    }

    @Test fun `an ended sign-in is told from a silent kernel`() {
        good = emptySet()
        tokenAnswer = { MockResponse(code = 503) }
        val api = StageApi(McpClient(account(tokens), http))
        assertThrows(StageException.Unreachable::class.java) { runBlocking { api.listRooms() } }
        tokenAnswer = { json("""{"error":"invalid_grant"}""", 400) }
        assertThrows(StageException.SignedOut::class.java) { runBlocking { api.listRooms() } }
    }

    @Test fun `tokens stay out of text`() {
        assertFalse("oat_1" in tokens.toString())
        assertNull(StageTokens.parse("https://stage.example/mcp-connector/k/mcp"))
    }
}
