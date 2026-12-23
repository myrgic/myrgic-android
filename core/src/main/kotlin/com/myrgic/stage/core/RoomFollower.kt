package com.myrgic.stage.core

import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class RoomState(
    val lines: List<Line> = emptyList(),
    val cards: List<Card> = emptyList(),
    /** Earlier lines exist that this view does not hold. */
    val older: Boolean = false,
    val activity: Activity = Activity(agentBusy = false, workersBusy = false),
    val loaded: Boolean = false,
    /** Set while the room cannot be followed; the last known content stays. */
    val problem: StageException? = null,
    /** The room's record is damaged, so the copy is incomplete. */
    val gaps: Boolean = false,
)

/** Keeps each room's binding, so that opening a room again does not attach again. */
interface BindingStore {
    fun get(roomId: String): String?
    fun put(roomId: String, binding: String)

    class InMemory : BindingStore {
        private val held = ConcurrentHashMap<String, String>()
        override fun get(roomId: String) = held[roomId]
        override fun put(roomId: String, binding: String) {
            held[roomId] = binding
        }
    }
}

/**
 * One room, followed live. It starts at the newest lines rather than
 * replaying the room: the cursor is taken first, then the lines and the board
 * are read, so nothing that lands in between is missed.
 */
class RoomFollower(
    private val api: StageApi,
    private val roomId: String,
    private val bindings: BindingStore = BindingStore.InMemory(),
) {
    private val _state = MutableStateFlow(RoomState())
    val state: StateFlow<RoomState> = _state.asStateFlow()

    private val attaching = Mutex()

    private var cursor: String? = null
    private var boardStale = false

    /** Runs until cancelled, or until the link is refused. */
    suspend fun follow() {
        var failures = 0
        while (true) {
            try {
                if (cursor == null) start()
                failures = 0
                while (true) step()
            } catch (e: StageException) {
                _state.update { it.copy(problem = e) }
                if (e is StageException.Unauthorized) return
                if (e is StageException.Refused && !e.retryable) {
                    // A bad binding was already renewed in withBinding, so what is left is
                    // the cursor or the room. Start over from the newest lines.
                    cursor = null
                }
                failures++
                delay(minOf(30, 1 shl minOf(failures, 5)).seconds)
            }
        }
    }

    private suspend fun start() {
        val now = withBinding { api.events(it, "now", 0) }
        val newest = withBinding { api.newest(it) }
        val cards = withBinding { api.board(it) }
        _state.update {
            it.copy(
                lines = merge(emptyList(), newest.lines), cards = cards, older = newest.older,
                activity = newest.activity, loaded = true, problem = null, gaps = now.gaps,
            )
        }
        cursor = now.cursor
    }

    private suspend fun step() {
        val page = withBinding { api.events(it, cursor!!, waitS = WAIT_S) }
        // Mid-replay a card can show an outdated field, so the board waits for the last page.
        boardStale = boardStale || page.boardTouched
        val cards = if (boardStale && !page.more) withBinding { api.board(it) } else null
        val activity = withBinding { api.activity(it) }
        _state.update {
            it.copy(
                lines = merge(it.lines, page.lines), cards = cards ?: it.cards,
                activity = activity, problem = null, gaps = it.gaps || page.gaps,
            )
        }
        if (cards != null) boardStale = false
        cursor = page.cursor
    }

    suspend fun post(text: String, wakeAgent: Boolean): Posted = withBinding { api.post(it, text, wakeAgent) }

    suspend fun runs(): List<Run> = withBinding { api.runs(it) }

    suspend fun runText(runId: String): RunText = withBinding { api.runText(it, runId) }

    suspend fun stopRun(runId: String) = withBinding { api.stopRun(it, runId) }

    /** Replaces a cut line with its whole text. */
    suspend fun expand(messageId: String) {
        val rev = _state.value.lines.firstOrNull { it.id == messageId }?.rev ?: return
        val text = withBinding { api.fullText(it, messageId) }
        _state.update { s ->
            s.copy(lines = s.lines.map { if (it.id == messageId && it.rev == rev) it.copy(text = text, truncated = false) else it })
        }
    }

    /** Runs [block] with a binding, attaching again once if the kernel no longer knows it. */
    private suspend fun <T> withBinding(block: suspend (String) -> T): T {
        val held = attach(stale = null)
        return try {
            block(held)
        } catch (e: StageException.Refused) {
            // The refusal comes before any write, so a repeat is safe for posts too.
            if (!e.message.orEmpty().startsWith("unknown binding")) throw e
            block(attach(stale = held))
        }
    }

    private suspend fun attach(stale: String?): String = attaching.withLock {
        bindings.get(roomId)?.takeIf { it != stale } ?: api.attach(roomId).also { bindings.put(roomId, it) }
    }

    companion object {
        internal const val WAIT_S = 25

        /** Folds by id: an edit is the same id with a higher rev and keeps its place. */
        internal fun merge(have: List<Line>, new: List<Line>): List<Line> {
            if (new.isEmpty()) return have
            val byId = LinkedHashMap<String, Line>()
            have.forEach { byId[it.id] = it }
            new.forEach { line ->
                val old = byId[line.id]
                if (old == null || line.rev > old.rev) byId[line.id] = line
            }
            return byId.values.toList()
        }
    }
}
