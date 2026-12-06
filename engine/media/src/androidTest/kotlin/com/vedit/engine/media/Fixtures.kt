package com.vedit.engine.media

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Tiny media fixtures generated on the device under test. Nothing is downloaded. */
object Fixtures {
    const val MP4_WIDTH = 320
    const val MP4_HEIGHT = 240
    const val MP4_FPS = 30
    const val MP4_FRAMES = 30

    /** One second of H.264 video (320×240, 30 fps) encoded with the device's own encoder and muxed to MP4. */
    fun h264Mp4(file: File) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, MP4_WIDTH, MP4_HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 400_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, MP4_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        var track = -1
        var frame = 0
        var inputDone = false
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val pts = frame * 1_000_000L / MP4_FPS
                        if (frame == MP4_FRAMES) {
                            codec.queueInputBuffer(inIndex, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val image = codec.getInputImage(inIndex)!!
                            val luma = (40 + frame * 6).coerceAtMost(235)
                            image.planes.forEachIndexed { p, plane ->
                                val w = if (p == 0) MP4_WIDTH else MP4_WIDTH / 2
                                val h = if (p == 0) MP4_HEIGHT else MP4_HEIGHT / 2
                                val value = (if (p == 0) luma else 128).toByte()
                                val buf = plane.buffer
                                for (y in 0 until h) for (x in 0 until w) buf.put(y * plane.rowStride + x * plane.pixelStride, value)
                            }
                            codec.queueInputBuffer(inIndex, 0, MP4_WIDTH * MP4_HEIGHT * 3 / 2, pts, 0)
                            frame++
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                    }
                    outIndex >= 0 -> {
                        val out = codec.getOutputBuffer(outIndex)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            muxer.writeSampleData(track, out, info)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            codec.stop(); codec.release()
            muxer.stop(); muxer.release()
        }
    }

    const val MP3_FRAMES = 100
    const val MP3_SAMPLE_RATE = 44_100

    /**
     * [MP3_FRAMES] silent MPEG-1 Layer III frames (128 kbps, 44.1 kHz, mono). Zeroed side information
     * means every granule decodes to silence, so this is a valid MP3 without an encoder.
     */
    fun silentMp3(file: File) {
        val frameBytes = 144 * 128_000 / MP3_SAMPLE_RATE // 417, no padding
        val frame = ByteArray(frameBytes).apply {
            this[0] = 0xFF.toByte(); this[1] = 0xFB.toByte(); this[2] = 0x90.toByte(); this[3] = 0xC0.toByte()
        }
        file.outputStream().use { out -> repeat(MP3_FRAMES) { out.write(frame) } }
    }

    /** PCM WAV: 16-bit, [channels] channels, [sampleRate] Hz, [durationMs] of a quiet sine. */
    fun wav(file: File, sampleRate: Int = 48_000, channels: Int = 2, durationMs: Int = 1_500) {
        val frames = sampleRate.toLong() * durationMs / 1000
        val dataBytes = (frames * channels * 2).toInt()
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort()).putInt(sampleRate)
            .putInt(sampleRate * channels * 2).putShort((channels * 2).toShort()).putShort(16)
        buf.put("data".toByteArray()).putInt(dataBytes)
        for (i in 0 until frames) {
            val s = (Math.sin(2 * Math.PI * 440 * i / sampleRate) * 3000).toInt().toShort()
            repeat(channels) { buf.putShort(s) }
        }
        file.writeBytes(buf.array())
    }

    fun image(file: File, width: Int, height: Int, format: Bitmap.CompressFormat) {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(30, 120, 200))
        val out = ByteArrayOutputStream()
        bmp.compress(format, 90, out)
        bmp.recycle()
        file.writeBytes(out.toByteArray())
    }
}
