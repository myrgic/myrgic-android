package com.myrgic.stage.tasker

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import com.myrgic.stage.StageApp
import com.myrgic.stage.core.Bridge
import com.myrgic.stage.core.Grant
import com.myrgic.stage.core.Line
import com.myrgic.stage.core.Room
import com.myrgic.stage.ui.StageTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class TaskerTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as StageApp

    /** Sends what Tasker sends, and returns the result code and the variables that come back. */
    private fun fire(bundle: Bundle?): Pair<Int, Bundle?> {
        var got: Pair<Int, Bundle?>? = null
        val last = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                got = resultCode to getResultExtras(true).getBundle(Protocol.VARIABLES)
            }
        }
        val intent = Intent(Protocol.FIRE).setComponent(ComponentName(app, FireReceiver::class.java)).putExtra(Protocol.BUNDLE, bundle)
        app.sendOrderedBroadcast(intent, null, last, null, 77, null, null)
        val end = System.currentTimeMillis() + 10_000
        while (got == null && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        return got ?: error("no answer")
    }

    @Test fun anotherAppWithoutATokenIsRefused() {
        for (bundle in listOf(null, Bundle(), Bundle().apply { putString("token", "guess"); putString("text", "hi") })) {
            val (code, vars) = fire(bundle)
            assertEquals(Protocol.FAILED, code)
            assertTrue(vars!!.getString("%errmsg")!!.startsWith("Not allowed"))
        }
    }

    @Test fun aGrantIsKnownButNeedsASignIn() {
        val grant = Grant(Grant.newToken(), Grant.Kind.POST, "r1", "Room").also(app.grants::put)
        val (code, vars) = fire(Protocol.setUp(grant, "hi").getBundleExtra(Protocol.BUNDLE))
        assertEquals(Protocol.FAILED, code)
        assertEquals("Myrgic is not signed in.", vars!!.getString("%errmsg"))
    }

    @Test fun signingOutEndsEveryGrant() {
        val grant = Grant(Grant.newToken(), Grant.Kind.POST, "r1", "Room").also(app.grants::put)
        assertEquals(grant, app.grants.get(grant.token))
        app.connect(null)
        assertNull(app.grants.get(grant.token))
    }

    @Test fun linesBecomeATaskerArray() {
        fun line(id: String, text: String) = Line(id, 1, "cog", text, null, false, emptyList(), null)
        val (code, extras) = Protocol.result(Bridge.Answer.Lines(listOf(line("1", "a"), line("2", "b")), more = false))
        val vars = extras.getBundle(Protocol.VARIABLES)!!
        assertEquals(Protocol.OK, code)
        assertEquals(listOf("2", "a", "b", "cog"), listOf("%stage_count", "%stage_text1", "%stage_text2", "%stage_from2").map(vars::getString))
    }

    @Test fun theSetupScreenClosesForACallerItCannotName() {
        val activity = Robolectric.buildActivity(PostSetup::class.java, Intent(Protocol.EDIT)).create().get()
        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
    }

    @Test fun nothingIsAllowedUntilARoomIsPicked() {
        var allowed: Triple<String, String, Boolean>? = null
        val rooms = Rooms.Here(listOf(Room("a1", "Greenhouse", null), Room("a2", "Tide tables", null)))
        compose.setContent {
            StageTheme { SetupScreen(Grant.Kind.POST, "net.dinglisch.android.taskerm", rooms, "") { r, t, o -> allowed = Triple(r.id, t, o) } }
        }
        compose.onNodeWithContentDescription("What to post. Tasker variables work here.").performTextInput("Battery at %BATT")
        compose.onNodeWithText("Allow").assertIsNotEnabled()
        compose.onNodeWithText("○ Greenhouse").performClick()
        compose.onRoot().captureRoboImage("build/screens/tasker-post.png")
        compose.onNodeWithText("Allow").performClick()
        assertEquals(Triple("a1", "Battery at %BATT", false), allowed)
    }
}
