package com.vedit.engine.export

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import com.vedit.core.model.VLog
import com.vedit.engine.export.plan.ExportPlanner
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The AAC priming delay of this device's encoder and decoder together, measured, not assumed (CLAUDE.md
 * rule 7). AAC encoders put a few silent "priming" frames before the sound, and MediaMuxer can't write the
 * edit list that would tell players to skip them, so without care the exported sound starts late and runs
 * long (the 64 ms of the Part A report).
 *
 * The probe encodes 2048 samples of silence and then a 1 kHz burst with the same encoder settings as the
 * export, decodes every packet with the platform AAC decoder (the one players use), and finds where the
 * burst comes out. The difference from where it went in is the delay in samples. [AacTiming] then drops the
 * whole priming packets and timestamps the rest by count, so decoded sound lines up with time zero.
 */
internal object AacDelay {
    /** Samples per AAC-LC access unit. */
    const val FRAME = 1024
    private const val ONSET_AT = 2048
    private const val TOTAL = 8 * FRAME
    private const val THRESHOLD = 0.25f
    @Volatile private var cached: Int? = null

    /** The measured delay in samples (cached for the process); throws [ExportFailure] if it can't be measured. */
    fun samples(): Int = cached ?: measure().also { cached = it; VLog.i("AacDelay", "Measured AAC encoder+decoder delay: $it samples") }

    /** The probe's input: silence, then a 1 kHz sine at 0.8 from [ONSET_AT], stereo interleaved. */
    fun probeSignal(): FloatArray = FloatArray(TOTAL * 2) { i ->
        val n = i / 2
        if (n < ONSET_AT) 0f else (0.8 * sin(2 * PI * 1000.0 * (n - ONSET_AT) / ExportPlanner.AUDIO_SAMPLE_RATE)).toFloat()
    }

    /** First frame whose left channel passes [THRESHOLD], or -1. */
    fun onset(stereo: FloatArray, frames: Int = stereo.size / 2): Int {
        for (n in 0 until frames) if (abs(stereo[n * 2]) > THRESHOLD) return n
        return -1
    }

    private fun measure(): Int {
        val input = probeSignal()
        val packets = encode(input)
        val decoded = decode(packets.first, packets.second)
        val inOnset = onset(input)
        val outOnset = onset(decoded)
        if (outOnset < 0) throw ExportFailure("The AAC encoder test produced no sound, so the sound's start can't be aligned.")
        val delay = outOnset - inOnset
        if (delay < 0 || delay > 4 * FRAME) throw ExportFailure("The AAC encoder test gave an unexpected delay of $delay samples.")
        return delay
    }

    private fun format(): MediaFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, ExportPlanner.AUDIO_SAMPLE_RATE, ExportPlanner.AUDIO_CHANNELS).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, ExportPlanner.AUDIO_BITRATE)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME * 4)
    }

    /** Encodes [input]; returns the codec-specific data and the access units in order. */
    private fun encode(input: FloatArray): Pair<ByteArray, List<ByteArray>> {
        val fmt = format()
        val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(fmt) ?: throw ExportFailure("This device has no AAC encoder for 48 kHz stereo.")
        val codec = MediaCodec.createByCodecName(name)
        val info = MediaCodec.BufferInfo()
        var csd = ByteArray(0)
        val units = ArrayList<ByteArray>()
        try {
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            var fed = 0
            var eos = false
            var done = false
            val deadline = System.nanoTime() + 10_000_000_000L
            while (!done) {
                if (System.nanoTime() > deadline) throw ExportFailure("The AAC encoder test did not finish.")
                if (!eos) {
                    val i = codec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val frames = TOTAL / 2 // fed in two halves like the export's buffers
                        if (fed >= TOTAL) {
                            codec.queueInputBuffer(i, 0, 0, fed * 1_000_000L / ExportPlanner.AUDIO_SAMPLE_RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eos = true
                        } else {
                            val buf = codec.getInputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN)
                            buf.clear()
                            val n = minOf(frames, TOTAL - fed, buf.capacity() / 4)
                            val shorts = buf.asShortBuffer()
                            for (k in 0 until n * 2) shorts.put((input[fed * 2 + k] * 32767f).roundToInt().toShort())
                            codec.queueInputBuffer(i, 0, n * 4, fed * 1_000_000L / ExportPlanner.AUDIO_SAMPLE_RATE, 0)
                            fed += n
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5_000)
                if (o >= 0) {
                    val out = codec.getOutputBuffer(o)!!
                    val bytes = ByteArray(info.size).also { out.position(info.offset); out.get(it) }
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) csd = bytes else if (info.size > 0) units += bytes
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                    codec.releaseOutputBuffer(o, false)
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        return csd to units
    }

    /** Decodes [units] from the first one with the platform AAC decoder; interleaved float stereo. */
    private fun decode(csd: ByteArray, units: List<ByteArray>): FloatArray {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, ExportPlanner.AUDIO_SAMPLE_RATE, ExportPlanner.AUDIO_CHANNELS).apply {
            setInteger(MediaFormat.KEY_IS_ADTS, 0)
            setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(csd))
        }
        val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(fmt) ?: throw ExportFailure("This device has no AAC decoder to check the exported sound with.")
        val codec = MediaCodec.createByCodecName(name)
        val info = MediaCodec.BufferInfo()
        val out = ArrayList<Float>()
        try {
            codec.configure(fmt, null, null, 0)
            codec.start()
            var next = 0
            var eos = false
            var done = false
            val deadline = System.nanoTime() + 10_000_000_000L
            while (!done) {
                if (System.nanoTime() > deadline) throw ExportFailure("The AAC decoder test did not finish.")
                if (!eos) {
                    val i = codec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val pts = next.toLong() * FRAME * 1_000_000L / ExportPlanner.AUDIO_SAMPLE_RATE
                        if (next >= units.size) {
                            codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eos = true
                        } else {
                            val buf = codec.getInputBuffer(i)!!
                            buf.clear(); buf.put(units[next])
                            codec.queueInputBuffer(i, 0, units[next].size, pts, 0)
                            next++
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5_000)
                if (o >= 0) {
                    val b = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    b.position(info.offset); b.limit(info.offset + info.size)
                    val s = b.asShortBuffer()
                    while (s.hasRemaining()) out += s.get() / 32768f
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                    codec.releaseOutputBuffer(o, false)
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        return out.toFloatArray()
    }
}

/**
 * Timestamps for AAC access units from their count (EXP-01): unit k carries samples from
 * `k × 1024 − delay`. Units that hold only priming are dropped ([skip] of them, the delay rounded to the
 * nearest whole unit, so any remainder is under half a unit, 10.7 ms), and the rest are stamped from 0.
 * Pure, so the rule is unit-tested.
 */
class AacTiming(delaySamples: Int, private val sampleRate: Int) {
    val skip: Int = ((delaySamples + AacDelay.FRAME / 2) / AacDelay.FRAME)

    /** Presentation time of access unit [index] (counted from the encoder's first), or null to drop it. */
    fun ptsOf(index: Long): Long? {
        val k = index - skip
        if (k < 0) return null
        return k * AacDelay.FRAME * 1_000_000L / sampleRate
    }

    /** True if unit [index] starts at or after [endSamples] and holds only the encoder's end padding. */
    fun isPadding(index: Long, endSamples: Long): Boolean = (index - skip) * AacDelay.FRAME >= endSamples
}
