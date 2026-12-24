package com.myrgic.stage

import android.app.Application

class StageApp : Application() {
    val vault by lazy { Vault(this) }

    /** Null where a store updates the app. */
    val updates by lazy { updates(this) }
}
