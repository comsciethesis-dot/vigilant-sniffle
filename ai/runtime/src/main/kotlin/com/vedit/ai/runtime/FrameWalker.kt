package com.vedit.ai.runtime

import android.content.ContentResolver
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.PackedAlphaMath
import com.vedit.core.project.ai.ModelJobCancelled
import java.io.IOException

/**
 * Decodes every frame of [fromUs]..[untilUs] of video [input] in display order and hands each decoded picture to a
 * callback while it is still the decoder's (no copies), for the analysis jobs of Milestone 8 Part D (shake, tracking,
 * subject). Cancel is checked between frames.
 */
class FrameWalker(
    private val resolver: ContentResolver,
    private val input: AiImageInput,
    private val fromUs: Long,
    private val untilUs: Long,
    private val cancelled: () -> Boolean,
) {
    /** The upright size of the picture (after the file's rotation) and that rotation, known once [walk] started. */
    var uprightWidth = 0; private set
    var uprightHeight = 0; private set
    var rotation = 0; private set

    private fun fail(why: String): Nothing = throw JobFailure("\"${input.name}\": $why")

    /** Calls [onSize] once with the upright size, then [onFrame] for each frame; returns how many frames were shown. */
    fun walk(onSize: (Int, Int) -> Unit = { _, _ -> }, onFrame: (image: Image, ptsUs: Long) -> Unit): Int {
        val ex = MediaExtractor()
        try {
            try {
                resolver.openFileDescriptor(Uri.parse(input.uri), "r")?.use { ex.setDataSource(it.fileDescriptor) } ?: fail("it can't be opened.")
            } catch (e: IOException) {
                fail("it can't be read: ${e.message}")
            }
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: fail("it has no video track.")
            val format = ex.getTrackFormat(track)
            val w = format.getInteger(MediaFormat.KEY_WIDTH)
            val h = format.getInteger(MediaFormat.KEY_HEIGHT)
            rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) ((format.getInteger(MediaFormat.KEY_ROTATION) % 360) + 360) % 360 else 0
            uprightWidth = if (rotation == 90 || rotation == 270) h else w
            uprightHeight = if (rotation == 90 || rotation == 270) w else h
            onSize(uprightWidth, uprightHeight)
            ex.selectTrack(track)
            ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val decoder = try { MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!) } catch (e: Exception) {
                fail("this phone has no decoder for it (${e.message}).")
            }
            var frames = 0
            try {
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                decoder.configure(format, null, null, 0)
                decoder.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var stall = 0
                while (true) {
                    if (cancelled()) throw ModelJobCancelled()
                    if (!inputDone) {
                        val i = decoder.dequeueInputBuffer(TIMEOUT_US)
                        if (i >= 0) {
                            val n = ex.readSampleData(decoder.getInputBuffer(i)!!, 0)
                            if (n < 0 || ex.sampleTime >= untilUs + LOOK_PAST_US) {
                                decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                                ex.advance()
                            }
                        }
                    }
                    val o = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (o >= 0) {
                        stall = 0
                        val t = info.presentationTimeUs
                        if (info.size > 0 && t in fromUs until untilUs) {
                            val image = decoder.getOutputImage(o) ?: fail("the decoder gave no picture at ${t / 1000} ms.")
                            image.use { onFrame(it, t) }
                            frames++
                        }
                        decoder.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    } else if (o == MediaCodec.INFO_TRY_AGAIN_LATER && ++stall > MAX_STALLS) {
                        fail("the video decoder stopped producing frames.")
                    }
                }
            } finally {
                runCatching { decoder.stop() }
                decoder.release()
            }
            if (frames == 0) fail("no frames between ${fromUs / 1000} ms and ${untilUs / 1000} ms.")
            return frames
        } finally {
            ex.release()
        }
    }

    companion object {
        private const val TIMEOUT_US = 10_000L
        private const val MAX_STALLS = 500
        private const val LOOK_PAST_US = 300_000L

        /**
         * The upright luma of [src] (stored turned by [rotation]) at [w]×[h], each value the mean of four samples
         * spread over its cell so fine detail does not alias.
         */
        fun lumaGrid(src: Image, rotation: Int, w: Int, h: Int, out: IntArray) {
            val crop = src.cropRect
            val yp = src.planes[0]
            val buf = yp.buffer
            val cw = crop.width()
            val ch = crop.height()
            for (y in 0 until h) for (x in 0 until w) {
                var sum = 0
                for (k in 0 until 4) {
                    val (cx, cy) = PackedAlphaMath.uprightToCoded((x + 0.25 + 0.5 * (k % 2)) / w, (y + 0.25 + 0.5 * (k / 2)) / h, rotation)
                    val px = crop.left + (cx * cw).toInt().coerceIn(0, cw - 1)
                    val py = crop.top + (cy * ch).toInt().coerceIn(0, ch - 1)
                    sum += buf.get(py * yp.rowStride + px * yp.pixelStride).toInt() and 0xFF
                }
                out[y * w + x] = sum / 4
            }
        }

        /** A grid [width] wide with the upright picture's shape (even height, at least 32). */
        fun gridHeight(width: Int, uprightWidth: Int, uprightHeight: Int): Int =
            (width.toLong() * uprightHeight / uprightWidth / 2 * 2).toInt().coerceAtLeast(32)
    }
}
