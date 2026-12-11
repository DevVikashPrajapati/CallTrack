package com.vikash.vaultcalls

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * Android wakes this on every call state change, even if the app was closed (the method ShizuCallRecorder uses).
 * The service then registers its listener, which reports the current state at once and records from there.
 */
class CallStateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED || !Prefs.auto(c)) return
        val state = i.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        if (state == TelephonyManager.EXTRA_STATE_IDLE || AppState.monitoring) return
        Report.event(c, "call $state: service band thi, start kar rahe hain")
        try { ContextCompat.startForegroundService(c, Intent(c, CallMonitorService::class.java)) }
        catch (e: Exception) { Report.event(c, "service start BLOCKED: ${e.javaClass.simpleName}: ${e.message}") }
    }
}
