package com.vikash.vaultcalls

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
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
    const val VERSION = 1
    private val lock = Any()
    private val base: Context? by lazy {
        try {
            val c = Class.forName("android.app.ActivityThread")
            val at = c.getDeclaredMethod("systemMain").apply { isAccessible = true }.invoke(null)
            c.getDeclaredMethod("getSystemContext").apply { isAccessible = true }.invoke(at) as Context
        } catch (_: Throwable) { null }
    }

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
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                val ctx = base
                if (ctx != null) AudioRecord.Builder::class.java.getMethod("setContext", Context::class.java).invoke(b, FakeContext(ctx))
            } catch (_: Throwable) {}
        }
        return b.build()
    }

    private fun record(source: Int, rate: Int, out: DataOutputStream) {
        synchronized(lock) {
            var r: AudioRecord? = null
            try {
                val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                r = build(source, rate, maxOf(min, rate * 2))
                if (r.state != AudioRecord.STATE_INITIALIZED) { out.writeUTF("ERR AudioRecord not initialized (source $source)"); out.flush(); return }
                r.startRecording()
                if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { out.writeUTF("ERR recorder did not start (source $source)"); out.flush(); return }
                out.writeUTF("OK"); out.flush()
                val buf = ByteArray(4096)
                while (true) {
                    val n = r.read(buf, 0, buf.size)
                    if (n < 0) break
                    if (n > 0) { out.writeInt(n); out.write(buf, 0, n); out.flush() }   // throws once the app closes the socket
                }
            } catch (t: Throwable) {
                try { out.writeUTF("ERR " + t.javaClass.simpleName + ": " + t.message); out.flush() } catch (_: Throwable) {}
            } finally {
                try { r?.stop() } catch (_: Throwable) {}
                try { r?.release() } catch (_: Throwable) {}
            }
        }
    }
}
