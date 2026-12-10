package com.vikash.vaultcalls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.CallLog
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.io.File

/** Foreground service: watches the call state and records every call through the Shizuku service. */
class CallMonitorService : Service() {
    private var tm: TelephonyManager? = null
    private var cb: Any? = null
    private val ui = Handler(Looper.getMainLooper())
    private var inCall = false
    private var file: File? = null
    private var startedAt = 0L
    @Volatile private var started = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.getBooleanExtra("stop", false) == true) { stopSelf(); return START_NOT_STICKY }
        val ch = "monitor"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(ch, "Call recording", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = Notification.Builder(this, ch).setContentTitle("Auto-record ON")
            .setContentText("Har call record hogi aur server par upload").setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
        AppState.monitoring = true
        if (cb == null) listen()
        ShizukuBridge.bind(this)
        return START_STICKY
    }

    private fun listen() {
        val t = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        tm = t
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val c = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) = onState(state)
                }
                cb = c; t.registerTelephonyCallback(mainExecutor, c)
            } else {
                @Suppress("DEPRECATION")
                val l = object : PhoneStateListener() {
                    @Deprecated("old API") override fun onCallStateChanged(state: Int, n: String?) = onState(state)
                }
                cb = l; @Suppress("DEPRECATION") t.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
            }
        } catch (e: SecurityException) { AppState.last = "Phone permission nahi mili" }
    }

    private fun onState(state: Int) {
        if (state == TelephonyManager.CALL_STATE_OFFHOOK && !inCall) { inCall = true; startRec() }
        else if (state == TelephonyManager.CALL_STATE_IDLE && inCall) { inCall = false; finishCall() }
    }

    private fun startRec() {
        val f = File(filesDir, "call_${System.currentTimeMillis()}.wav")
        file = f; startedAt = System.currentTimeMillis(); started = false
        Thread {
            val svc = ShizukuBridge.await(this, 5000)
            if (svc == null) { AppState.last = "Shizuku ready nahi hai, is call ki recording nahi hui"; return@Thread }
            try {
                val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)
                val err = svc.start(pfd, Prefs.source(this), 16000)
                pfd.close()
                if (err.isEmpty()) { started = true; AppState.recording = true; AppState.last = "Recording chal rahi hai..." }
                else AppState.last = "Recording start nahi hui: $err"
            } catch (e: Exception) { AppState.last = "Recording error: ${e.message}" }
        }.start()
    }

    private fun finishCall() {
        val endedAt = System.currentTimeMillis()
        val f = file; file = null
        var result = ""
        if (started) {
            try { result = ShizukuBridge.await(this, 1000)?.stop() ?: "" } catch (_: Exception) {}
            started = false; AppState.recording = false
        }
        val (pName, pNum) = Prefs.pending(this)
        ui.postDelayed({
            var dur = ((endedAt - startedAt) / 1000).toInt()
            var begin = startedAt; var number = ""; var name = ""; var direction = "outgoing"
            try {
                contentResolver.query(CallLog.Calls.CONTENT_URI,
                    arrayOf(CallLog.Calls.DURATION, CallLog.Calls.DATE, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME),
                    null, null, "${CallLog.Calls.DATE} DESC LIMIT 1")?.use {
                    if (it.moveToFirst()) {
                        dur = it.getInt(0); begin = it.getLong(1); number = it.getString(2) ?: ""
                        direction = if (it.getInt(3) == CallLog.Calls.INCOMING_TYPE) "incoming" else "outgoing"
                        name = it.getString(4) ?: ""
                    }
                }
            } catch (_: Exception) {}
            if (name.isEmpty() && pNum.isNotEmpty() && number.takeLast(8) == pNum.filter { c -> c.isDigit() }.takeLast(8)) name = pName
            if (number.isEmpty()) number = "unknown"
            val peak = Regex("peak=(\\d+)").find(result)?.groupValues?.get(1)?.toIntOrNull() ?: -1
            val size = f?.length() ?: 0
            if (f != null && size > 2000) {
                AppState.last = when {
                    peak in 0..40 -> "Recording hui lekin khamosh hai (peak $peak). Settings mein audio source badal kar dekhein."
                    else -> "Recording upload ho rahi hai (${size / 1024} KB)"
                }
                val req = OneTimeWorkRequestBuilder<UploadWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInputData(workDataOf("path" to f.absolutePath, "name" to name, "number" to number, "direction" to direction,
                        "started" to begin, "duration" to dur, "status" to if (dur > 0) "answered" else "not_answered"))
                    .build()
                WorkManager.getInstance(this).enqueue(req)
            } else {
                f?.delete()
                if (AppState.last.startsWith("Recording chal")) AppState.last = "Recording khaali rahi, upload nahi hua"
            }
        }, 1500)
    }

    override fun onDestroy() {
        AppState.monitoring = false
        try {
            if (Build.VERSION.SDK_INT >= 31) (cb as? TelephonyCallback)?.let { tm?.unregisterTelephonyCallback(it) }
            else @Suppress("DEPRECATION") (cb as? PhoneStateListener)?.let { tm?.listen(it, PhoneStateListener.LISTEN_NONE) }
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
