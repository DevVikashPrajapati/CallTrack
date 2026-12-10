package com.vikash.vaultcalls

import android.app.Application

class App : Application() {
    override fun onCreate() { super.onCreate(); ShizukuBridge.init(this) }
}
