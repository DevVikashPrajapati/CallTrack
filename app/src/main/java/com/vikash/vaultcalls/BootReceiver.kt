package com.vikash.vaultcalls

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if ((i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) && Prefs.auto(c))
            try { ContextCompat.startForegroundService(c, Intent(c, CallMonitorService::class.java)) } catch (_: Exception) {}
    }
}
