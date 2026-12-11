package com.vikash.vaultcalls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A short trail of what the app did, sent to the Vault as a text file for debugging. No phone numbers or audio. */
object Report {
    private fun now() = SimpleDateFormat("dd-MM HH:mm:ss", Locale.US).format(Date())

    @Synchronized
    fun event(c: Context, text: String) {
        try {
            val f = File(c.filesDir, "events.log")
            val lines = if (f.exists()) f.readLines().takeLast(150) else emptyList()
            f.writeText((lines + "${now()} $text").joinToString("\n"))
        } catch (_: Exception) {}
    }

    private fun build(c: Context): String {
        fun has(p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        val version = try { c.packageManager.getPackageInfo(c.packageName, 0).versionName } catch (_: Exception) { "?" }
        val helper = RecorderClient.ping(c)
        return buildString {
            appendLine("Vault Calls $version | ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} | ${Build.DISPLAY}")
            appendLine("autoRecord=${Prefs.auto(c)} serviceRunning=${AppState.monitoring} paired=${Prefs.paired(c)} source=${Prefs.source(c)}")
            appendLine("phoneState=${has(Manifest.permission.READ_PHONE_STATE)} callLog=${has(Manifest.permission.READ_CALL_LOG)} " +
                "secureSettings=${has(Manifest.permission.WRITE_SECURE_SETTINGS)} " +
                "batteryUnrestricted=${c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)}")
            appendLine("helperVersion=$helper ${if (helper < 0) RecorderClient.lastError else ""} pendingUploads=${Uploads.pending(c)}")
            appendLine("last=${AppState.last} adb=${AppState.adbStatus}")
            if (helper >= 0) appendLine("--- helper log\n" + RecorderClient.log(c))
            val f = File(c.filesDir, "events.log")
            appendLine("--- events\n" + if (f.exists()) f.readText() else "(none)")
        }
    }

    private fun request(c: Context, method: String, path: String, body: ByteArray? = null): JSONObject {
        val h = URL(Prefs.server(c) + path).openConnection() as HttpURLConnection
        h.requestMethod = method; h.connectTimeout = 15000; h.readTimeout = 30000
        h.setRequestProperty("Authorization", "Bearer " + Prefs.token(c)); h.setRequestProperty("X-Vault", "1")
        if (body != null) { h.doOutput = true; h.setFixedLengthStreamingMode(body.size); h.outputStream.use { it.write(body) } }
        check(h.responseCode == 200) { "HTTP ${h.responseCode}" }
        return JSONObject(h.inputStream.bufferedReader().readText()).also { h.disconnect() }
    }

    /** Blocking. Returns "" or an error. */
    fun send(c: Context): String = try {
        val body = build(c).toByteArray()
        val name = "vaultcalls-report-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt"
        val id = request(c, "POST", "/vault/api/upload/init?name=$name&size=${body.size}").getString("id")
        request(c, "PUT", "/vault/api/upload/$id?offset=0", body)
        request(c, "POST", "/vault/api/upload/$id/finish")
        ""
    } catch (e: Exception) { "${e.javaClass.simpleName}: ${e.message}" }
}
