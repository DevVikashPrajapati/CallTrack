package com.vikash.vaultcalls

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

/** ADB client living inside the app. Keys are generated once and kept private to the app. */
class AdbMgr private constructor(ctx: Context) : AbsAdbConnectionManager() {
    private val priv: PrivateKey
    private val cert: Certificate

    init {
        setApi(Build.VERSION.SDK_INT)
        val kf = File(ctx.filesDir, "adb_key.pk8"); val cf = File(ctx.filesDir, "adb_cert.der")
        var p: PrivateKey? = null; var c: Certificate? = null
        if (kf.exists() && cf.exists()) try {
            p = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(kf.readBytes()))
            c = cf.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
        } catch (_: Exception) { p = null; c = null }
        if (p == null || c == null) {
            val kpg = KeyPairGenerator.getInstance("RSA"); kpg.initialize(2048)
            val kp = kpg.generateKeyPair()
            val n = X500Name("CN=VaultCalls"); val now = System.currentTimeMillis()
            val b = JcaX509v3CertificateBuilder(n, BigInteger.valueOf(now), Date(now - 86400000L), Date(now + 20L * 365 * 86400000L), n, kp.public)
            val x = JcaX509CertificateConverter().getCertificate(b.build(JcaContentSignerBuilder("SHA256withRSA").build(kp.private)))
            kf.writeBytes(kp.private.encoded); cf.writeBytes(x.encoded)
            p = kp.private; c = x
        }
        priv = p!!; cert = c!!
    }

    override fun getPrivateKey(): PrivateKey = priv
    override fun getCertificate(): Certificate = cert
    override fun getDeviceName(): String = "VaultCalls"

    companion object {
        @Volatile private var inst: AdbMgr? = null
        fun get(ctx: Context): AdbMgr = inst ?: synchronized(this) { inst ?: AdbMgr(ctx.applicationContext).also { inst = it } }
    }
}

object AdbHelper {
    private const val CH = "pair"

    // ---- find the pairing port Android shows in "Pair device with pairing code"
    @Volatile var pairPort = 0
    private var nsd: NsdManager? = null
    private var listener: NsdManager.DiscoveryListener? = null

    @Suppress("DEPRECATION")
    fun startDiscovery(ctx: Context) {
        stopDiscovery()
        val m = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
        nsd = m
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) { pairPort = 0 }
            override fun onServiceFound(i: NsdServiceInfo) {
                try {
                    m.resolveService(i, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(s: NsdServiceInfo, e: Int) {}
                        override fun onServiceResolved(s: NsdServiceInfo) { if (listening(s.port)) pairPort = s.port }
                    })
                } catch (_: Throwable) {}
            }
        }
        listener = l
        try { m.discoverServices("_adb-tls-pairing._tcp", NsdManager.PROTOCOL_DNS_SD, l) } catch (_: Throwable) {}
    }

    fun stopDiscovery() { try { listener?.let { nsd?.stopServiceDiscovery(it) } } catch (_: Throwable) {}; listener = null }

    // ---- notification with a text box, so the pairing dialog in Settings can stay on screen
    fun postPairNotification(ctx: Context, text: String, withInput: Boolean) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Pairing", NotificationManager.IMPORTANCE_HIGH))
        val b = Notification.Builder(ctx, CH).setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Vault Calls pairing").setContentText(text).setOnlyAlertOnce(true)
        if (withInput) {
            val pi = PendingIntent.getBroadcast(ctx, 7, Intent(ctx, PairReceiver::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.addAction(Notification.Action.Builder(null, "Pairing code likhein", pi)
                .addRemoteInput(RemoteInput.Builder("code").setLabel("6-digit code").build()).build())
        } else b.setTimeoutAfter(15000)
        nm.notify(77, b.build())
    }

    fun pair(ctx: Context, code: String): String {
        val port = pairPort
        if (port == 0) return "Pairing port nahi mila. Settings mein 'Pair device with pairing code' dialog khula rakhein"
        return try {
            if (AdbMgr.get(ctx).pair(LOOPBACK, port, code.trim())) { Prefs.setPaired(ctx, true); "" } else "Pairing fail (code galat ya dialog band ho gaya)"
        } catch (t: Throwable) { "Pairing error: ${t.javaClass.simpleName}: ${t.message}" }
    }

    private const val LOOPBACK = "127.0.0.1"
    const val LOG = "/data/local/tmp/vaultcalls_rec.log"

    /** Shell script that starts the helper; the emulator test runs exactly this too. */
    fun launchCommand(pkg: String, secret: String) =
        "APK=\$(pm path $pkg | head -n1 | cut -d: -f2); " +
            "setsid nohup app_process -Djava.class.path=\$APK /system/bin --nice-name=vaultcalls_rec " +
            "${RecorderServer::class.java.name} $secret </dev/null >$LOG 2>&1 & sleep 2"   // sleep: let it detach

    /** True if something on THIS phone already listens on the port (rejects other devices found over mDNS). */
    private fun listening(port: Int): Boolean = try {
        ServerSocket().use { it.bind(InetSocketAddress(LOOPBACK, port), 1) }; false
    } catch (_: IOException) { true }

    @Suppress("DEPRECATION")
    private fun discoverConnect(c: Context, ms: Long): Int {
        val m = c.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
        val latch = CountDownLatch(1)
        var res = 0
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { latch.countDown() }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onServiceFound(i: NsdServiceInfo) {
                try {
                    m.resolveService(i, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(s: NsdServiceInfo, e: Int) {}
                        override fun onServiceResolved(s: NsdServiceInfo) { if (listening(s.port)) { res = s.port; latch.countDown() } }
                    })
                } catch (_: Throwable) {}
            }
        }
        try { m.discoverServices("_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, l) } catch (_: Throwable) { return 0 }
        latch.await(ms, TimeUnit.MILLISECONDS)
        try { m.stopServiceDiscovery(l) } catch (_: Throwable) {}
        return res
    }

    /** Open loopback ports in the range wireless debugging picks from. */
    private fun scanPorts(): List<Int> {
        val open = java.util.Collections.synchronizedList(ArrayList<Int>())
        val pool = Executors.newFixedThreadPool(64)
        for (port in 30000..50000) pool.execute {
            try { Socket().use { it.connect(InetSocketAddress(LOOPBACK, port), 300); open.add(port) } } catch (_: Throwable) {}
        }
        pool.shutdown(); pool.awaitTermination(60, TimeUnit.SECONDS)
        return open.sorted()
    }

    private fun tryConnect(m: AdbMgr, port: Int): Boolean = try { m.connect(LOOPBACK, port) } catch (_: Throwable) { false }

    fun canToggleDebugging(c: Context) =
        c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** After the first successful start the app may switch wireless debugging back on itself (e.g. after a reboot). */
    private fun enableWirelessDebugging(c: Context) {
        if (!canToggleDebugging(c)) return
        try {
            val cr = c.contentResolver
            if (Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1) return
            Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
            Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
            Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
            Thread.sleep(1500)
        } catch (_: Throwable) {}
    }

    private fun shell(m: AdbMgr, cmd: String): String {
        val st = m.openStream("shell:$cmd")
        val out = java.io.ByteArrayOutputStream()
        try {
            val inp = st.openInputStream(); val buf = ByteArray(1024)
            while (true) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n) }
        } catch (_: Throwable) {}   // the stream reports the remote close as an error
        try { st.close() } catch (_: Throwable) {}
        return out.toString().trim()
    }

    /** Connects over wireless debugging and starts the shell helper unless it is already running. Blocking. */
    @Synchronized
    fun startHelper(ctx: Context): String {
        val c = ctx.applicationContext
        val v = RecorderClient.ping(c)
        if (v == RecorderServer.VERSION) { AppState.helperRunning = true; return "" }
        if (v >= 0) { RecorderClient.quit(c); Thread.sleep(500) }
        val mgr = AdbMgr.get(c)
        try {
            if (!mgr.isConnected) {
                enableWirelessDebugging(c)
                val found = discoverConnect(c, 4000)
                var ok = found != 0 && tryConnect(mgr, found)
                if (!ok) for (port in scanPorts()) { if (tryConnect(mgr, port)) { ok = true; break } }
                if (!ok) return "Wireless debugging se connect nahi hua. Wi-Fi aur Wireless debugging ON hain?"
            }
            shell(mgr, "pm grant ${c.packageName} android.permission.WRITE_SECURE_SETTINGS 2>&1")
            // a helper left over from an older install would still own the socket
            shell(mgr, "pkill -x vaultcalls_rec; sleep 0.3")
            shell(mgr, launchCommand(c.packageName, Prefs.secret(c)))
            var ok = false
            for (i in 1..20) { Thread.sleep(300); if (RecorderClient.ping(c) == RecorderServer.VERSION) { ok = true; break } }
            AppState.helperRunning = ok
            return if (ok) "" else "Helper start nahi hua.\napp: ${RecorderClient.lastError}" +
                "\nprocess: " + shell(mgr, "pidof vaultcalls_rec || echo nahi chal raha") +
                "\nlog: " + shell(mgr, "tail -n 6 $LOG 2>&1")
        } catch (t: Throwable) {
            return "ADB error: ${t.javaClass.simpleName}: ${t.message}"
        } finally { try { mgr.disconnect() } catch (_: Throwable) {} }
    }
}

class PairReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val code = RemoteInput.getResultsFromIntent(i)?.getCharSequence("code")?.toString() ?: return
        val pr = goAsync()
        Thread {
            try {
                var err = AdbHelper.pair(ctx, code)
                if (err.isEmpty()) { AdbHelper.postPairNotification(ctx, "Paired. Helper start ho raha hai...", false); err = AdbHelper.startHelper(ctx) }
                AdbHelper.postPairNotification(ctx, if (err.isEmpty()) "Ho gaya. Ab calls record hongi." else err, err.isNotEmpty() && !AdbPaired(ctx))
                AppState.adbStatus = err
                if (err.isEmpty()) AdbHelper.stopDiscovery()
            } finally { pr.finish() }
        }.start()
    }
    private fun AdbPaired(c: Context) = Prefs.paired(c)
}
