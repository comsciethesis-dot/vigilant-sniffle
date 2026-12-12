package com.vedit.ai.runtime

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Fixtures for [ReverseVideoTest]: a numbered-frame video, optionally with a tone that swells, and a sound reader. */
internal object ReverseFixtures {
    const val W = 160
    const val H = 96
    const val FPS = 30

    /** Luma of frame [k]: 20 + 4k, flat over the picture. */
    fun lumaOf(k: Int) = 20 + 4 * k

    /** Frame number shown by an RGB grey value from MediaMetadataRetriever (BT.601 limited range back to luma). */
    fun frameOfGrey(grey: Int): Double = (grey * 219.0 / 255.0 - 4.0) / 4.0

    private class Sample(val data: ByteArray, val ptsUs: Long, val flags: Int)

    /** [frames] numbered frames at [FPS] (a sync frame every second), plus [soundMs] of a swelling 440 Hz tone if > 0. */
    fun video(file: File, frames: Int, soundMs: Int, luma: (Int) -> Int = ::lumaOf) = picture(file, frames, soundMs) { k, _, _ -> luma(k) }

    /** Like [video], but each pixel's luma is [pixel] (frame, x, y): for pictures with detail (VID-16, VID-18). */
    fun picture(file: File, frames: Int, soundMs: Int, pixel: (Int, Int, Int) -> Int) {
        val (vFormat, vSamples) = encodeVideo(frames, pixel)
        val audio = if (soundMs > 0) encodeTone(soundMs) else null
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val vt = muxer.addTrack(vFormat)
            val at = audio?.let { muxer.addTrack(it.first) }
            muxer.start()
            fun write(track: Int, s: Sample) {
                val info = MediaCodec.BufferInfo().apply { set(0, s.data.size, s.ptsUs, s.flags) }
                muxer.writeSampleData(track, ByteBuffer.wrap(s.data), info)
            }
            val all = vSamples.map { vt to it } + (audio?.second?.map { at!! to it } ?: emptyList())
            all.sortedBy { it.second.ptsUs }.forEach { (t, s) -> write(t, s) }
            muxer.stop()
        } finally {
            muxer.release()
        }
    }

    private fun drain(codec: MediaCodec, out: MutableList<Sample>, info: MediaCodec.BufferInfo, onFormat: (MediaFormat) -> Unit): Boolean {
        val o = codec.dequeueOutputBuffer(info, 10_000)
        if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) onFormat(codec.outputFormat)
        if (o < 0) return false
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
            val b = codec.getOutputBuffer(o)!!
            b.position(info.offset); b.limit(info.offset + info.size)
            out += Sample(ByteArray(info.size).also { b.get(it) }, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
        }
        codec.releaseOutputBuffer(o, false)
        return info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
    }

    private fun encodeVideo(frames: Int, pixel: (Int, Int, Int) -> Int): Pair<MediaFormat, List<Sample>> {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, W, H).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val out = ArrayList<Sample>()
        var outFormat: MediaFormat? = null
        val info = MediaCodec.BufferInfo()
        var frame = 0
        var inputDone = false
        try {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val pts = frame * 1_000_000L / FPS
                        if (frame == frames) {
                            codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true
                        } else {
                            val image = codec.getInputImage(i)!!
                            val (yp, up, vp) = image.planes
                            for (r in 0 until H) for (x in 0 until W) yp.buffer.put(r * yp.rowStride + x * yp.pixelStride, pixel(frame, x, r).coerceIn(0, 255).toByte())
                            for (r in 0 until H / 2) for (x in 0 until W / 2) {
                                up.buffer.put(r * up.rowStride + x * up.pixelStride, 128.toByte())
                                vp.buffer.put(r * vp.rowStride + x * vp.pixelStride, 128.toByte())
                            }
                            codec.queueInputBuffer(i, 0, W * H * 3 / 2, pts, 0)
                            frame++
                        }
                    }
                }
                if (drain(codec, out, info) { outFormat = it }) break
            }
        } finally {
            codec.stop(); codec.release()
        }
        return outFormat!! to out
    }

    /** Amplitude of the tone at frame [n] of [total]: rises from 0.02 to 0.6. */
    private fun swell(n: Long, total: Long) = 0.02 + 0.58 * n / total

    private fun encodeTone(ms: Int): Pair<MediaFormat, List<Sample>> {
        val rate = 48_000
        val total = rate.toLong() * ms / 1000
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
            setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val out = ArrayList<Sample>()
        var outFormat: MediaFormat? = null
        val info = MediaCodec.BufferInfo()
        var n = 0L
        var inputDone = false
        try {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val pts = n * 1_000_000L / rate
                        if (n >= total) {
                            codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true
                        } else {
                            val buf = codec.getInputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN)
                            buf.clear()
                            val count = minOf((buf.capacity() / 2).toLong(), 1024L, total - n).toInt()
                            repeat(count) {
                                val v = swell(n, total) * sin(2 * PI * 440 * n / rate)
                                buf.putShort((v * 32767).toInt().toShort()); n++
                            }
                            codec.queueInputBuffer(i, 0, count * 2, pts, 0)
                        }
                    }
                }
                if (drain(codec, out, info) { outFormat = it }) break
            }
        } finally {
            codec.stop(); codec.release()
        }
        return outFormat!! to out
    }

    /** The first audio track of [file] decoded to mono samples in -1..1 (channels averaged), or null if it has none. */
    fun sound(file: File): FloatArray? {
        val ex = MediaExtractor()
        ex.setDataSource(file.path)
        try {
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") } ?: return null
            val format = ex.getTrackFormat(track)
            ex.selectTrack(track)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val samples = ArrayList<Float>()
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            try {
                while (true) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val size = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (size < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true } else {
                                codec.queueInputBuffer(i, 0, size, ex.sampleTime, 0); ex.advance()
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (o >= 0) {
                        val b = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        b.position(info.offset); b.limit(info.offset + info.size)
                        val s = b.asShortBuffer()
                        while (s.remaining() >= channels) {
                            var sum = 0f
                            repeat(channels) { sum += s.get() / 32768f }
                            samples += sum / channels
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            } finally {
                codec.stop(); codec.release()
            }
            return samples.toFloatArray()
        } finally {
            ex.release()
        }
    }

    fun rms(s: FloatArray, from: Int, until: Int): Double {
        var sum = 0.0
        for (i in from until until) sum += s[i] * s[i].toDouble()
        return sqrt(sum / maxOf(1, until - from))
    }
}
