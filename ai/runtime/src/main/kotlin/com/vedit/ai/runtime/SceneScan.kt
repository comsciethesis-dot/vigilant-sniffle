package com.vedit.ai.runtime

import android.content.ContentResolver
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.SceneDetector
import com.vedit.core.model.ai.ScenesFound
import com.vedit.core.project.ai.ModelJobCancelled
import java.io.IOException

/**
 * Scene detection (VID-13): every frame of [fromUs]..[untilUs] of [input] is decoded by the hardware decoder and a
 * small histogram of a sparse pixel grid (about 64 columns) is read straight from the decoder's picture, so even 4K
 * needs no copies; [SceneDetector] finds the cuts.
 */
class SceneScan(
    private val resolver: ContentResolver,
    private val input: AiImageInput,
    private val fromUs: Long,
    private val untilUs: Long,
    private val cancelled: () -> Boolean,
    private val progress: (Float, String) -> Unit,
) {
    private fun fail(why: String): Nothing = throw JobFailure("\"${input.name}\": $why")

    fun run(): ScenesFound {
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
            ex.selectTrack(track)
            ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val decoder = try { MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!) } catch (e: Exception) {
                fail("this phone has no decoder for it (${e.message}).")
            }
            val detector = SceneDetector()
            var frames = 0
            try {
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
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
                            image.use {
                                val (yp, up, vp) = it.planes
                                val w = it.width
                                val h = it.height
                                val step = maxOf(2, w / 64) / 2 * 2
                                val hist = SceneDetector.histogram(w, h, step,
                                    { x, y -> yp.buffer.get(y * yp.rowStride + x * yp.pixelStride).toInt() and 0xFF },
                                    { x, y -> up.buffer.get(y * up.rowStride + x * up.pixelStride).toInt() and 0xFF },
                                    { x, y -> vp.buffer.get(y * vp.rowStride + x * vp.pixelStride).toInt() and 0xFF })
                                detector.push(t, hist)
                            }
                            frames++
                            if (frames % 10 == 0) progress(((t - fromUs).toFloat() / (untilUs - fromUs)).coerceIn(0f, 1f), "Finding scenes in ${input.name}")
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
            // A cut at the very first frame is just where the analysis started.
            return ScenesFound(detector.cuts().filter { it > fromUs }, frames)
        } finally {
            ex.release()
        }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val MAX_STALLS = 500
        const val LOOK_PAST_US = 300_000L
    }
}
