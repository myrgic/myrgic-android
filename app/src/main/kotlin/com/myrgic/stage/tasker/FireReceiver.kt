package com.myrgic.stage.tasker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.myrgic.stage.StageApp
import com.myrgic.stage.core.Bridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Where an automation app runs an action. Any app can call it, so nothing in
 * the intent is believed but a token that names a grant. The answer goes back
 * only as the result of the broadcast: Tasker's other way, an intent that the
 * plugin sends for it, would let any app have this one send intents.
 */
class FireReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Protocol.FIRE || !isOrderedBroadcast) return
        val bundle = runCatching { intent.getBundleExtra(Protocol.BUNDLE)?.also { it.keySet() } }.getOrNull()
        val app = context.applicationContext as StageApp
        val pending = goAsync()
        scope.launch {
            val answer = runCatching {
                withTimeoutOrNull(LIMIT_MS) {
                    app.bridge.run(app.connection()?.api, bundle?.getString(Protocol.TOKEN), bundle?.getString(Protocol.TEXT))
                } ?: Bridge.Answer.No("The Stage took too long. A line may or may not have been posted.")
            }.getOrElse { Bridge.Answer.No("Myrgic could not do this.") }
            val (code, extras) = Protocol.result(answer)
            pending.setResult(code, null, extras)
            pending.finish()
        }
    }

    private companion object {
        /** Android stops a receiver after ten seconds. */
        const val LIMIT_MS = 8_000L
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
