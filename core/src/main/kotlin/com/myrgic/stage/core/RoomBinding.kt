package com.myrgic.stage.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The binding to one room, kept in [bindings] and made again when the kernel no longer knows it. */
internal class RoomBinding(
    private val api: StageApi,
    private val roomId: String,
    private val bindings: BindingStore,
    private val session: String? = null,
) {
    private val attaching = Mutex()
    private val key = if (session == null) roomId else "$session/$roomId"

    /** Runs [block] with a binding, attaching again once if the kernel no longer knows it. */
    suspend fun <T> use(block: suspend (String) -> T): T {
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
        bindings.get(key)?.takeIf { it != stale } ?: api.attach(roomId, session).also { bindings.put(key, it) }
    }
}
