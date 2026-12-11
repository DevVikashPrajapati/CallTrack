package com.vikash.vaultcalls

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VaultTheme { AppRoot() } }
        handleSetup(intent)
        Thread { Uploads.sweep(applicationContext) }.start()
        if (Prefs.auto(this) && !AppState.monitoring)
            try { androidx.core.content.ContextCompat.startForegroundService(this, Intent(this, CallMonitorService::class.java)) } catch (_: Exception) {}
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleSetup(intent) }

    /** vaultcalls://setup?server=...&token=... from the Vault "Open in app" button. Always asks before saving. */
    private fun handleSetup(i: Intent?) {
        val d: Uri = i?.data ?: return
        if (d.scheme != "vaultcalls" || d.host != "setup") return
        val server = d.getQueryParameter("server")?.trim()?.trimEnd('/') ?: return
        val token = d.getQueryParameter("token")?.trim() ?: return
        if (!server.startsWith("http") || !token.startsWith("vk_")) return
        setIntent(Intent(this, MainActivity::class.java))   // do not re-run on rotation
        AlertDialog.Builder(this).setTitle("Server connect karein?")
            .setMessage("Recordings is server par jayengi:\n$server\n\nSirf tabhi Allow karein jab aapne khud Vault se ye link kholi ho.")
            .setPositiveButton("Allow") { _, _ -> Prefs.save(this, server, token); Uploads.sweep(this); Toast.makeText(this, "Server aur token save ho gaye", Toast.LENGTH_LONG).show() }
            .setNegativeButton("Cancel", null).show()
    }
}
