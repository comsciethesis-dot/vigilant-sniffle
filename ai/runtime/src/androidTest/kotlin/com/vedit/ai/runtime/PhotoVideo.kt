package com.vedit.ai.runtime

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/** Test videos made from a photo (AI-06, FX-16 tests). */
internal object PhotoVideo {
    /**
     * [frames] at 30 fps of [photo] fitted into a portrait frame 360 px wide (moving 1 px a frame), as H.264 in [file].
     * Returns the frame's size.
     */
    fun make(photo: android.graphics.Bitmap, file: File, frames: Int): Pair<Int, Int> {
        val w = 360
        val h = (w * photo.height / photo.width) / 2 * 2
        val scaled = android.graphics.Bitmap.createScaledBitmap(photo, w + frames, h, true)
        val px = IntArray(w * h)
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        var track = -1
        var frame = 0
        var inputDone = false
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val pts = frame * 1_000_000L / 30
                        if (frame == frames) {
                            codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            scaled.getPixels(px, 0, w, frame, 0, w, h)
                            val image = codec.getInputImage(i)!!
                            val (yp, up, vp) = image.planes
                            for (y in 0 until h) for (x in 0 until w) {
                                val c = px[y * w + x]
                                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                                yp.buffer.put(y * yp.rowStride + x * yp.pixelStride, (16 + (0.1826 * r + 0.6142 * g + 0.0620 * b)).toInt().coerceIn(0, 255).toByte())
                                if (x % 2 == 0 && y % 2 == 0) {
                                    val u = (128 + (-0.1006 * r - 0.3386 * g + 0.4392 * b)).toInt().coerceIn(0, 255)
                                    val vv = (128 + (0.4392 * r - 0.3989 * g - 0.0403 * b)).toInt().coerceIn(0, 255)
                                    up.buffer.put((y / 2) * up.rowStride + (x / 2) * up.pixelStride, u.toByte())
                                    vp.buffer.put((y / 2) * vp.rowStride + (x / 2) * vp.pixelStride, vv.toByte())
                                }
                            }
                            codec.queueInputBuffer(i, 0, w * h * 3 / 2, pts, 0)
                            frame++
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start() }
                    o >= 0 -> {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            codec.stop(); codec.release()
            muxer.stop(); muxer.release()
            scaled.recycle()
        }
        return w to h
    }
}
