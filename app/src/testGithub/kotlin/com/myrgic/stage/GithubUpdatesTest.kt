package com.myrgic.stage

import android.content.pm.PackageInfo
import android.content.pm.Signature
import com.myrgic.stage.core.Releases
import com.myrgic.stage.core.UpdateException
import java.io.File
import java.net.ServerSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What may replace the app, and what may not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class GithubUpdatesTest {
    private val key = Signature("aa01")
    private val other = Signature("bb02")

    @Suppress("DEPRECATION")
    private fun app(code: Int, name: String, vararg keys: Signature, id: String = "com.myrgic.stage") = PackageInfo().apply {
        packageName = id
        versionCode = code
        versionName = name
        signatures = arrayOf(*keys)
    }

    private val mine = app(3, "0.3.0", key)
    private fun refusal(next: PackageInfo) = GithubUpdates.refusal(mine, next, "0.4.0").orEmpty()

    @Test fun takesTheNextVersionWithTheSameKey() = assertEquals("", refusal(app(4, "0.4.0", key)))

    @Test fun refusesAnotherKey() {
        assertTrue(refusal(app(4, "0.4.0", other)).contains("not signed with this app's key"))
        assertTrue(refusal(app(4, "0.4.0", key, other)).contains("not signed with this app's key"))
        assertTrue(refusal(app(4, "0.4.0")).contains("not signed with this app's key"))
    }

    @Test fun refusesAnotherApp() = assertTrue(refusal(app(4, "0.4.0", key, id = "com.example")).contains("different app"))

    @Test fun refusesAVersionThatIsNotWhatTheReleaseSays() {
        assertTrue(refusal(app(3, "0.4.0", key)).contains("not the version"))
        assertTrue(refusal(app(4, "0.3.9", key)).contains("not the version"))
    }

    @Test fun aCancelledCheckCanBeAskedForAgain() = runBlocking {
        ServerSocket(0).use { silent ->
            val updates = GithubUpdates(
                RuntimeEnvironment.getApplication(),
                Releases("a/b", api = "http://127.0.0.1:${silent.localPort}/".toHttpUrl()), "0.3.0",
            )
            val check = launch(Dispatchers.IO) { updates.check() }
            withTimeout(10_000) { updates.state.first { it.step == UpdateState.Step.Checking } }
            check.cancel()
            withTimeout(20_000) { check.join() }
            assertEquals(UpdateState("0.3.0"), updates.state.value)
        }
    }

    @Test fun refusesAFileThatIsNotAnApp() {
        val file = File.createTempFile("update", ".apk").apply { writeText("not an app") }
        try {
            assertThrows(UpdateException::class.java) { GithubUpdates.verify(RuntimeEnvironment.getApplication(), file, "0.4.0") }
        } finally {
            file.delete()
        }
    }
}
