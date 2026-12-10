package com.vikash.vaultcalls

import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import org.json.JSONObject
import java.io.File

/**
 * The queue is the files themselves: call_X.wav (or .m4a) plus call_X.json with the call details. Both stay on the
 * phone until the server confirms, so a lost network, a wrong token or a killed app never loses a recording.
 */
object Uploads {
    fun add(ctx: Context, wav: File, meta: JSONObject) {
        File(wav.parentFile, wav.nameWithoutExtension + ".json").writeText(meta.toString())
        enqueue(ctx, wav.nameWithoutExtension)
    }

    fun pending(ctx: Context): Int = ctx.filesDir.list()?.count { it.startsWith("call_") && it.endsWith(".json") } ?: 0

    /** Queues everything still on the phone. Safe to call at any time. */
    fun sweep(ctx: Context) {
        val files = ctx.filesDir.listFiles() ?: return
        for (f in files) {
            if (!f.name.startsWith("call_")) continue
            // a recording whose app process died before the details were written
            if (f.extension == "wav" && !AppState.recording && System.currentTimeMillis() - f.lastModified() > 60_000 &&
                f.length() > 2000 && !File(f.parentFile, f.nameWithoutExtension + ".json").exists()
            ) {
                val started = f.nameWithoutExtension.removePrefix("call_").toLongOrNull() ?: f.lastModified()
                add(ctx, f, JSONObject().put("number", "unknown").put("direction", "outgoing")
                    .put("started", started / 1000.0).put("duration", ((f.length() - 44) / 32000).toInt()))
            }
            if (f.extension == "json") enqueue(ctx, f.nameWithoutExtension)
        }
    }

    private fun enqueue(ctx: Context, base: String) {
        val req = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf("base" to base))
        // run immediately after the call instead of whenever the system gets round to it
        if (Build.VERSION.SDK_INT >= 31) req.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        WorkManager.getInstance(ctx).enqueueUniqueWork(base, ExistingWorkPolicy.KEEP, req.build())
    }
}
