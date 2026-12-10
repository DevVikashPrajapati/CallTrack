package com.vikash.vaultcalls

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileInputStream

/** 16 kHz mono WAV to AAC (.m4a): about 0.4 MB per minute instead of 1.9 MB. */
object Aac {
    private const val RATE = 16000

    fun encode(wav: File, out: File) {
        val tmp = File(out.path + ".tmp")
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 48000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val mux = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            FileInputStream(wav).use { inp ->
                inp.skip(44)   // WAV header
                val info = MediaCodec.BufferInfo()
                val chunk = ByteArray(8192)
                var track = -1
                var samples = 0L
                var inputDone = false
                while (true) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
                            buf.clear()
                            val n = inp.read(chunk, 0, minOf(chunk.size, buf.remaining()))
                            val time = samples * 1_000_000 / RATE
                            if (n <= 0) {
                                codec.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                buf.put(chunk, 0, n)
                                codec.queueInputBuffer(i, 0, n, time, 0)
                                samples += n / 2
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(codec.outputFormat); mux.start()
                    } else if (o >= 0) {
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!config && info.size > 0 && track >= 0) mux.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            mux.stop()
        } finally {
            try { codec.release() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
        check(tmp.renameTo(out)) { "rename failed" }
    }
}
