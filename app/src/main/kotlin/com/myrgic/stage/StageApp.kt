package com.myrgic.stage

import android.app.Application
import androidx.core.content.edit
import com.myrgic.stage.core.Bridge
import com.myrgic.stage.core.Grant
import com.myrgic.stage.core.GrantStore
import com.myrgic.stage.core.McpClient
import com.myrgic.stage.core.Releases
import com.myrgic.stage.core.StageAccess
import com.myrgic.stage.core.StageAccount
import com.myrgic.stage.core.StageApi
import com.myrgic.stage.core.StageLink
import com.myrgic.stage.core.StageTokens

/** The one connection of this process. A refresh token works once, so the screens and the bridge must not each hold the sign-in. */
class Connection(val access: StageAccess) {
    val api = StageApi(McpClient(access, version = BuildConfig.VERSION_NAME))
}

class StageApp : Application() {
    val vault by lazy { Vault(this) }

    /** Null in a build that does not name a repository to update from. */
    val updater by lazy { BuildConfig.UPDATE_REPO.ifEmpty { null }?.let { Updater(this, Releases(it)) } }

    private var loaded = false
    private var held: Connection? = null

    @Synchronized fun connection(): Connection? {
        if (!loaded) {
            loaded = true
            held = vault.load()?.let { stored ->
                StageTokens.parse(stored)?.let(::account) ?: (StageLink.parse(stored) as? StageLink.Parsed.Ok)?.link
            }?.let(::Connection)
        }
        return held
    }

    fun account(tokens: StageTokens) = StageAccount(tokens) { vault.save(it.reveal()) }

    /** A new sign-in, or none. What automation apps were allowed belonged to the old one, so it ends. */
    @Synchronized fun connect(access: StageAccess?): Connection? {
        loaded = true
        grantPrefs.edit(commit = true) { clear() }
        held = access?.let(::Connection)
        return held
    }

    private val grantPrefs by lazy { getSharedPreferences("grants", MODE_PRIVATE) }

    val grants = object : GrantStore {
        override fun get(token: String) = grantPrefs.getString(token, null)?.let { Grant.parse(token, it) }
        override fun put(grant: Grant) = grantPrefs.edit { putString(grant.token, grant.reveal()) }
    }

    val bridge by lazy { Bridge(grants, vault.bindings) }
}
