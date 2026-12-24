package com.myrgic.stage.core

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** What can go wrong with an update, in words that can be shown. */
class UpdateException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** A published version of the app. */
class Release internal constructor(
    val version: String,
    /** Its page, with the notes. */
    val page: String,
    internal val apk: HttpUrl,
    internal val size: Long,
    internal val sha256: String,
) {
    fun newerThan(installed: String): Boolean {
        val (mine, theirs) = numbers(version) to numbers(installed)
        for (i in 0 until maxOf(mine.size, theirs.size)) {
            val d = (mine.getOrElse(i) { 0 }).compareTo(theirs.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    companion object {
        /** A release with nothing to download, for previews and tests of the screens. */
        operator fun invoke(version: String, page: String) = Release(version, page, "https://github.com/".toHttpUrl(), 0, "")

        internal fun numbers(version: String): List<Int> = version.split('.').map { it.toIntOrNull() ?: 0 }
    }
}

/**
 * The releases of a public GitHub repository, [repo] as `owner/name`. No
 * credential is involved, so a private repository looks like an empty one.
 *
 * What GitHub says here is not trusted to replace the app: the digest catches
 * a damaged download, and the signature on the APK decides whose it is.
 */
class Releases(repo: String, http: OkHttpClient = OkHttpClient(), api: HttpUrl = "https://api.github.com/".toHttpUrl()) {
    private val latest = api.newBuilder().addPathSegments("repos/$repo/releases/latest").build()

    // GitHub sends a download on to its storage host. Only from https to https.
    private val http = http.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(false)
        .build()

    /** The newest full release, or null when there is none. */
    suspend fun latest(): Release? {
        val request = Request.Builder().url(latest)
            .header("Accept", "application/vnd.github+json").header("User-Agent", "myrgic-android").build()
        val (head, body) = try {
            http.exchange(request)
        } catch (e: StageException.Unreachable) {
            throw UpdateException("GitHub did not answer.", e)
        }
        if (head.code == 404) return null
        if (head.code == 403 || head.code == 429) throw UpdateException("GitHub asks to wait before the next check.")
        if (head.code != 200) throw UpdateException("GitHub answered with HTTP ${head.code}.")
        val o = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: throw unreadable()
        val version = o.string("tag_name")?.removePrefix("v")?.takeIf { VERSION.matches(it) } ?: throw unreadable()
        val asset = o.objects("assets").singleOrNull { it.string("name") == "myrgic-$version.apk" }
            ?: throw UpdateException("Release $version has no app in it.")
        return Release(
            version = version,
            page = o.string("html_url") ?: throw unreadable(),
            apk = asset.string("browser_download_url")?.toHttpUrlOrNull()?.takeIf { it.isHttps || !latest.isHttps } ?: throw unreadable(),
            size = asset.long("size")?.takeIf { it in 1..MAX_BYTES } ?: throw unreadable(),
            sha256 = asset.string("digest")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
                ?: throw UpdateException("GitHub gives no checksum for release $version."),
        )
    }

    /** Downloads [release] to [file] and checks its size and digest. On any failure the file is gone. */
    suspend fun download(release: Release, file: File, progress: (Float) -> Unit = {}): Unit = withContext(Dispatchers.IO) {
        val hash = MessageDigest.getInstance("SHA-256")
        var done = false
        try {
            http.newCall(Request.Builder().url(release.apk).header("User-Agent", "myrgic-android").build()).await().use { answer ->
                if (answer.code != 200) throw UpdateException("The download answered with HTTP ${answer.code}.")
                var got = 0L
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    val body = answer.body.byteStream()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = body.read(buffer)
                        if (n < 0) break
                        got += n
                        if (got > release.size) throw damaged()
                        hash.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                        progress(got.toFloat() / release.size)
                    }
                }
                if (got != release.size) throw damaged()
            }
            if (!hash.digest().joinToString("") { "%02x".format(it) }.equals(release.sha256, ignoreCase = true)) throw damaged()
            done = true
        } catch (e: UpdateException) {
            throw e
        } catch (e: IOException) {
            throw UpdateException("The download was cut off.", e)
        } finally {
            if (!done) file.delete()
        }
    }

    private fun damaged() = UpdateException("The download does not match its checksum, so it was thrown away.")
    private fun unreadable() = UpdateException("GitHub described the release in a way this app cannot read.")

    private companion object {
        val VERSION = Regex("""\d+(\.\d+){1,3}""")
        const val MAX_BYTES = 200L * 1024 * 1024
    }
}
