package com.vikash.vaultcalls

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Uploads one recording with the Vault's chunked protocol, registers the call, then deletes the local file. */
class UploadWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    private val server = Prefs.server(ctx)
    private val token = Prefs.token(ctx)

    private fun call(method: String, path: String, body: ByteArray? = null, json: Boolean = false): Pair<Int, JSONObject> {
        val c = URL(server + path).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 20000; c.readTimeout = 60000
        c.setRequestProperty("Authorization", "Bearer $token"); c.setRequestProperty("X-Vault", "1")
        if (json) c.setRequestProperty("Content-Type", "application/json")
        if (body != null) { c.doOutput = true; c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) } }
        val code = c.responseCode
        val txt = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: "{}"
        c.disconnect()
        return code to (try { JSONObject(txt) } catch (e: Exception) { JSONObject() })
    }

    override fun doWork(): Result {
        if (server.isEmpty() || token.isEmpty()) return Result.failure()   // files stay; Uploads.sweep retries
        val base = inputData.getString("base") ?: return Result.failure()
        val dir = applicationContext.filesDir
        val meta = File(dir, "$base.json")
        if (!meta.exists()) return Result.success()
        val wav = File(dir, "$base.wav"); val m4a = File(dir, "$base.m4a")
        if (!m4a.exists() && wav.exists()) try { Aac.encode(wav, m4a); wav.delete() } catch (_: Exception) {}   // else upload the WAV
        val f = if (m4a.exists()) m4a else wav
        return try {
            var stored = Prefs.stored(applicationContext, f.absolutePath)
            if (stored == null) {
                if (!f.exists()) { meta.delete(); return Result.failure() }
                stored = upload(f)
                Prefs.setStored(applicationContext, f.absolutePath, stored)
            }
            val j = JSONObject(meta.readText()).put("recording", stored)
            val (code, _) = call("POST", "/vault/api/calls", j.toString().toByteArray(), true)
            if (code == 401) return Result.failure()           // token wrong/revoked: keep file, user must fix settings
            if (code !in 200..299) {
                if (code == 400) Prefs.clearStored(applicationContext, f.absolutePath)   // server lost the file: send again
                return Result.retry()
            }
            f.delete(); meta.delete(); Prefs.clearStored(applicationContext, f.absolutePath)   // confirmed: remove from phone
            AppState.last = "Recording server par upload ho gayi"
            Report.event(applicationContext, "upload ok")
            Result.success()
        } catch (e: Exception) { Report.event(applicationContext, "upload retry: ${e.message}"); Result.retry() }
    }

    private fun upload(f: File): String {
        val name = URLEncoder.encode(f.name, "UTF-8")
        val (c0, init) = call("POST", "/vault/api/upload/init?name=$name&size=${f.length()}")
        if (c0 != 200) throw RuntimeException("init $c0")
        val id = init.getString("id")
        val chunk = 512 * 1024
        RandomAccessFile(f, "r").use { raf ->
            var off = 0L
            while (off < f.length()) {
                val len = minOf(chunk.toLong(), f.length() - off).toInt()
                val buf = ByteArray(len); raf.seek(off); raf.readFully(buf)
                val (code, r) = call("PUT", "/vault/api/upload/$id?offset=$off", buf)
                if (code == 409) { off = r.optLong("received", off); continue }   // server tells us where to resume
                if (code != 200) throw RuntimeException("chunk $code")
                off += len
            }
        }
        val (cf, fin) = call("POST", "/vault/api/upload/$id/finish")
        if (cf != 200) throw RuntimeException("finish $cf")
        return fin.getString("id")
    }
}
