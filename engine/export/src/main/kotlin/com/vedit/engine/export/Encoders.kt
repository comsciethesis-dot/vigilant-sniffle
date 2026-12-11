package com.vedit.engine.export

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.view.Surface
import com.vedit.core.model.FrameRate
import com.vedit.core.model.Resolution
import com.vedit.core.model.VideoCodec
import com.vedit.engine.export.plan.ExportPlanner
import java.nio.ByteOrder
import kotlin.random.Random

/** Thrown with the reason shown to the owner. */
class ExportFailure(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The H.264 or HEVC encoder fed by GL through its input surface (EXP-01, EXP-08). */
internal class VideoEncoder(
    name: String,
    size: Resolution,
    rate: FrameRate,
    bitrate: Int,
    private val sink: MuxerSink,
    /** Seconds between sync frames: 1 for exports, shorter for proxies so they seek fast (PRV-08). */
    keyFrameIntervalS: Float = 1f,
    /** H.264 or HEVC (EXP-08). */
    videoCodec: VideoCodec = VideoCodec.H264,
) : AutoCloseable {
    private val codec: MediaCodec = MediaCodec.createByCodecName(name)
    val inputSurface: Surface
    private val info = MediaCodec.BufferInfo()
    var done = false
        private set

    init {
        val format = MediaFormat.createVideoFormat(videoCodec.mime, size.width, size.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setFloat(MediaFormat.KEY_FRAME_RATE, rate.numerator.toFloat() / rate.denominator)
            setFloat(MediaFormat.KEY_I_FRAME_INTERVAL, keyFrameIntervalS)
            // 8-bit SDR BT.709, limited range (CLAUDE.md "Rendering").
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw ExportFailure("The ${videoCodec.label} encoder $name refused ${size.width}×${size.height} at ${rate.label} fps: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    /** Moves every finished frame to the muxer; with [untilEnd], waits for the end of the stream. */
    fun drain(untilEnd: Boolean) {
        val deadline = System.nanoTime() + STALL_NS
        while (!done) {
            val index = codec.dequeueOutputBuffer(info, if (untilEnd) WAIT_US else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!untilEnd) return
                    if (System.nanoTime() > deadline) throw ExportFailure("The video encoder stopped producing frames.")
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> sink.addVideo(codec.outputFormat)
                index >= 0 -> {
                    val buf = codec.getOutputBuffer(index)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) sink.write(true, buf, info)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                    codec.releaseOutputBuffer(index, false)
                }
            }
        }
    }

    /** Ends the stream; the video track ends at [endUs] (the last frame lasts one frame). */
    fun finish(endUs: Long) {
        codec.signalEndOfInputStream()
        drain(untilEnd = true)
        sink.endTrack(video = true, ptsUs = endUs)
    }

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { inputSurface.release() }
    }

    private companion object {
        const val WAIT_US = 10_000L
        const val STALL_NS = 10_000_000_000L
    }
}

/**
 * AAC-LC 48 kHz stereo from the mixer's float samples (EXP-01), 16-bit with TPDF dither. Output units are
 * stamped by count, without the encoder's priming and end padding ([AacTiming], [AacDelay]), so the sound
 * starts at time zero and ends with the video.
 */
internal class AudioEncoder(private val sink: MuxerSink, delaySamples: Int = AacDelay.samples()) : AutoCloseable {
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private val random = Random(1)
    private val timing = AacTiming(delaySamples, ExportPlanner.AUDIO_SAMPLE_RATE)
    private var units = 0L
    /** Samples of real sound queued; set by [finish]. Units starting past it are padding and dropped. */
    private var endSamples = Long.MAX_VALUE
    var done = false
        private set

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, ExportPlanner.AUDIO_SAMPLE_RATE, ExportPlanner.AUDIO_CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, ExportPlanner.AUDIO_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_FRAMES * 4)
        }
        val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format)
            ?: throw ExportFailure("This device has no AAC encoder for 48 kHz stereo.")
        codec = MediaCodec.createByCodecName(name)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw ExportFailure("The AAC encoder $name refused 48 kHz stereo: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    /**
     * Encodes [frames] stereo frames of [mix] (interleaved float) that start at 48 kHz sample [firstSample].
     * Samples beyond ±1 are clipped. [frames] must not exceed [MAX_FRAMES].
     */
    fun encode(mix: FloatArray, frames: Int, firstSample: Long) {
        val index = inputIndex()
        val buf = codec.getInputBuffer(index)!!.order(ByteOrder.LITTLE_ENDIAN)
        buf.clear()
        val shorts = buf.asShortBuffer()
        for (i in 0 until frames * 2) {
            // Triangular dither of one LSB before rounding to 16 bits.
            val dither = (random.nextFloat() - random.nextFloat())
            val v = (mix[i].coerceIn(-1f, 1f) * 32767f + dither).let { Math.round(it) }.coerceIn(-32768, 32767)
            shorts.put(v.toShort())
        }
        codec.queueInputBuffer(index, 0, frames * 4, com.vedit.engine.audio.mix.AudioTime.timeOf(firstSample), 0)
        drain(untilEnd = false)
    }

    /** Ends the stream; the audio track ends exactly at [endSample], like the video. */
    fun finish(endSample: Long) {
        endSamples = endSample
        codec.queueInputBuffer(inputIndex(), 0, 0, com.vedit.engine.audio.mix.AudioTime.timeOf(endSample), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drain(untilEnd = true)
        sink.endTrack(video = false, ptsUs = endSample * 1_000_000L / ExportPlanner.AUDIO_SAMPLE_RATE)
    }

    private fun inputIndex(): Int {
        val deadline = System.nanoTime() + STALL_NS
        while (true) {
            val index = codec.dequeueInputBuffer(WAIT_US)
            if (index >= 0) return index
            drain(untilEnd = false)
            if (System.nanoTime() > deadline) throw ExportFailure("The audio encoder stopped accepting sound.")
        }
    }

    fun drain(untilEnd: Boolean) {
        val deadline = System.nanoTime() + STALL_NS
        while (!done) {
            val index = codec.dequeueOutputBuffer(info, if (untilEnd) WAIT_US else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!untilEnd) return
                    if (System.nanoTime() > deadline) throw ExportFailure("The audio encoder stopped producing sound.")
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> sink.addAudio(codec.outputFormat)
                index >= 0 -> {
                    val buf = codec.getOutputBuffer(index)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        val n = units++
                        val pts = timing.ptsOf(n)
                        if (pts != null && !timing.isPadding(n, endSamples)) {
                            info.presentationTimeUs = pts
                            sink.write(false, buf, info)
                        }
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                    codec.releaseOutputBuffer(index, false)
                }
            }
        }
    }

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
    }

    companion object {
        /** Stereo frames per input buffer. */
        const val MAX_FRAMES = 1024
        private const val WAIT_US = 10_000L
        private const val STALL_NS = 10_000_000_000L
    }
}
