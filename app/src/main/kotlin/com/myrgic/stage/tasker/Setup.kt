package com.myrgic.stage.tasker

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.myrgic.stage.StageApp
import com.myrgic.stage.core.Grant
import com.myrgic.stage.core.Room
import com.myrgic.stage.core.StageException
import com.myrgic.stage.ui.Action
import com.myrgic.stage.ui.Field
import com.myrgic.stage.ui.Notice
import com.myrgic.stage.ui.StageTheme
import com.myrgic.stage.ui.Tokens
import com.myrgic.stage.ui.Type

class PostSetup : Setup(Grant.Kind.POST)
class CheckSetup : Setup(Grant.Kind.CHECK)

/** The person sets up one action here, and with it what the automation app that opened the screen may do. */
abstract class Setup(private val kind: Grant.Kind) : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Known only when the caller waits for a result, which is also the only way the token can reach it.
        val caller = callingPackage ?: return finish()
        val app = application as StageApp
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        // A tap that another app's window covers does not count.
        window.decorView.filterTouchesWhenObscured = true
        val before = intent.getBundleExtra(Protocol.BUNDLE)?.getString(Protocol.TEXT)
        setContent {
            val rooms by produceState<Rooms>(Rooms.Loading) {
                val api = app.connection()?.api
                value = if (api == null) Rooms.No("Open Myrgic and sign in first.") else try {
                    Rooms.Here(api.listRooms().rooms)
                } catch (e: StageException) {
                    Rooms.No(e.message.orEmpty())
                }
            }
            StageTheme { SetupScreen(kind, caller, rooms, before.orEmpty(), ::allow) }
        }
    }

    private fun allow(room: Room, text: String, option: Boolean) {
        val post = kind == Grant.Kind.POST
        val grant = Grant(
            Grant.newToken(), kind, room.id, room.title,
            wakeAgent = post && option, ownerOnly = post || !option,
        )
        (application as StageApp).grants.put(grant)
        setResult(RESULT_OK, Protocol.setUp(grant, if (post) text else null))
        finish()
    }
}

sealed interface Rooms {
    data object Loading : Rooms
    data class Here(val rooms: List<Room>) : Rooms
    data class No(val why: String) : Rooms
}

@Composable
fun SetupScreen(kind: Grant.Kind, caller: String, rooms: Rooms, before: String, allow: (Room, String, Boolean) -> Unit) {
    val post = kind == Grant.Kind.POST
    var text by remember { mutableStateOf(before) }
    var room by remember { mutableStateOf<Room?>(null) }
    var option by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().background(Tokens.bg).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(if (post) "Post to a room" else "Check a room", Modifier.padding(top = 24.dp), style = Type.h2)
        Text(
            if (post) "$caller will be able to post in the room you pick, whenever it likes."
            else "$caller will be able to read new lines in the room you pick, whenever it likes.",
            style = Type.body,
        )
        if (post) Field(text, { text = it }, "What to post. Tasker variables work here.")
        when (rooms) {
            Rooms.Loading -> Text("Loading rooms", Modifier.weight(1f), style = Type.small)
            is Rooms.No -> Column(Modifier.weight(1f)) { Notice(rooms.why) }
            is Rooms.Here -> LazyColumn(Modifier.weight(1f)) {
                items(rooms.rooms, key = { it.id }) { r ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(r == room, role = Role.RadioButton) { room = r },
                        verticalAlignment = Alignment.CenterVertically,
                    ) { Text((if (r == room) "● " else "○ ") + r.title, style = Type.body, color = if (r == room) Tokens.fg else Tokens.fg2) }
                }
            }
        }
        Text(
            (if (option) "☑ " else "☐ ") + if (post) "Each post also wakes the room's agent" else "Include lines by agents and other people",
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(option, role = Role.Checkbox) { option = it }.padding(vertical = 14.dp),
            style = Type.body,
        )
        Action(
            "Allow", { room?.let { allow(it, text, option) } }, Modifier.fillMaxWidth().padding(bottom = 24.dp),
            enabled = room != null && (!post || text.isNotBlank()), primary = true,
        )
    }
}
