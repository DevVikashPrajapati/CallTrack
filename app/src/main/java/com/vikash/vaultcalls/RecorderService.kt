package com.vikash.vaultcalls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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

/**
 * Started from MainActivity right before a call is placed. Records the microphone while the phone is
 * "off hook", and when the call ends it looks up the duration in the call log and queues the upload.
 * NOTE: Android 10+ stops apps from capturing the other person's voice directly, so this records via the
 * microphone: use the speaker for both sides to be audible.
 */
class RecorderService : Service() {
    private var rec: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L
    private var wasOffhook = false
    private var tm: TelephonyManager? = null
    private var cb: Any? = null
    private val ui = Handler(Looper.getMainLooper())

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.getBooleanExtra("stop", false) == true) { stopSelf(); return START_NOT_STICKY }
        val ch = "rec"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(ch, "Call recording", NotificationManager.IMPORTANCE_LOW))
        val n: Notification = Notification.Builder(this, ch).setContentTitle("Auto-record ON")
            .setContentText("Har call (incoming/outgoing) record hogi, call khatam hone par upload").setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, n)
        if (cb == null) listen()
        return START_NOT_STICKY
    }

    private fun listen() {
        val t = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        tm = t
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
    }

    private fun onState(state: Int) {
        if (state == TelephonyManager.CALL_STATE_OFFHOOK && !wasOffhook) {
            wasOffhook = true; startRec()
        } else if (state == TelephonyManager.CALL_STATE_IDLE && wasOffhook) {
            finishCall()
        }
    }

    private fun startRec() {
        try {
            val f = File(filesDir, "call_${System.currentTimeMillis()}.m4a")
            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100); r.setAudioEncodingBitRate(64000)
            r.setOutputFile(f.absolutePath)
            r.prepare(); r.start()
            rec = r; file = f; startedAt = System.currentTimeMillis()
        } catch (e: Exception) { rec = null; file = null }
    }

    private fun finishCall() {
        val endedAt = System.currentTimeMillis()
        try { rec?.stop() } catch (e: Exception) {}
        try { rec?.release() } catch (e: Exception) {}
        rec = null; wasOffhook = false
        val f = file; file = null
        val (pName, pNum, placedAt) = Prefs.pending(this)
        // give Android a moment to write the call log entry, then read the real duration
        ui.postDelayed({
            var dur = ((endedAt - startedAt) / 1000).toInt(); var status = if (dur > 3) "answered" else "not_answered"
            var started = startedAt
            var number = ""; var name = ""; var direction = "outgoing"
            try {
                contentResolver.query(CallLog.Calls.CONTENT_URI,
                    arrayOf(CallLog.Calls.DURATION, CallLog.Calls.DATE, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME),
                    null, null, "${CallLog.Calls.DATE} DESC LIMIT 1")?.use {
                    if (it.moveToFirst()) {
                        dur = it.getInt(0); started = it.getLong(1); number = it.getString(2) ?: ""
                        direction = if (it.getInt(3) == CallLog.Calls.INCOMING_TYPE) "incoming" else "outgoing"
                        name = it.getString(4) ?: ""
                        status = if (dur > 0) "answered" else "not_answered"
                    }
                }
            } catch (e: Exception) {}
            // calls placed from the app know the contact name
            if (name.isEmpty() && pNum.isNotEmpty() && number.takeLast(8) == pNum.filter { c -> c.isDigit() }.takeLast(8)) name = pName
            if (number.isEmpty()) number = "unknown"
            if (f != null && f.exists() && f.length() > 0) {
                val req = OneTimeWorkRequestBuilder<UploadWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInputData(workDataOf("path" to f.absolutePath, "name" to name, "number" to number, "direction" to direction,
                        "started" to started, "duration" to dur, "status" to status))
                    .build()
                WorkManager.getInstance(this).enqueue(req)
            }
        }, 1500)
    }

    override fun onDestroy() {
        try { if (Build.VERSION.SDK_INT >= 31) (cb as? TelephonyCallback)?.let { tm?.unregisterTelephonyCallback(it) }
              else @Suppress("DEPRECATION") (cb as? PhoneStateListener)?.let { tm?.listen(it, PhoneStateListener.LISTEN_NONE) } } catch (e: Exception) {}
        super.onDestroy()
    }
}
