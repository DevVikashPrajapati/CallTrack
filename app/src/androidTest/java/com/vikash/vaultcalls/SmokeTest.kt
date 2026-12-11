package com.vikash.vaultcalls

import android.Manifest
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs inside the app's own process (same SELinux domain as on a phone) on an emulator. */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx = instrumentation.targetContext

    /** Runs a script as the shell user, which is what the app does over ADB. */
    private fun shell(script: String): String {
        val (out, inp) = instrumentation.uiAutomation.executeShellCommandRw("sh")
        ParcelFileDescriptor.AutoCloseOutputStream(inp).use { it.write((script + "\n").toByteArray()) }
        return ParcelFileDescriptor.AutoCloseInputStream(out).use { it.readBytes().decodeToString() }
    }

    @Test
    fun appOpens() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Thread.sleep(3000)
            scenario.onActivity { assertNotNull(it.window.decorView) }
        }
    }

    @Test
    fun helperStartsAndRecords() {
        instrumentation.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.READ_PHONE_STATE)
        shell(AdbHelper.launchCommand(ctx.packageName, Prefs.secret(ctx)))
        var version = -1
        for (i in 1..30) { version = RecorderClient.ping(ctx); if (version >= 0) break; Thread.sleep(300) }
        val log = shell("cat ${AdbHelper.LOG}")
        assertEquals("app cannot reach helper: ${RecorderClient.lastError}; helper log: $log", RecorderServer.VERSION, version)

        val file = File(ctx.filesDir, "test.wav")
        val (session, error) = RecorderClient.start(ctx, file, MediaRecorder.AudioSource.MIC, 16000)
        assertNotNull("recording did not start: $error; helper log: ${shell("cat ${AdbHelper.LOG}")}", session)
        Thread.sleep(3000)
        val result = session!!.stop()
        assertTrue("no audio data: $result", file.length() > 16000)

        // call sources: an emulator has no real call, so only report whether they open
        for (source in listOf(MediaRecorder.AudioSource.VOICE_CALL, RecorderServer.SOURCE_MIX)) {
            val (s, e) = RecorderClient.start(ctx, file, source, 16000)
            Log.i("SmokeTest", "source $source: ${if (s != null) "opened" else e}")
            s?.stop()
        }
        RecorderClient.quit(ctx)
    }

    @Test
    fun aCallIsDetectedAndRecorded() {
        for (p in listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG,
            Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS)) instrumentation.uiAutomation.grantRuntimePermission(ctx.packageName, p)
        ctx.filesDir.listFiles()?.filter { it.name.startsWith("call_") }?.forEach { it.delete() }
        Prefs.save(ctx, Prefs.DEFAULT_SERVER, "")            // no token: nothing is uploaded, files stay
        Prefs.setSource(ctx, MediaRecorder.AudioSource.MIC)  // an emulator has no call audio path
        Prefs.setAuto(ctx, true)
        shell(AdbHelper.launchCommand(ctx.packageName, Prefs.secret(ctx)))
        try {
            val dial = shell("am start -a android.intent.action.CALL -d tel:5551234 2>&1")
            Thread.sleep(8000)
            val during = shell("dumpsys telephony.registry | grep -m4 mCallState; dumpsys activity activities | grep -m3 topResumedActivity")
            shell("input keyevent KEYCODE_ENDCALL")
            var done = false
            for (i in 1..30) { done = Uploads.pending(ctx) > 0; if (done) break; Thread.sleep(500) }
            val events = File(ctx.filesDir, "events.log").let { if (it.exists()) it.readText() else "(none)" }
            assertTrue("call was not recorded. dial: $dial\nduring call: $during\nevents:\n$events", done)
            assertTrue("recording too small. events:\n$events",
                ctx.filesDir.listFiles()!!.any { it.name.startsWith("call_") && it.extension == "wav" && it.length() > 16000 })
        } finally {
            Prefs.setAuto(ctx, false)
            ctx.startService(android.content.Intent(ctx, CallMonitorService::class.java).putExtra("stop", true))
            RecorderClient.quit(ctx)
        }
    }

    @Test
    fun recordingIsCompressedToAac() {
        val wav = File(ctx.filesDir, "tone.wav")
        // 44-byte header (skipped by the encoder) and two seconds of a square wave
        val pcm = ByteArray(64000) { if ((it / 64) % 2 == 0) 20 else -20 }
        wav.writeBytes(ByteArray(44) + pcm)
        val out = File(ctx.filesDir, "tone.m4a")
        out.delete()
        Aac.encode(wav, out)
        val extractor = MediaExtractor()
        extractor.setDataSource(out.path)
        assertEquals("audio/mp4a-latm", extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME))
        extractor.release()
        assertTrue(out.length() in 1000 until wav.length() / 2)
    }
}
