package com.mukutobi233.island

import android.app.Application
import com.mukutobi233.island.ui.LsposedBridge

class MukuIslandApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LsposedBridge.init(this)
    }
}
