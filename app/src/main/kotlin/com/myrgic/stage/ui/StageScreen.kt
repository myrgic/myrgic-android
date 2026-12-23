package com.myrgic.stage.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myrgic.stage.RoomsState
import com.myrgic.stage.UiState
import com.myrgic.stage.core.Room
import com.myrgic.stage.core.Run

/** Everything a screen can ask for. */
class StageActions(
    val connect: (String) -> Unit = {},
    val disconnect: () -> Unit = {},
    val refreshRooms: () -> Unit = {},
    val openRoom: (Room) -> Unit = {},
    val closeRoom: () -> Unit = {},
    val setDraft: (String) -> Unit = {},
    val setWakeAgent: (Boolean) -> Unit = {},
    val send: () -> Unit = {},
    val dismissNotice: () -> Unit = {},
    val expand: (String) -> Unit = {},
    val loadRuns: () -> Unit = {},
    val openRun: (Run) -> Unit = {},
    val closeRun: () -> Unit = {},
    val stopRun: (Run) -> Unit = {},
)

@Composable
fun StageScreen(state: UiState, on: StageActions) {
    Box(Modifier.fillMaxSize().background(Tokens.bg).windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
        // One column on every width: a tablet gets margins, not longer lines.
        Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            val open = state.open
            when {
                state.host == null -> ConnectScreen(state.connecting, state.connectProblem, on.connect)
                open == null -> RoomsScreen(state.host, state.approvalsUrl, state.rooms, on)
                open.run != null -> {
                    BackHandler(onBack = on.closeRun)
                    RunScreen(open.run, on)
                }
                else -> {
                    BackHandler(onBack = on.closeRoom)
                    RoomScreen(open, on)
                }
            }
        }
    }
}

@Composable
private fun ConnectScreen(connecting: Boolean, problem: String?, connect: (String) -> Unit) {
    // Not saveable: a key does not belong in the saved instance state.
    var link by remember { mutableStateOf("") }
    var shown by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Spacer(Modifier.height(32.dp))
        Mark(Modifier.size(144.dp))
        Text("myrgic", Modifier.padding(top = 24.dp), style = Type.wordmark)
        Text("Rooms and runs on the Stage.", Modifier.padding(top = 4.dp), style = Type.body, color = Tokens.fg3)
        Spacer(Modifier.height(40.dp))
        Text("Connector link", Modifier.padding(bottom = 8.dp), style = Type.small)
        Field(
            link, { link = it }, "https://…/mcp-connector/…/mcp", singleLine = true,
            transformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
            keyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            actions = KeyboardActions(onGo = { connect(link) }),
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Link(if (shown) "Hide link" else "Show link", { shown = !shown }, Modifier.offset(x = (-12).dp), color = Tokens.fg3)
            Action(if (connecting) "Connecting…" else "Connect", { connect(link) }, enabled = link.isNotBlank() && !connecting, primary = true)
        }
        if (problem != null) Notice(problem, Modifier.padding(top = 16.dp))
        Text(
            "The owner makes the link on the Stage. It holds a key, so it is stored encrypted on this device and sent only to the Stage it names.",
            Modifier.padding(top = 24.dp), style = Type.small,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoomsScreen(host: String, approvalsUrl: String?, state: RoomsState, on: StageActions) {
    var query by rememberSaveable { mutableStateOf("") }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val browser = LocalUriHandler.current
    val found = remember(state.rooms, query) { state.rooms.filter { it.title.contains(query.trim(), ignoreCase = true) } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Rooms", style = Type.h2)
                Text(host, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (approvalsUrl != null) Link("Approvals ↗", { runCatching { browser.openUri(approvalsUrl) } })
            Link("Disconnect", { leaving = true }, color = Tokens.fg3)
        }
        Field(query, { query = it }, "Find a room", Modifier.padding(horizontal = 24.dp, vertical = 16.dp), singleLine = true)
        state.problem?.let { Notice(it, action = "Try again", onAction = on.refreshRooms) }
        PullToRefreshBox(state.loading, on.refreshRooms, Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                items(found, key = { it.id }) { room ->
                    Row(
                        Modifier.fillMaxWidth().clickable { on.openRoom(room) }.padding(horizontal = 24.dp, vertical = 16.dp),
                        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
                    ) {
                        Text(room.title, Modifier.weight(1f), style = Type.body, color = Tokens.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(ago(room.lastActivity), style = Type.small)
                    }
                    HorizontalDivider(color = Tokens.border)
                }
                if (found.isEmpty() && !state.loading && state.problem == null) item {
                    if (state.rooms.isEmpty()) Empty("No rooms on this link", "Rooms appear here once the link may open them.")
                    else Empty("No room by that name", "The search looks at room titles only.")
                }
            }
        }
    }

    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text("Remove this link?", style = Type.h3) },
        text = { Text("The key is erased from this device. It stays valid on the Stage until the owner revokes it.", style = Type.body) },
        confirmButton = { Link("Remove link", { leaving = false; on.disconnect() }) },
        dismissButton = { Link("Keep it", { leaving = false }, color = Tokens.fg3) },
        containerColor = Tokens.bgElevated,
    )
}
