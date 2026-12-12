package com.vedit.engine.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Media generated on the device under test for the export tests. Nothing is downloaded. */
object ExportFixtures {
    /**
     * [frames] of H.264 at [fps] and [width]×[height]: a luma ramp that moves each frame over a chroma
     * gradient, so frames differ and colour errors show in the parity check.
     */
    fun h264Mp4(file: File, width: Int, height: Int, fps: Int, frames: Int, seed: Int) =
        yuvMp4(file, width, height, fps, frames) { p, x, y, frame ->
            when (p) {
                0 -> 40 + ((x * 160 / width + y * 40 / height + frame * 3 + seed * 50) % 180)
                1 -> 90 + x * 76 / (width / 2)
                else -> 166 - y * 76 / (height / 2)
            }
        }

    /**
     * [frames] of H.264 whose 8-bit YUV 4:2:0 samples are [value] (plane 0 luma at full size, 1 and 2 chroma at half
     * size, coordinates in that plane, then the frame number). Used for packed-alpha fixtures (AI-06).
     */
    fun yuvMp4(file: File, width: Int, height: Int, fps: Int, frames: Int, value: (plane: Int, x: Int, y: Int, frame: Int) -> Int) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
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
                        val pts = frame * 1_000_000L / fps
                        if (frame == frames) {
                            codec.queueInputBuffer(inIndex, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val image = codec.getInputImage(inIndex)!!
                            image.planes.forEachIndexed { p, plane ->
                                val w = if (p == 0) width else width / 2
                                val h = if (p == 0) height else height / 2
                                val buf = plane.buffer
                                for (y in 0 until h) for (x in 0 until w) {
                                    buf.put(y * plane.rowStride + x * plane.pixelStride, value(p, x, y, frame).toByte())
                                }
                            }
                            codec.queueInputBuffer(inIndex, 0, width * height * 3 / 2, pts, 0)
                            frame++
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start() }
                    outIndex >= 0 -> {
                        val out = codec.getOutputBuffer(outIndex)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) muxer.writeSampleData(track, out, info)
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

    /** PCM WAV, 16-bit stereo at [sampleRate] Hz: a 440 Hz tone for [durationMs]. */
    fun wav(file: File, sampleRate: Int, durationMs: Int) {
        val frames = sampleRate.toLong() * durationMs / 1000
        val dataBytes = (frames * 4).toInt()
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(sampleRate)
            .putInt(sampleRate * 4).putShort(4).putShort(16)
        buf.put("data".toByteArray()).putInt(dataBytes)
        for (i in 0 until frames) {
            val s = (Math.sin(2 * Math.PI * 440 * i / sampleRate) * 8000).toInt().toShort()
            buf.putShort(s).putShort(s)
        }
        file.writeBytes(buf.array())
    }

    /**
     * PCM WAV, 16-bit stereo at [sampleRate] Hz, [durationMs] long: silence, then from [onsetMs] a 1 kHz
     * tone at 0.8 that starts at full level, so its start can be found after AAC encoding.
     */
    fun wavWithOnset(file: File, sampleRate: Int, durationMs: Int, onsetMs: Int) {
        val frames = sampleRate.toLong() * durationMs / 1000
        val onset = sampleRate.toLong() * onsetMs / 1000
        val dataBytes = (frames * 4).toInt()
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(sampleRate)
            .putInt(sampleRate * 4).putShort(4).putShort(16)
        buf.put("data".toByteArray()).putInt(dataBytes)
        for (i in 0 until frames) {
            val s = if (i < onset) 0 else (Math.sin(2 * Math.PI * 1000 * (i - onset) / sampleRate + Math.PI / 2) * 26000).toInt()
            buf.putShort(s.toShort()).putShort(s.toShort())
        }
        file.writeBytes(buf.array())
    }

    /** PCM WAV, 16-bit stereo at [sampleRate] Hz: a [freq] Hz sine of peak [amplitude] (0..1) for [durationMs] (M4 Part A). */
    fun tone(file: File, sampleRate: Int, durationMs: Int, freq: Int, amplitude: Double) {
        val frames = sampleRate.toLong() * durationMs / 1000
        val dataBytes = (frames * 4).toInt()
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(sampleRate)
            .putInt(sampleRate * 4).putShort(4).putShort(16)
        buf.put("data".toByteArray()).putInt(dataBytes)
        for (i in 0 until frames) {
            val s = Math.round(Math.sin(2 * Math.PI * freq * i / sampleRate) * amplitude * 32767).toInt().toShort()
            buf.putShort(s).putShort(s)
        }
        file.writeBytes(buf.array())
    }

    /** PCM WAV, 16-bit stereo at [sampleRate] Hz: frame n is [signal]`(n)` in both channels (M4 Part B). */
    fun wavOf(file: File, sampleRate: Int, frames: Long, signal: (Long) -> Double) {
        val dataBytes = (frames * 4).toInt()
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(sampleRate)
            .putInt(sampleRate * 4).putShort(4).putShort(16)
        buf.put("data".toByteArray()).putInt(dataBytes)
        for (i in 0 until frames) {
            val s = Math.round(signal(i).coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
            buf.putShort(s).putShort(s)
        }
        file.writeBytes(buf.array())
    }

    /** A PNG with four coloured quadrants and a white disc. */
    fun photo(file: File, width: Int, height: Int) {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint()
        val colours = listOf(Color.rgb(200, 60, 50), Color.rgb(50, 160, 80), Color.rgb(40, 90, 200), Color.rgb(220, 200, 60))
        colours.forEachIndexed { i, col ->
            p.color = col
            val l = (i % 2) * width / 2f
            val t = (i / 2) * height / 2f
            c.drawRect(l, t, l + width / 2f, t + height / 2f, p)
        }
        p.color = Color.WHITE
        c.drawCircle(width / 2f, height / 2f, height / 5f, p)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }
}
