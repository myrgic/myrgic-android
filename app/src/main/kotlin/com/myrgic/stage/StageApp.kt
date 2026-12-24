package com.myrgic.stage

import android.app.Application

class StageApp : Application() {
    val vault by lazy { Vault(this) }
}
