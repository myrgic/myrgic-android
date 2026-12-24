package com.myrgic.stage

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myrgic.stage.core.McpClient
import com.myrgic.stage.core.PendingSignIn
import com.myrgic.stage.core.Room
import com.myrgic.stage.core.RoomFollower
import com.myrgic.stage.core.RoomState
import com.myrgic.stage.core.Run
import com.myrgic.stage.core.RunText
import com.myrgic.stage.core.StageAccess
import com.myrgic.stage.core.StageAccount
import com.myrgic.stage.core.StageApi
import com.myrgic.stage.core.StageException
import com.myrgic.stage.core.StageLink
import com.myrgic.stage.core.StageSignIn
import com.myrgic.stage.core.StageTokens
import com.myrgic.stage.ui.StageActions
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RoomsState(val rooms: List<Room> = emptyList(), val loading: Boolean = false, val problem: String? = null)

data class RunsState(val runs: List<Run> = emptyList(), val loading: Boolean = false, val problem: String? = null)

data class OpenRun(val run: Run, val text: RunText? = null, val problem: String? = null)

data class OpenRoom(
    val room: Room,
    val content: RoomState = RoomState(),
    val runs: RunsState = RunsState(),
    val run: OpenRun? = null,
    val draft: String = "",
    val wakeAgent: Boolean = true,
    val sending: Boolean = false,
    val notice: String? = null,
)

/** A sign-in that waits for an answer on a paired screen. */
data class Approval(val code: String, val page: String)

data class UiState(
    val host: String? = null,
    val signedIn: Boolean = false,
    val approval: Approval? = null,
    val approvalsUrl: String? = null,
    val connecting: Boolean = false,
    val connectProblem: String? = null,
    val rooms: RoomsState = RoomsState(),
    val open: OpenRoom? = null,
)

class StageViewModel(app: Application) : AndroidViewModel(app) {
    private val vault = (app as StageApp).vault
    private val updater = getApplication<StageApp>().updater

    /** Null when this build does not update itself. */
    val update: StateFlow<UpdateState>? = updater?.state
    private var api: StageApi? = null
    private var follower: RoomFollower? = null
    private var mirror: Job? = null
    private var live: Job? = null
    private var visible = false
    private val signIns = StageSignIn()
    private var pending: PendingSignIn? = null
    private var waiting: Job? = null

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        vault.load()?.let { stored ->
            StageTokens.parse(stored)?.let(::account) ?: (StageLink.parse(stored) as? StageLink.Parsed.Ok)?.link
        }?.let {
            use(it)
            refreshRooms()
        }
    }

    private fun account(tokens: StageTokens) = StageAccount(tokens) { vault.save(it.reveal()) }

    private fun use(access: StageAccess) {
        api = StageApi(McpClient(access, version = BuildConfig.VERSION_NAME))
        _state.value = UiState(host = access.host, signedIn = access is StageAccount, approvalsUrl = access.approvalsUrl)
    }

    /** Asks for a sign-in. The owner answers it on a paired screen; [awaitApproval] picks the answer up. */
    fun signIn() {
        if (_state.value.connecting) return
        _state.update { it.copy(connecting = true, connectProblem = null) }
        waiting = viewModelScope.launch {
            try {
                val p = signIns.start()
                pending = p
                _state.update { it.copy(connecting = false, approval = Approval(p.code, p.consentUrl)) }
                waiting = null
                awaitApproval()
            } catch (e: StageException) {
                _state.update { it.copy(connecting = false, connectProblem = e.message) }
            }
        }
    }

    fun cancelSignIn() = endSignIn(null)

    private fun endSignIn(problem: String?) {
        waiting?.cancel()
        waiting = null
        pending = null
        _state.update { it.copy(connecting = false, approval = null, connectProblem = problem) }
    }

    /**
     * Waits only while the app is on screen. Android suspends an app that is
     * not, and the kernel hands the answer over once.
     */
    private fun awaitApproval() {
        val p = pending ?: return
        if (!visible || waiting?.isActive == true) return
        waiting = viewModelScope.launch {
            try {
                signIns.finish(p) { tokens ->
                    pending = null
                    vault.start(tokens.reveal())
                    use(account(tokens))
                    refreshRooms()
                }
            } catch (e: StageException) {
                endSignIn(e.message)
            }
        }
    }

    /** The Stage ended the sign-in: back to the first screen, which says so. */
    private fun signedOut(e: StageException) {
        disconnect()
        _state.update { it.copy(connectProblem = e.message) }
    }

    /** Checks the link against the Stage before it is stored. */
    fun connect(raw: String) {
        if (_state.value.connecting) return
        val link = when (val parsed = StageLink.parse(raw)) {
            is StageLink.Parsed.Bad -> return _state.update { it.copy(connectProblem = parsed.reason) }
            is StageLink.Parsed.Ok -> parsed.link
        }
        _state.update { it.copy(connecting = true, connectProblem = null) }
        viewModelScope.launch {
            val trial = StageApi(McpClient(link, version = BuildConfig.VERSION_NAME))
            try {
                trial.listRooms()
                vault.start(link.reveal())
                use(link)
                refreshRooms()
            } catch (e: StageException) {
                _state.update { it.copy(connecting = false, connectProblem = e.message) }
            } finally {
                trial.close()
            }
        }
    }

    fun disconnect() {
        closeRoom()
        val old = api
        api = null
        vault.clear()
        _state.value = UiState()
        viewModelScope.launch { old?.close() }
    }

    fun refreshRooms() {
        val api = api ?: return
        if (_state.value.rooms.loading) return
        _state.update { it.copy(rooms = it.rooms.copy(loading = true, problem = null)) }
        viewModelScope.launch {
            try {
                // Activity reorders the list between pages, so repeats are dropped by id.
                val rooms = LinkedHashMap<String, Room>()
                var offset = 0
                do {
                    val page = api.listRooms(offset)
                    page.rooms.forEach { rooms.putIfAbsent(it.id, it) }
                    offset += page.rooms.size
                } while (page.more && page.rooms.isNotEmpty())
                _state.update { it.copy(rooms = RoomsState(rooms.values.toList())) }
            } catch (e: StageException.SignedOut) {
                if (this@StageViewModel.api === api) signedOut(e)
            } catch (e: StageException) {
                _state.update { it.copy(rooms = it.rooms.copy(loading = false, problem = e.message)) }
            }
        }
    }

    fun checkForUpdate() {
        viewModelScope.launch { updater?.check() }
    }

    fun installUpdate() {
        viewModelScope.launch { updater?.install() }
    }

    fun actions() = StageActions(
        checkForUpdate = ::checkForUpdate, installUpdate = ::installUpdate,
        signIn = ::signIn, cancelSignIn = ::cancelSignIn, connect = ::connect, disconnect = ::disconnect, refreshRooms = ::refreshRooms,
        openRoom = ::openRoom, closeRoom = ::closeRoom,
        setDraft = ::setDraft, setWakeAgent = ::setWakeAgent, send = ::send, dismissNotice = ::dismissNotice,
        expand = { expand(it) },
        loadRuns = ::loadRuns, openRun = ::openRun, closeRun = ::closeRun, stopRun = { stopRun(it) },
    )

    fun openRoom(room: Room) {
        val api = api ?: return
        closeRoom()
        val f = RoomFollower(api, room.id, vault.bindings)
        follower = f
        _state.update { it.copy(open = OpenRoom(room)) }
        mirror = viewModelScope.launch { f.state.collect { s ->
            val problem = s.problem
            if (problem is StageException.SignedOut) signedOut(problem) else updateRoom(f) { it.copy(content = s) }
        } }
        followWhileVisible()
    }

    fun closeRoom() {
        live?.cancel()
        mirror?.cancel()
        live = null
        mirror = null
        follower = null
        _state.update { it.copy(open = null) }
    }

    /** The room is followed only while the app is on screen. */
    fun setVisible(now: Boolean) {
        if (visible == now) return
        visible = now
        if (now) {
            if (_state.value.open == null) refreshRooms()
            followWhileVisible()
            awaitApproval()
            viewModelScope.launch { updater?.checkDaily() }
        } else {
            // A request that is still being made may finish; only the wait stops.
            if (pending != null) {
                waiting?.cancel()
                waiting = null
            }
            live?.cancel()
            live = null
        }
    }

    private fun followWhileVisible() {
        val f = follower ?: return
        if (visible && live?.isActive != true) live = viewModelScope.launch { f.follow() }
    }

    fun setDraft(text: String) = updateRoom { it.copy(draft = text) }

    fun setWakeAgent(on: Boolean) = updateRoom { it.copy(wakeAgent = on) }

    fun dismissNotice() = updateRoom { it.copy(notice = null) }

    fun send() {
        val open = _state.value.open ?: return
        val text = open.draft.trim()
        if (text.isEmpty() || open.sending) return
        updateRoom { it.copy(sending = true, notice = null) }
        inRoom(onProblem = { e ->
            // The draft stays. Without an answer, the line may still have been written.
            val notice = if (e is StageException.Refused || e is StageException.Unauthorized) {
                "Not sent. ${e.message}"
            } else {
                "No answer came back, so the line may or may not be in the room. Check before sending it again."
            }
            updateRoom { it.copy(sending = false, notice = notice) }
        }) { f ->
            f.post(text, open.wakeAgent)
            updateRoom(f) { it.copy(sending = false, draft = if (it.draft.trim() == text) "" else it.draft) }
        }
    }

    fun expand(messageId: String) = inRoom { it.expand(messageId) }

    fun loadRuns() {
        updateRoom { it.copy(runs = it.runs.copy(loading = true, problem = null)) }
        inRoom(onProblem = { e -> updateRoom { it.copy(runs = it.runs.copy(loading = false, problem = e.message)) } }) { f ->
            val runs = f.runs()
            updateRoom(f) { it.copy(runs = RunsState(runs)) }
        }
    }

    fun openRun(run: Run) {
        updateRoom { it.copy(run = OpenRun(run)) }
        inRoom(onProblem = { e -> updateRun(run.id) { it.copy(problem = e.message) } }) { f ->
            val text = f.runText(run.id)
            updateRun(run.id, f) { it.copy(text = text) }
        }
    }

    fun closeRun() = updateRoom { it.copy(run = null) }

    fun stopRun(run: Run) = inRoom(onProblem = { e -> updateRun(run.id) { it.copy(problem = e.message) } }) { f ->
        f.stopRun(run.id)
        val runs = f.runs()
        updateRoom(f) { it.copy(runs = RunsState(runs)) }
        runs.firstOrNull { it.id == run.id }?.let { now -> updateRun(run.id, f) { it.copy(run = now) } }
    }

    private fun inRoom(
        onProblem: (StageException) -> Unit = { e -> updateRoom { it.copy(notice = e.message) } },
        block: suspend (RoomFollower) -> Unit,
    ) {
        val f = follower ?: return
        viewModelScope.launch {
            try {
                block(f)
            } catch (e: StageException.SignedOut) {
                if (follower === f) signedOut(e)
            } catch (e: StageException) {
                if (follower === f) onProblem(e)
            }
        }
    }

    /** Changes the open room, unless [of] shows that it is no longer the one the change was for. */
    private fun updateRoom(of: RoomFollower? = follower, change: (OpenRoom) -> OpenRoom) {
        if (of === follower) _state.update { s -> s.open?.let { s.copy(open = change(it)) } ?: s }
    }

    private fun updateRun(id: String, of: RoomFollower? = follower, change: (OpenRun) -> OpenRun) =
        updateRoom(of) { r -> if (r.run?.run?.id == id) r.copy(run = change(r.run)) else r }
}
