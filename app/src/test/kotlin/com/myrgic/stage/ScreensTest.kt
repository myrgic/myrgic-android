package com.myrgic.stage

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import com.myrgic.stage.core.Activity
import com.myrgic.stage.core.Attachment
import com.myrgic.stage.core.Card
import com.myrgic.stage.core.Line
import com.myrgic.stage.core.Release
import com.myrgic.stage.core.Room
import com.myrgic.stage.core.RoomState
import com.myrgic.stage.core.Run
import com.myrgic.stage.core.RunText
import com.myrgic.stage.core.StageException
import com.myrgic.stage.ui.StageActions
import com.myrgic.stage.ui.StageScreen
import com.myrgic.stage.ui.StageTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Drives each screen with made-up rooms. Pictures land in app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private val now = System.currentTimeMillis() / 1000
    private val rooms = listOf(
        Room("a1", "Greenhouse", now - 20), Room("a2", "Ledger migration: plans, checks and the long tail of leftovers", now - 900),
        Room("a3", "Reading group", now - 7200), Room("a4", "Tide tables", now - 90000),
    )
    private fun line(id: String, from: String, text: String, ago: Long, cut: Boolean = false, files: List<Attachment> = emptyList(), seat: String? = null) =
        Line(id, 1, from, text, now - ago, cut, files, seat)

    private val content = RoomState(
        loaded = true, older = true, activity = Activity(agentBusy = true, workersBusy = false),
        lines = listOf(
            line("1", "sam", "Did the vents open on time this morning?", 4000),
            line("2", "cog", "They opened at 07:12, eleven minutes late. The timer still runs on winter hours, so sunrise and the schedule have drifted apart.\n\nA run is checking the last thirty days.", 3900, cut = true),
            line("3", "connector", "uploaded vents.csv", 600, files = listOf(Attachment("vents.csv", 48_213)), seat = "cog-duet"),
            line("4", "sys", "error: the turn was cut short", 300),
            line("5", "sam", "Move the schedule to sunrise.", 30),
        ),
        cards = listOf(
            Card("q", "questions", "open", "Keep the frost guard on overnight?", false),
            Card("t1", "tasks", "running", "Check thirty days of vent times against sunrise", false),
            Card("t2", "tasks", "done", "Replace the north sensor", false),
        ),
    )
    private val runs = listOf(
        Run("r1", "Check thirty days of vent times against sunrise", "running", null, "sonnet", now - 500, null, true),
        Run("r2", "Summarise the sensor log", "failed", "The log file was empty.", "haiku", now - 9000, now - 8800, false),
    )
    private val home = UiState(host = "stage.example", approvalsUrl = "https://stage.example/approvals", rooms = RoomsState(rooms))
    private val room = home.copy(open = OpenRoom(rooms[0], content, RunsState(runs)))

    @Before fun still() {
        android.provider.Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, "animator_duration_scale", 0f)
    }

    private fun show(state: UiState, on: StageActions = StageActions(), update: UpdateState? = null) =
        compose.setContent { StageTheme { StageScreen(state, on, update) } }
    private fun picture(name: String) = compose.onRoot().captureRoboImage("build/screens/$name.png")

    @Test fun connect() {
        var sent = ""
        show(UiState(connectProblem = "Not a web address. A connector link starts with https://"), StageActions(connect = { sent = it }))
        compose.onNodeWithText("Use a connector link instead").performClick()
        compose.onNodeWithText("Connect").assertIsNotEnabled()
        compose.onNodeWithContentDescription("https://…/mcp-connector/…/mcp").performTextInput("abc")
        picture("connect")
        compose.onNodeWithText("Connect").performClick()
        assertEquals("abc", sent)
    }

    @Test fun signIn() {
        var asked = false
        show(UiState(connectProblem = "The request was denied. Sign in again."), StageActions(signIn = { asked = true }))
        picture("sign-in")
        compose.onNodeWithText("Sign in").performClick()
        assertEquals(true, asked)
    }

    @Test fun approval() {
        var cancelled = false
        show(UiState(approval = Approval("K7M2QX", "https://stage.example/oauth/consent")), StageActions(cancelSignIn = { cancelled = true }))
        picture("approval")
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(true, cancelled)
    }

    @Test fun signingOutAsksFirst() {
        var gone = false
        show(home.copy(signedIn = true), StageActions(disconnect = { gone = true }))
        compose.onNodeWithText("Sign out").performClick()
        assertEquals(false, gone)
        compose.onNodeWithText("Sign out of the Stage").performClick()
        assertEquals(true, gone)
    }

    @Test fun rooms() {
        var opened: Room? = null
        show(home, StageActions(openRoom = { opened = it }))
        picture("rooms")
        compose.onNodeWithContentDescription("Find a room").performTextInput("tide")
        compose.onNodeWithText("Greenhouse").assertDoesNotExist()
        compose.onNodeWithText("Tide tables").performClick()
        assertEquals("a4", opened?.id)
    }

    @Test fun removingTheLinkAsksFirst() {
        var gone = false
        show(home, StageActions(disconnect = { gone = true }))
        compose.onNodeWithText("Disconnect").performClick()
        assertEquals(false, gone)
        compose.onNodeWithText("Remove link").performClick()
        assertEquals(true, gone)
    }

    @Test fun update() {
        var asked = false
        show(home, StageActions(installUpdate = { asked = true }), UpdateState("0.3.0", Release("0.4.0", "https://github.com/")))
        picture("update")
        compose.onNodeWithText("Update").performClick()
        assertEquals(true, asked)
    }

    @Test fun updateOnItsWay() {
        show(home, update = UpdateState("0.3.0", Release("0.4.0", "https://github.com/"), UpdateState.Step.Downloading(0.42f)))
        compose.onNodeWithText("Downloading 0.4.0, 42 %").assertExists()
        compose.onNodeWithText("Update").assertDoesNotExist()
    }

    @Test fun refusedUpdateSaysWhy() {
        show(UiState(), update = UpdateState("0.3.0", Release("0.4.0", "https://github.com/"), note = "The download is not signed with this app's key, so it was thrown away."))
        picture("update-refused")
        compose.onNodeWithText("Try again").assertExists()
    }

    @Test fun talk() {
        var expanded = ""
        show(room, StageActions(expand = { expanded = it }))
        picture("talk")
        compose.onNodeWithText("Send").assertIsNotEnabled()
        compose.onNodeWithText("Show the whole line").performClick()
        assertEquals("2", expanded)
    }

    @Test fun boardAndRuns() {
        var opened: Run? = null
        show(room, StageActions(openRun = { opened = it }))
        compose.onNodeWithText("BOARD").performClick()
        picture("board")
        compose.onNodeWithText("RUNS").performClick()
        picture("runs")
        compose.onNodeWithText("Summarise the sensor log").performClick()
        assertEquals("r2", opened?.id)
    }

    @Test fun runAsksBeforeItStops() {
        var stopped: Run? = null
        val text = RunText("Compare each day's opening time with sunrise and list the days that are off by more than five minutes.", "Nineteen of thirty days are late. The drift grows by about a minute a day.")
        show(room.copy(open = room.open!!.copy(run = OpenRun(runs[0], text))), StageActions(stopRun = { stopped = it }))
        picture("run")
        compose.onNodeWithText("Stop this run").performClick()
        assertEquals(null, stopped)
        compose.onNodeWithText("Stop the run").performClick()
        assertEquals("r1", stopped?.id)
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.5f) fun smallScreenLargeType() {
        show(room.copy(open = room.open!!.copy(
            content = content.copy(problem = StageException.Unreachable()), draft = "Move the schedule to sunrise, and keep the frost guard on.",
            notice = "No answer came back, so the line may or may not be in the room. Check before sending it again.",
        )))
        picture("small")
    }
}
