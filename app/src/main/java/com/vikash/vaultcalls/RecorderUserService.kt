package com.vikash.vaultcalls

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.system.exitProcess

/**
 * Runs inside the Shizuku "user service" process, i.e. with the Android shell identity (uid 2000).
 * The shell holds CAPTURE_AUDIO_OUTPUT, which an ordinary app cannot get, so this process may open the
 * VOICE_CALL / VOICE_DOWNLINK audio sources. The recording is streamed into a file the app opened for us.
 */
class RecorderUserService : IRecorder.Stub {
    private var shizukuCtx: Context? = null
    constructor() : super()
    constructor(ctx: Context) : super() { shizukuCtx = ctx }

    @Volatile private var running = false
    private var rec: AudioRecord? = null
    private var out: ParcelFileDescriptor? = null
    private var ch: FileChannel? = null
    private var worker: Thread? = null
    private var bytes = 0L
    private var peak = 0
    private var rate = 16000

    override fun destroy() { try { stop() } catch (_: Throwable) {}; exitProcess(0) }

    private fun baseContext(): Context? = shizukuCtx ?: try {
        val c = Class.forName("android.app.ActivityThread")
        val at = c.getDeclaredMethod("systemMain").apply { isAccessible = true }.invoke(null)
        c.getDeclaredMethod("getSystemContext").apply { isAccessible = true }.invoke(at) as Context
    } catch (_: Throwable) { null }

    private fun build(source: Int, rate: Int, buf: Int): AudioRecord {
        val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val b = AudioRecord.Builder().setAudioSource(source).setAudioFormat(fmt).setBufferSizeInBytes(buf)
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                val base = baseContext()
                if (base != null) AudioRecord.Builder::class.java.getMethod("setContext", Context::class.java).invoke(b, FakeContext(base))
            } catch (_: Throwable) {}
        }
        return b.build()
    }

    private fun header(len: Long): ByteArray {
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt((36 + len).toInt()); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1); b.putInt(rate); b.putInt(rate * 2)
        b.putShort(2); b.putShort(16); b.put("data".toByteArray()); b.putInt(len.toInt())
        return b.array()
    }

    @Synchronized
    override fun start(o: ParcelFileDescriptor, source: Int, sampleRate: Int): String {
        if (running) return "already recording"
        return try {
            rate = sampleRate
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val r = build(source, rate, maxOf(min, rate * 2))
            if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return "AudioRecord not initialized (source $source)" }
            r.startRecording()
            if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); return "recorder did not start (source $source)" }
            out = o
            ch = FileOutputStream(o.fileDescriptor).channel.also { it.write(ByteBuffer.wrap(header(0))) }
            rec = r; bytes = 0; peak = 0; running = true
            worker = Thread {
                val buf = ByteArray(4096)
                while (running) {
                    val n = r.read(buf, 0, buf.size)
                    if (n < 0) break
                    if (n > 0) {
                        ch?.write(ByteBuffer.wrap(buf, 0, n)); bytes += n
                        var i = 0
                        while (i + 1 < n) {
                            val s = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xff)).toShort().toInt()
                            val a = if (s < 0) -s else s
                            if (a > peak) peak = a
                            i += 2
                        }
                    }
                }
            }.also { it.start() }
            ""
        } catch (t: Throwable) { running = false; t.javaClass.simpleName + ": " + t.message }
    }

    @Synchronized
    override fun stop(): String {
        if (!running && rec == null) return "not recording"
        running = false
        try { worker?.join(2000) } catch (_: Throwable) {}
        try { rec?.stop() } catch (_: Throwable) {}
        try { rec?.release() } catch (_: Throwable) {}
        try { ch?.write(ByteBuffer.wrap(header(bytes)), 0); ch?.close() } catch (_: Throwable) {}
        try { out?.close() } catch (_: Throwable) {}
        rec = null; ch = null; out = null; worker = null
        return "bytes=$bytes;peak=$peak"
    }
}
