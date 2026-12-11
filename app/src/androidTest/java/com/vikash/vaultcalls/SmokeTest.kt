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
