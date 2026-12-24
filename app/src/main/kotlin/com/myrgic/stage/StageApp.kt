package com.myrgic.stage

import android.app.Application
import com.myrgic.stage.core.Releases

class StageApp : Application() {
    val vault by lazy { Vault(this) }

    /** Null in a build that does not name a repository to update from. */
    val updater by lazy { BuildConfig.UPDATE_REPO.ifEmpty { null }?.let { Updater(this, Releases(it)) } }
}
