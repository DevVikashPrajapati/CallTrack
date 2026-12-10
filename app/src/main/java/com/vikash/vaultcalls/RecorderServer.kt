package com.vikash.vaultcalls

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Build
import android.os.Looper
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Helper process started over ADB (so it runs with the shell identity, uid 2000). The shell is allowed to open the
 * call audio sources that normal apps cannot. The app connects over a local socket, proves it knows the secret and
 * has the right uid, and receives raw 16-bit mono PCM which it stores itself.
 */
object RecorderServer {
    const val SOCKET = "vaultcalls_rec"
    const val VERSION = 2
    /** Not an Android source: record VOICE_UPLINK and VOICE_DOWNLINK separately and mix them. */
    const val SOURCE_MIX = 100
    private val lock = Any()
    private val base: Context? by lazy { shellContext() }

    /**
     * A bare app_process has no ActivityThread. Build one by hand (the approach scrcpy and ShizuCallRecorder use,
     * which avoids systemMain() problems on some vendor ROMs) and give it the shell package name.
     */
    private fun shellContext(): Context? = try {
        val at = Class.forName("android.app.ActivityThread")
        val thread = at.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        fun field(n: String) = at.getDeclaredField(n).apply { isAccessible = true }
        field("sCurrentActivityThread").set(null, thread)
        field("mSystemThread").setBoolean(thread, true)
        try {
            val bindClass = Class.forName("android.app.ActivityThread\$AppBindData")
            val bind = bindClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            val info = android.content.pm.ApplicationInfo().apply { packageName = "com.android.shell" }
            bindClass.getDeclaredField("appInfo").apply { isAccessible = true }.set(bind, info)
            field("mBoundApplication").set(thread, bind)
        } catch (t: Throwable) { println("appInfo: $t") }
        at.getDeclaredMethod("getSystemContext").apply { isAccessible = true }.invoke(thread) as Context
    } catch (t: Throwable) { println("context: $t"); null }

    @JvmStatic
    fun main(args: Array<String>) {
        val secret = args[0]; val uid = args[1].toInt()
        try { Looper.prepareMainLooper() } catch (_: Throwable) {}
        val server = LocalServerSocket(SOCKET)
        while (true) { val s = server.accept(); Thread { handle(s, secret, uid) }.start() }
    }

    private fun handle(s: LocalSocket, secret: String, uid: Int) {
        try {
            if (s.peerCredentials.uid != uid) return
            val inp = DataInputStream(s.inputStream); val out = DataOutputStream(s.outputStream)
            if (inp.readUTF() != secret) return
            when (inp.readByte().toInt().toChar()) {
                'P' -> { out.writeInt(VERSION); out.flush() }
                'Q' -> { out.writeInt(1); out.flush(); Runtime.getRuntime().halt(0) }
                'R' -> record(inp.readInt(), inp.readInt(), out)
            }
        } catch (_: Throwable) {
        } finally { try { s.close() } catch (_: Throwable) {} }
    }

    private fun build(source: Int, rate: Int, buf: Int): AudioRecord {
        val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val b = AudioRecord.Builder().setAudioSource(source).setAudioFormat(fmt).setBufferSizeInBytes(buf)
        // mic sources must not be "privacy sensitive", or the call itself can lose the microphone
        if (Build.VERSION.SDK_INT >= 30 && source == MediaRecorder.AudioSource.MIC) b.setPrivacySensitive(false)
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                val ctx = base
                if (ctx != null) AudioRecord.Builder::class.java.getMethod("setContext", Context::class.java).invoke(b, FakeContext(ctx))
            } catch (t: Throwable) { println("setContext: $t") }
        }
        return b.build()
    }

    private fun open(source: Int, rate: Int): AudioRecord {
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = build(source, rate, maxOf(min * 8, rate * 2))
        try {
            check(r.state == AudioRecord.STATE_INITIALIZED) { "source $source not initialized" }
            r.startRecording()
            check(r.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "source $source did not start" }
        } catch (t: Throwable) { r.release(); throw t }
        return r
    }

    private fun openAll(source: Int, rate: Int): List<AudioRecord> {
        if (source != SOURCE_MIX) {
            try { return listOf(open(source, rate)) } catch (t: Throwable) {
                if (source != MediaRecorder.AudioSource.VOICE_CALL) throw t
                println("VOICE_CALL failed, mixing uplink+downlink: $t")
            }
        }
        val up = open(MediaRecorder.AudioSource.VOICE_UPLINK, rate)
        return try { listOf(up, open(MediaRecorder.AudioSource.VOICE_DOWNLINK, rate)) }
        catch (t: Throwable) { up.release(); throw t }
    }

    /** Adds the 16-bit little-endian samples of [other] into [into], clipping at the limits. */
    private fun mix(into: ByteArray, other: ByteArray, n: Int) {
        var i = 0
        while (i + 1 < n) {
            val a = ((into[i + 1].toInt() shl 8) or (into[i].toInt() and 0xff)).toShort().toInt()
            val b = ((other[i + 1].toInt() shl 8) or (other[i].toInt() and 0xff)).toShort().toInt()
            val v = (a + b).coerceIn(-32768, 32767)
            into[i] = v.toByte(); into[i + 1] = (v shr 8).toByte()
            i += 2
        }
    }

    private fun record(source: Int, rate: Int, out: DataOutputStream) {
        synchronized(lock) {
            var recs = emptyList<AudioRecord>()
            try {
                recs = openAll(source, rate)
                out.writeUTF("OK"); out.flush()
                val buf = ByteArray(4096); val second = ByteArray(4096)
                while (true) {
                    val n = recs[0].read(buf, 0, buf.size)
                    if (n < 0) break
                    if (n == 0) continue
                    if (recs.size > 1) {
                        val m = recs[1].read(second, 0, n)
                        if (m < 0) break
                        mix(buf, second, m)
                    }
                    out.writeInt(n); out.write(buf, 0, n); out.flush()   // throws once the app closes the socket
                }
            } catch (t: Throwable) {
                println("record: $t")
                try { out.writeUTF("ERR " + t.javaClass.simpleName + ": " + t.message); out.flush() } catch (_: Throwable) {}
            } finally {
                for (r in recs) { try { r.stop() } catch (_: Throwable) {}; try { r.release() } catch (_: Throwable) {} }
            }
        }
    }
}
