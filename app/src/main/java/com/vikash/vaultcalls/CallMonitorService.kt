package com.vikash.vaultcalls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.provider.CallLog
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import org.json.JSONObject
import java.io.File

/** Foreground service: watches the call state and records every call through the shell helper. */
class CallMonitorService : Service() {
    private var tm: TelephonyManager? = null
    private var cb: Any? = null
    private var inCall = false
    private var current: Rec? = null
    private var wifi: ConnectivityManager.NetworkCallback? = null

    /** One call. [ended] and [session] are only touched while holding the object's lock. */
    private class Rec(val file: File, val startedAt: Long) {
        var ended = false
        var session: RecorderClient.Session? = null
    }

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
        if (cb == null) Report.event(this, "service start")
        if (cb == null) listen()
        if (wifi == null) watchWifi()   // also fires right away when Wi-Fi is already connected
        Thread { Uploads.sweep(this) }.start()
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
        } catch (e: SecurityException) { AppState.last = "Phone permission nahi mili"; Report.event(this, "listener BLOCKED: ${e.message}") }
    }

    private fun watchWifi() {
        val c = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (Prefs.paired(this@CallMonitorService)) Thread {
                    val err = AdbHelper.startHelper(this@CallMonitorService)
                    AppState.adbStatus = err
                }.start()
            }
        }
        try {
            getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), c)
            wifi = c
        } catch (_: Exception) {}
    }

    private fun onState(state: Int) {
        Report.event(this, "state " + when (state) { 0 -> "IDLE"; 1 -> "RINGING"; 2 -> "OFFHOOK"; else -> "$state" })
        if (state == TelephonyManager.CALL_STATE_OFFHOOK && !inCall) { inCall = true; startRec() }
        else if (state == TelephonyManager.CALL_STATE_IDLE && inCall) { inCall = false; finishCall() }
    }

    private fun startRec() {
        val rec = Rec(File(filesDir, "call_${System.currentTimeMillis()}.wav"), System.currentTimeMillis())
        current = rec
        AppState.recording = true   // set before the file exists, so the upload sweep leaves it alone
        Thread {
            if (RecorderClient.ping(this) < 0 && Prefs.paired(this)) AdbHelper.startHelper(this)
            if (synchronized(rec) { rec.ended }) return@Thread   // call already over: never start recording
            val (ses, err) = RecorderClient.start(this, rec.file, Prefs.source(this), 16000)
            Report.event(this, if (ses == null) "recording FAILED: $err" else "recording started, source ${Prefs.source(this)}")
            if (ses == null) {
                AppState.recording = false
                AppState.last = "Recording start nahi hui: $err. Home mein Phone helper check karein"
                Report.send(this)
                return@Thread
            }
            val late = synchronized(rec) { if (rec.ended) true else { rec.session = ses; false } }
            if (late) { ses.stop(); rec.file.delete() } else AppState.last = "Recording chal rahi hai..."
        }.start()
    }

    private fun finishCall() {
        val endedAt = System.currentTimeMillis()
        val rec = current ?: return
        current = null
        val (pName, pNum) = Prefs.pending(this)
        Thread {
            val session = synchronized(rec) { rec.ended = true; rec.session }
            val result = session?.stop() ?: ""
            AppState.recording = false
            Thread.sleep(1500)   // give the system time to write the call log
            var dur = ((endedAt - rec.startedAt) / 1000).toInt()
            var begin = rec.startedAt; var number = ""; var name = ""; var direction = "outgoing"
            try {
                contentResolver.query(CallLog.Calls.CONTENT_URI,
                    arrayOf(CallLog.Calls.DURATION, CallLog.Calls.DATE, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME),
                    "${CallLog.Calls.DATE} >= ?", arrayOf((rec.startedAt - 120_000).toString()), "${CallLog.Calls.DATE} DESC")?.use {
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
            val size = rec.file.length()
            Report.event(this, "call ended: recorder=${session != null} bytes=$size peak=$peak")
            if (session != null && size > 2000) {
                AppState.last = if (peak in 0..40) "Recording hui lekin khamosh hai (peak $peak). Settings mein audio source badal kar dekhein."
                    else "Recording upload ho rahi hai"
                Uploads.add(this, rec.file, JSONObject().put("contact_name", name).put("number", number).put("direction", direction)
                    .put("started", begin / 1000.0).put("duration", dur).put("status", if (dur > 0) "answered" else "not_answered"))
            } else if (session != null) {
                rec.file.delete()
                AppState.last = "Recording khaali rahi, upload nahi hua"
            }
            if (session == null || size <= 2000 || peak in 0..40) Report.send(this)
        }.start()
    }

    override fun onDestroy() {
        AppState.monitoring = false
        // switched off in the middle of a call: stop the recorder too
        if (inCall) { inCall = false; finishCall() }
        try { wifi?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } } catch (_: Exception) {}
        wifi = null
        try {
            if (Build.VERSION.SDK_INT >= 31) (cb as? TelephonyCallback)?.let { tm?.unregisterTelephonyCallback(it) }
            else @Suppress("DEPRECATION") (cb as? PhoneStateListener)?.let { tm?.listen(it, PhoneStateListener.LISTEN_NONE) }
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
