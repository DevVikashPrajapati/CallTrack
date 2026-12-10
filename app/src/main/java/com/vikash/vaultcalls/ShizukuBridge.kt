package com.vikash.vaultcalls

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

object ShizukuBridge {
    const val PKG = "moe.shizuku.privileged.api"
    private const val REQ = 100
    @Volatile private var svc: IRecorder? = null

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
            svc = if (b != null && b.pingBinder()) IRecorder.Stub.asInterface(b) else null
            AppState.serviceBound = svc != null
        }
        override fun onServiceDisconnected(n: ComponentName?) { svc = null; AppState.serviceBound = false }
    }

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        Shizuku.addBinderReceivedListenerSticky { refresh(app); bind(app) }
        Shizuku.addBinderDeadListener { svc = null; AppState.serviceBound = false; refresh(app) }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh(app); bind(app) }
    }

    fun installed(ctx: Context) = try { ctx.packageManager.getPackageInfo(PKG, 0); true } catch (_: Exception) { false }

    fun refresh(ctx: Context) {
        AppState.shizuku = try {
            when {
                !Shizuku.pingBinder() -> if (installed(ctx)) ShizukuState.NOT_RUNNING else ShizukuState.NOT_INSTALLED
                Shizuku.isPreV11() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuState.NEED_PERMISSION
                else -> ShizukuState.READY
            }
        } catch (_: Throwable) { ShizukuState.NOT_RUNNING }
    }

    fun requestPermission() { try { Shizuku.requestPermission(REQ) } catch (_: Throwable) {} }

    fun bind(ctx: Context) {
        if (svc != null) return
        refresh(ctx)
        if (AppState.shizuku != ShizukuState.READY) return
        try {
            val args = Shizuku.UserServiceArgs(ComponentName(ctx.packageName, RecorderUserService::class.java.name))
                .processNameSuffix("recorder").daemon(false).debuggable(false).version(1).tag("recorder")
            Shizuku.bindUserService(args, conn)
        } catch (_: Throwable) {}
    }

    /** Waits up to [ms] for the privileged service to be connected. Call from a background thread. */
    fun await(ctx: Context, ms: Long): IRecorder? {
        val end = System.currentTimeMillis() + ms
        bind(ctx)
        while (svc == null && System.currentTimeMillis() < end) Thread.sleep(150)
        return svc
    }
}
