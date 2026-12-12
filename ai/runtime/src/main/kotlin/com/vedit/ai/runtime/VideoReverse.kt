package com.vedit.ai.runtime

import android.content.ContentResolver
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.project.ai.ModelJobCancelled
import com.vedit.core.model.ai.ReversedVideo
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Reverse (VID-15): [fromUs]..[untilUs] of video [input] played backwards into an H.264 + AAC MP4 at [out]. The copy's
 * time r shows the original's time `untilUs − r`: a frame shown from p to p + d is shown from `until − p − d`.
 *
 * Picture: the part is taken one group of pictures at a time from the end (a sync frame and the frames up to the next
 * one), decoded forward into a scratch file as 8-bit YUV 4:2:0 (never whole in memory), then encoded from its last
 * frame to its first. Sound ([ReverseSound]): decoded to 16-bit PCM in a scratch file and encoded backwards. HDR sources
 * are refused (8-bit SDR pipeline). The file is written as `.name.part` and renamed when complete; scratch files are
 * deleted either way.
 */
class VideoReverse(
    private val resolver: ContentResolver,
    private val input: AiImageInput,
    private val out: File,
    private val fromUs: Long,
    private val untilUs: Long,
    private val cancelled: () -> Boolean,
    private val progress: (Float, String) -> Unit,
) {
    private val tmp = File(out.parentFile, ".${out.name}.part")
    private val scratch = File(out.parentFile, ".${out.name}.frames")
    /** The decoder was given end of stream; it is restarted, not flushed, for the next group. */
    private var decoderEnded = false
    /** The decoder was just started and has had no input yet. */
    private var decoderFresh = true

    fun run(): ReversedVideo {
        out.parentFile?.mkdirs()
        try {
            val r = reverse()
            if (!tmp.renameTo(out)) throw JobFailure("The reversed video could not be saved.")
            return r
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        } finally {
            scratch.delete()
        }
    }

    private fun fail(why: String): Nothing = throw JobFailure("\"${input.name}\": $why")

    private fun extractor(): MediaExtractor = MediaExtractor().also { ex ->
        try {
            resolver.openFileDescriptor(Uri.parse(input.uri), "r")?.use { ex.setDataSource(it.fileDescriptor) } ?: fail("it can't be opened.")
        } catch (e: IOException) {
            ex.release()
            fail("it can't be read: ${e.message}")
        }
    }

    private fun reverse(): ReversedVideo {
        val ex = extractor()
        try {
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: fail("it has no video track.")
            val format = ex.getTrackFormat(track)
            val transfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0
            if (transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG) fail("HDR videos can't be reversed yet (8-bit SDR only).")
            val width = format.getInteger(MediaFormat.KEY_WIDTH)
            val height = format.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
            val fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrElse { format.getFloat(MediaFormat.KEY_FRAME_RATE).toInt() } else 30

            ex.selectTrack(track)
            val table = SampleTable.read(ex, fromUs, untilUs)
            if (table.frames.isEmpty()) fail("no frames between ${fromUs / 1000} ms and ${untilUs / 1000} ms.")

            val encoderInfo = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
                info.isEncoder && MediaFormat.MIMETYPE_VIDEO_AVC in info.supportedTypes.map { it.lowercase() } &&
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible in info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).colorFormats &&
                    info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities?.isSizeSupported(width, height) == true
            }.minByOrNull { it.isSoftwareOnly } ?: fail("no H.264 encoder on this phone takes ${width}×$height frames.")

            progress(0f, "Reversing the sound")
            val sound = ReverseSound(resolver, input, fromUs, untilUs, cancelled).run()

            val sourceBitrate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) format.getInteger(MediaFormat.KEY_BIT_RATE).toLong() else 0L
            val bitrate = maxOf(sourceBitrate, width.toLong() * height * fps.coerceIn(1, 60) / 8).coerceIn(2_000_000L, 40_000_000L).toInt()
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            val encoder = MediaCodec.createByCodecName(encoderInfo.name)
            var muxer: MediaMuxer? = null
            try {
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                decoder.configure(format, null, null, 0)
                decoder.start()
                encoder.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps.coerceIn(1, 240))
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()
                tmp.delete()
                val mux = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
                mux.setOrientationHint(((rotation % 360) + 360) % 360)
                val writer = ReverseWriter(mux, sound)
                RandomAccessFile(scratch, "rw").use { file ->
                    val frameBytes = width * height * 3 / 2
                    val buffer = ByteArray(frameBytes)
                    val coder = YuvFrames(width, height)
                    var done = 0
                    for (group in table.groups.asReversed()) {
                        if (cancelled()) throw ModelJobCancelled()
                        val stored = decodeGroup(ex, decoder, format, coder, group, file, frameBytes)
                        for (i in stored.indices.reversed()) {
                            file.seek(i.toLong() * frameBytes)
                            file.readFully(buffer)
                            val f = stored[i]
                            encodeFrame(encoder, coder, buffer, untilUs - f.ptsUs - f.durationUs, writer)
                            done++
                            if (done % 5 == 0) progress(0.1f + 0.9f * done / table.frames.size, "Reversing the picture")
                        }
                    }
                    endOfStream(encoder, writer)
                }
                writer.finish()
                return ReversedVideo(table.reversedDurationUs(untilUs), table.frames.size, sound.format != null, sound.problem)
            } finally {
                runCatching { decoder.stop() }
                decoder.release()
                runCatching { encoder.stop() }
                encoder.release()
                muxer?.let { m -> runCatching { m.stop() }; m.release() }
            }
        } finally {
            ex.release()
        }
    }

    /** Decodes [group]'s frames in display order into [file] (one slot each); returns them in that order. */
    private fun decodeGroup(ex: MediaExtractor, decoder: MediaCodec, format: MediaFormat, coder: YuvFrames, group: SampleTable.Group, file: RandomAccessFile, frameBytes: Int): List<SampleTable.Frame> {
        if (decoderEnded) {
            // After end of stream the decoder is started afresh rather than flushed.
            decoder.stop()
            decoder.configure(format, null, null, 0)
            decoder.start()
            decoderEnded = false
            decoderFresh = true
        } else if (!decoderFresh) {
            // Never flushed straight after start(): that drops the codec-specific data from configure().
            decoder.flush()
        }
        ex.seekTo(group.syncUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val wanted = group.frames.associateBy { it.ptsUs }
        val stored = ArrayList<SampleTable.Frame>()
        val info = MediaCodec.BufferInfo()
        val bytes = ByteArray(frameBytes)
        var inputDone = false
        var stall = 0
        var queued = 0
        var outputs = 0
        while (stored.size < group.frames.size) {
            if (cancelled()) throw ModelJobCancelled()
            if (!inputDone) {
                val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                if (inIndex >= 0) {
                    val n = ex.readSampleData(decoder.getInputBuffer(inIndex)!!, 0)
                    if (n < 0) {
                        decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                        decoderEnded = true
                    } else {
                        decoder.queueInputBuffer(inIndex, 0, n, ex.sampleTime, 0)
                        decoderFresh = false
                        queued++
                        ex.advance()
                    }
                }
            }
            val outIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
            if (outIndex >= 0) {
                stall = 0
                outputs++
                val f = wanted[info.presentationTimeUs]
                if (f != null && info.size > 0 && stored.none { it.ptsUs == f.ptsUs }) {
                    val image = decoder.getOutputImage(outIndex) ?: fail("the decoder gave no picture at ${info.presentationTimeUs / 1000} ms.")
                    image.use { coder.read(it, bytes) }
                    file.seek(stored.size.toLong() * frameBytes)
                    file.write(bytes)
                    stored += f
                }
                decoder.releaseOutputBuffer(outIndex, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                // Display order passed the group's last frame: the rest of the group never comes.
                if (info.presentationTimeUs > group.frames.last().ptsUs && stored.isNotEmpty()) break
            } else if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER && ++stall > MAX_STALLS) {
                fail("the video decoder stopped producing frames (group at ${group.syncUs / 1000} ms: ${stored.size} of ${group.frames.size} frames, $queued samples in, $outputs out, end of input ${if (inputDone) "sent" else "not sent"}).")
            }
        }
        if (stored.isEmpty()) fail("no frames could be decoded at ${group.syncUs / 1000} ms.")
        // Slots are in the decoder's output order, which is display order.
        return stored
    }

    private fun encodeFrame(encoder: MediaCodec, coder: YuvFrames, yuv: ByteArray, ptsUs: Long, writer: ReverseWriter) {
        while (true) {
            val inIndex = encoder.dequeueInputBuffer(TIMEOUT_US)
            if (inIndex >= 0) {
                val image = encoder.getInputImage(inIndex) ?: fail("the encoder gave no input picture.")
                coder.write(yuv, image)
                encoder.queueInputBuffer(inIndex, 0, yuv.size, maxOf(0L, ptsUs), 0)
                drain(encoder, writer, false)
                return
            }
            drain(encoder, writer, false)
        }
    }

    private fun endOfStream(encoder: MediaCodec, writer: ReverseWriter) {
        while (true) {
            val inIndex = encoder.dequeueInputBuffer(TIMEOUT_US)
            if (inIndex >= 0) { encoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); break }
            drain(encoder, writer, false)
        }
        drain(encoder, writer, true)
    }

    private fun drain(encoder: MediaCodec, writer: ReverseWriter, untilEnd: Boolean) {
        val info = MediaCodec.BufferInfo()
        var stall = 0
        while (true) {
            val index = encoder.dequeueOutputBuffer(info, if (untilEnd) TIMEOUT_US else 0)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> writer.videoFormat(encoder.outputFormat)
                index >= 0 -> {
                    stall = 0
                    val buf = encoder.getOutputBuffer(index)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) writer.video(buf, info)
                    encoder.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                !untilEnd -> return
                ++stall > MAX_STALLS -> fail("the video encoder stopped producing output.")
            }
        }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val MAX_STALLS = 500
    }
}
