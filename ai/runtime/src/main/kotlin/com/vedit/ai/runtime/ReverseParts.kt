package com.vedit.ai.runtime

import android.content.ContentResolver
import android.graphics.ImageFormat
import android.media.AudioFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.project.ai.ModelJobCancelled
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The frames of a part of a video in display order, with their lengths, grouped by the sync frame they decode from. */
internal class SampleTable(val frames: List<Frame>, val groups: List<Group>) {
    data class Frame(val ptsUs: Long, val durationUs: Long)
    data class Group(val syncUs: Long, val frames: List<Frame>)

    /** The reversed copy's length: from the original's [untilUs] back to its first frame's start. */
    fun reversedDurationUs(untilUs: Long): Long = untilUs - frames.first().ptsUs

    companion object {
        /** Reads sample times from the selected track around [fromUs]..[untilUs] (without decoding anything). */
        fun read(ex: MediaExtractor, fromUs: Long, untilUs: Long): SampleTable {
            ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val pts = ArrayList<Long>()
            val syncs = ArrayList<Long>()
            while (true) {
                val t = ex.sampleTime
                if (t < 0) break
                pts += t
                if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) syncs += t
                // Past the end by a sync frame and a margin: every frame before the end has been seen.
                if (t >= untilUs + LOOK_PAST_US && syncs.last() >= untilUs) break
                if (!ex.advance()) break
            }
            val sorted = pts.distinct().sorted()
            if (sorted.isEmpty()) return SampleTable(emptyList(), emptyList())
            val gaps = sorted.zipWithNext { a, b -> b - a }
            val typical = gaps.sorted().getOrNull(gaps.size / 2) ?: 33_333L
            val frames = sorted.mapIndexedNotNull { i, p ->
                val d = (sorted.getOrNull(i + 1)?.minus(p) ?: typical).coerceAtMost(untilUs - p)
                if (p < untilUs && p + d > fromUs && d > 0) Frame(p, d) else null
            }
            val syncList = syncs.distinct().sorted()
            val groups = frames.groupBy { f -> syncList.lastOrNull { it <= f.ptsUs } ?: syncList.first() }
                .map { (sync, fs) -> Group(sync, fs.sortedBy { it.ptsUs }) }.sortedBy { it.syncUs }
            return SampleTable(frames, groups)
        }

        private const val LOOK_PAST_US = 500_000L
    }
}

/** Copies 8-bit YUV 4:2:0 pictures between codec [Image]s and packed I420 bytes ([width] × [height]). */
internal class YuvFrames(private val width: Int, private val height: Int) {
    fun read(image: Image, out: ByteArray) {
        require(image.format == ImageFormat.YUV_420_888) { "Unexpected picture format ${image.format}" }
        val crop = image.cropRect
        var o = 0
        for (p in 0..2) {
            val plane = image.planes[p]
            val w = if (p == 0) width else width / 2
            val h = if (p == 0) height else height / 2
            val x0 = if (p == 0) crop.left else crop.left / 2
            val y0 = if (p == 0) crop.top else crop.top / 2
            val buf = plane.buffer
            val ps = plane.pixelStride
            val rs = plane.rowStride
            for (y in 0 until h) {
                val row = (y0 + y) * rs + x0 * ps
                if (ps == 1) {
                    buf.position(row); buf.get(out, o, w); o += w
                } else {
                    for (x in 0 until w) out[o++] = buf.get(row + x * ps)
                }
            }
        }
    }

    fun write(src: ByteArray, image: Image) {
        var o = 0
        for (p in 0..2) {
            val plane = image.planes[p]
            val w = if (p == 0) width else width / 2
            val h = if (p == 0) height else height / 2
            val buf = plane.buffer
            val ps = plane.pixelStride
            val rs = plane.rowStride
            for (y in 0 until h) {
                val row = y * rs
                if (ps == 1) {
                    buf.position(row); buf.put(src, o, w); o += w
                } else {
                    for (x in 0 until w) buf.put(row + x * ps, src[o++])
                }
            }
        }
    }
}

/** The reversed sound, AAC-encoded in memory (small next to the picture), or why there is none. */
internal class SoundResult(val format: MediaFormat?, val samples: List<Pair<ByteArray, MediaCodec.BufferInfo>>, val problem: String?)

/**
 * Sound for Reverse (VID-15): [fromUs]..[untilUs] of [input]'s first audio track decoded to 16-bit PCM in a scratch
 * file, then AAC-encoded from the end backwards (each 1024-frame block with its samples in reverse order). A file
 * without sound gives none; a sound this phone can't decode gives none with the reason.
 */
internal class ReverseSound(
    private val resolver: ContentResolver,
    private val input: AiImageInput,
    private val fromUs: Long,
    private val untilUs: Long,
    private val cancelled: () -> Boolean,
) {
    fun run(): SoundResult {
        val ex = MediaExtractor()
        val scratch = File.createTempFile("reverse", ".pcm")
        try {
            resolver.openFileDescriptor(Uri.parse(input.uri), "r")?.use { ex.setDataSource(it.fileDescriptor) } ?: return SoundResult(null, emptyList(), null)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: return SoundResult(null, emptyList(), null)
            val format = ex.getTrackFormat(track)
            ex.selectTrack(track)
            val pcm = try { decode(ex, format, scratch) } catch (e: Exception) {
                return SoundResult(null, emptyList(), "the sound could not be decoded (${e.message ?: e.javaClass.simpleName}), so the reversed copy is silent.")
            }
            if (pcm.frames == 0L) return SoundResult(null, emptyList(), null)
            return encodeBackwards(pcm, scratch)
        } finally {
            ex.release()
            scratch.delete()
        }
    }

    private class Pcm(val rate: Int, val channels: Int, val frames: Long)

    private fun decode(ex: MediaExtractor, format: MediaFormat, scratch: File): Pcm {
        ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var float = false
        var frames = 0L
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            RandomAccessFile(scratch, "rw").use { file ->
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                while (true) {
                    if (cancelled()) throw ModelJobCancelled()
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (n < 0 || ex.sampleTime >= untilUs + 100_000) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = codec.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    } else if (o >= 0) {
                        val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                        val bytesPerFrame = channels * if (float) 4 else 2
                        val n = info.size / bytesPerFrame
                        val out = ByteArray(n * channels * 2)
                        var w = 0
                        for (k in 0 until n) {
                            val t = info.presentationTimeUs + k * 1_000_000L / rate
                            for (c in 0 until channels) {
                                val at = info.offset + (k * channels + c) * if (float) 4 else 2
                                val v = if (float) (buf.getFloat(at).coerceIn(-1f, 1f) * 32767).toInt() else buf.getShort(at).toInt()
                                if (t in fromUs until untilUs) { out[w++] = (v and 0xFF).toByte(); out[w++] = (v shr 8).toByte() }
                            }
                        }
                        if (w > 0) { file.seek(frames * channels * 2); file.write(out, 0, w); frames += w / (channels * 2) }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        return Pcm(rate, channels, frames)
    }

    private fun encodeBackwards(pcm: Pcm, scratch: File): SoundResult {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, pcm.rate, pcm.channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 96_000 * pcm.channels)
        }
        val codec = try { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also { it.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) } } catch (e: Exception) {
            return SoundResult(null, emptyList(), "this phone's AAC encoder refused ${pcm.rate} Hz × ${pcm.channels}, so the reversed copy is silent.")
        }
        val samples = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
        var outFormat: MediaFormat? = null
        val frameBytes = pcm.channels * 2
        try {
            codec.start()
            RandomAccessFile(scratch, "r").use { file ->
                var written = 0L // output frames so far
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                val block = ByteArray(BLOCK * frameBytes)
                val rev = ByteArray(BLOCK * frameBytes)
                while (true) {
                    if (cancelled()) throw ModelJobCancelled()
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val left = pcm.frames - written
                            if (left <= 0) { codec.queueInputBuffer(i, 0, 0, written * 1_000_000L / pcm.rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else {
                                val n = minOf(BLOCK.toLong(), left).toInt()
                                // Output frames written..written+n are input frames (end − written − n)..(end − written), reversed.
                                file.seek((pcm.frames - written - n) * frameBytes)
                                file.readFully(block, 0, n * frameBytes)
                                for (k in 0 until n) System.arraycopy(block, (n - 1 - k) * frameBytes, rev, k * frameBytes, frameBytes)
                                val buf = codec.getInputBuffer(i)!!
                                buf.clear(); buf.put(rev, 0, n * frameBytes)
                                codec.queueInputBuffer(i, 0, n * frameBytes, written * 1_000_000L / pcm.rate, 0)
                                written += n
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) outFormat = codec.outputFormat
                    else if (o >= 0) {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            val buf: ByteBuffer = codec.getOutputBuffer(o)!!
                            val bytes = ByteArray(info.size)
                            buf.position(info.offset); buf.get(bytes)
                            samples += bytes to MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()) }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        return SoundResult(outFormat, samples, null)
    }

    private companion object {
        const val BLOCK = 1024
    }
}

/** Writes the reversed picture as it is encoded, with the reversed sound interleaved by time. */
internal class ReverseWriter(private val muxer: MediaMuxer, private val sound: SoundResult) {
    private var videoTrack = -1
    private var audioTrack = -1
    private var nextAudio = 0

    fun videoFormat(format: MediaFormat) {
        check(videoTrack < 0) { "The video format changed twice." }
        videoTrack = muxer.addTrack(format)
        sound.format?.let { audioTrack = muxer.addTrack(it) }
        muxer.start()
    }

    fun video(buf: ByteBuffer, info: MediaCodec.BufferInfo) {
        check(videoTrack >= 0) { "Video data before its format." }
        muxer.writeSampleData(videoTrack, buf, info)
        audioUntil(info.presentationTimeUs)
    }

    fun finish() {
        check(videoTrack >= 0) { "No video was encoded." }
        audioUntil(Long.MAX_VALUE)
    }

    private fun audioUntil(us: Long) {
        if (audioTrack < 0) return
        while (nextAudio < sound.samples.size && sound.samples[nextAudio].second.presentationTimeUs <= us) {
            val (bytes, info) = sound.samples[nextAudio++]
            muxer.writeSampleData(audioTrack, ByteBuffer.wrap(bytes), info)
        }
    }
}
