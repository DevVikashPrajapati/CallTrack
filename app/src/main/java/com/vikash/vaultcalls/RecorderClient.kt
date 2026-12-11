package com.vikash.vaultcalls

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom

object RecorderClient {
    /** Why the last attempt to reach the helper failed; shown when the helper does not start. */
    @Volatile var lastError = ""

    private fun open(ctx: Context): Triple<Socket, DataInputStream, DataOutputStream> {
        val s = Socket()
        try {
            s.connect(InetSocketAddress("127.0.0.1", RecorderServer.PORT), 1000)
            s.soTimeout = 8000
            val inp = DataInputStream(s.getInputStream()); val out = DataOutputStream(s.getOutputStream())
            val secret = Prefs.secret(ctx)
            val theirs = ByteArray(16).also { inp.readFully(it) }
            val mine = ByteArray(16).also { SecureRandom().nextBytes(it) }
            out.write(mine); out.write(RecorderServer.proof(secret, "app", theirs)); out.flush()
            val answer = ByteArray(32).also { inp.readFully(it) }
            check(MessageDigest.isEqual(answer, RecorderServer.proof(secret, "helper", mine))) { "port par koi aur process hai" }
            return Triple(s, inp, out)
        } catch (t: Throwable) { s.close(); throw t }
    }

    /** Version of the running helper, or -1 if it is not running. */
    fun ping(ctx: Context): Int = try {
        val (s, inp, out) = open(ctx)
        try { out.writeByte('P'.code); out.flush(); inp.readInt() } finally { s.close() }
    } catch (t: Throwable) { lastError = "${t.javaClass.simpleName}: ${t.message}"; -1 }

    fun log(ctx: Context): String = try {
        val (s, inp, out) = open(ctx)
        try { out.writeByte('L'.code); out.flush(); inp.readUTF() } finally { s.close() }
    } catch (t: Throwable) { "${t.javaClass.simpleName}: ${t.message}" }

    fun quit(ctx: Context) { try { val (s, inp, out) = open(ctx); out.writeByte('Q'.code); out.flush(); try { inp.readInt() } catch (_: Throwable) {}; s.close() } catch (_: Throwable) {} }

    class Session(private val sock: Socket, private val inp: DataInputStream, private val file: File, private val rate: Int) {
        @Volatile var bytes = 0L
        @Volatile var peak = 0
        private val raf = RandomAccessFile(file, "rw")
        private val t = Thread {
            try {
                raf.setLength(0); raf.write(header(0, rate))
                val buf = ByteArray(8192)
                while (true) {
                    val n = inp.readInt()
                    if (n <= 0 || n > buf.size) break
                    inp.readFully(buf, 0, n)
                    raf.write(buf, 0, n); bytes += n
                    var i = 0
                    while (i + 1 < n) {
                        val v = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xff)).toShort().toInt()
                        val a = if (v < 0) -v else v
                        if (a > peak) peak = a
                        i += 2
                    }
                }
            } catch (_: Throwable) {}
        }
        fun begin() = t.start()
        fun stop(): String {
            try { sock.shutdownInput(); sock.shutdownOutput() } catch (_: Throwable) {}
            try { sock.close() } catch (_: Throwable) {}
            try { t.join(2000) } catch (_: Throwable) {}
            try { raf.seek(0); raf.write(header(bytes, rate)); raf.close() } catch (_: Throwable) {}
            return "bytes=$bytes;peak=$peak"
        }
    }

    /** Returns a running session, or an error text. */
    fun start(ctx: Context, file: File, source: Int, rate: Int): Pair<Session?, String> = try {
        val (s, inp, out) = open(ctx)
        out.writeByte('R'.code); out.writeInt(source); out.writeInt(rate); out.flush()
        val reply = inp.readUTF()
        if (reply == "OK") { s.soTimeout = 0; Session(s, inp, file, rate).also { it.begin() } to "" } else { s.close(); null to reply }
    } catch (t: Throwable) { null to "Helper se connect nahi hua (${t.javaClass.simpleName})" }

    private fun header(len: Long, rate: Int): ByteArray {
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt((36 + len).toInt()); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1); b.putInt(rate); b.putInt(rate * 2)
        b.putShort(2); b.putShort(16); b.put("data".toByteArray()); b.putInt(len.toInt())
        return b.array()
    }
}
