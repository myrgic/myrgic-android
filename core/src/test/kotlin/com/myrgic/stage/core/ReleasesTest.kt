package com.myrgic.stage.core

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ReleasesTest {
    private val server = MockWebServer()
    private val apk = ByteArray(300_000) { (it * 31).toByte() }
    private var served = apk
    private var digest: String? = "sha256:" + MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private var tag = "v0.4.0"
    private var status = 200
    private val file = File.createTempFile("update", ".apk")
    private val releases by lazy { Releases("o/r", api = "http://127.0.0.1:${server.port}/".toHttpUrl()) }

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/repos/o/r/releases/latest" -> MockResponse(
                    code = status,
                    body = """{"tag_name":"$tag","html_url":"https://github.com/o/r/releases/tag/$tag","assets":[
                        {"name":"notes.txt","size":1,"digest":null,"browser_download_url":"http://127.0.0.1:${server.port}/notes"},
                        {"name":"myrgic-0.4.0.apk","size":${apk.size},"digest":${digest?.let { "\"$it\"" }},"browser_download_url":"http://127.0.0.1:${server.port}/dl"}]}""",
                )
                "/dl" -> MockResponse.Builder().code(302).setHeader("Location", "/storage").build()
                "/storage" -> MockResponse.Builder().body(Buffer().write(served)).build()
                else -> error(request.url)
            }
        }
        server.start()
    }

    @After fun stop() {
        server.close()
        file.delete()
    }

    private fun latest() = runBlocking { releases.latest() }
    private fun download() = runBlocking { releases.download(latest()!!, file) }

    @Test fun `finds the newest release and downloads it whole`() {
        val release = latest()!!
        assertEquals("0.4.0", release.version)
        var seen = 0f
        runBlocking { releases.download(release, file) { seen = it } }
        assertArrayEquals(apk, file.readBytes())
        assertEquals(1f, seen)
    }

    @Test fun `keeps nothing of a download that was changed, shortened or lengthened`() {
        for (bad in listOf(apk.copyOf().also { it[7] = 9 }, apk.copyOf(apk.size - 1), apk + 1)) {
            served = bad
            assertThrows(UpdateException::class.java) { download() }
            assertFalse(file.exists())
        }
    }

    @Test fun `takes no release without a checksum, an app or a readable version`() {
        digest = null
        assertThrows(UpdateException::class.java) { latest() }
        tag = "v0.5.0"
        assertThrows(UpdateException::class.java) { latest() }
        tag = "nightly"
        assertThrows(UpdateException::class.java) { latest() }
    }

    @Test fun `no release is not an error, and a limit is`() {
        status = 404
        assertNull(latest())
        status = 403
        assertThrows(UpdateException::class.java) { latest() }
    }

    @Test fun `compares versions by number`() {
        val release = latest()!!
        assertTrue(release.newerThan("0.3.9"))
        assertFalse(release.newerThan("0.4.0"))
        assertFalse(release.newerThan("0.4"))
        assertFalse(release.newerThan("0.10.0"))
    }
}
