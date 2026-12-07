package com.vedit.engine.media.timeline

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Audio peaks for drawing a waveform (MED-15): one byte (0–255) per bucket, [bucketsPerSecond]
 * buckets per second of source audio. Small enough to keep in memory: an hour is 360 KB.
 */
class Waveform(val bucketsPerSecond: Int, val peaks: ByteArray) {
    val durationUs: Long get() = peaks.size * 1_000_000L / bucketsPerSecond

    /** Peak (0..1) over source time `[fromUs, toUs)`. */
    fun peak(fromUs: Long, toUs: Long): Float {
        if (peaks.isEmpty()) return 0f
        val first = (fromUs * bucketsPerSecond / 1_000_000L).coerceIn(0, peaks.lastIndex.toLong()).toInt()
        val last = ((toUs * bucketsPerSecond + 999_999) / 1_000_000L).coerceIn(first + 1L, peaks.size.toLong()).toInt()
        var max = 0
        for (i in first until last) {
            val v = peaks[i].toInt() and 0xFF
            if (v > max) max = v
        }
        return max / 255f
    }

    fun encode(): ByteArray {
        val bytes = ByteArrayOutputStream(peaks.size + 16)
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(FORMAT)
            out.writeInt(bucketsPerSecond)
            out.writeInt(peaks.size)
            out.write(peaks)
        }
        return bytes.toByteArray()
    }

    companion object {
        const val DEFAULT_BUCKETS_PER_SECOND = 100
        private const val MAGIC = 0x56574631 // "VWF1"
        private const val FORMAT = 1
        private const val MAX_BUCKETS = 50_000_000

        /** Reads a waveform written by [encode]; throws [IOException] if the data is not one. */
        fun decode(input: InputStream): Waveform = DataInputStream(input).use { data ->
            if (data.readInt() != MAGIC || data.readInt() != FORMAT) throw IOException("not a VEDIT waveform file")
            val rate = data.readInt()
            val count = data.readInt()
            if (rate !in 1..10_000 || count !in 0..MAX_BUCKETS) throw IOException("damaged waveform header")
            val peaks = ByteArray(count)
            data.readFully(peaks)
            Waveform(rate, peaks)
        }
    }
}

/**
 * Turns decoded PCM into [Waveform] peaks as it streams in, so a whole file is never held in memory.
 * Samples are interleaved; the peak of a bucket is the largest absolute sample over all channels.
 * The sample rate and channel count can change mid-stream (a decoder's output format change).
 */
class WaveformAccumulator(private val bucketsPerSecond: Int = Waveform.DEFAULT_BUCKETS_PER_SECOND) {
    private val out = ByteArrayOutputStream()
    private var sampleRate = 0
    private var channels = 0
    /** Fractional position in buckets, kept exact: frames consumed × bucketsPerSecond. */
    private var framesInBucketScaled = 0L
    private var bucketPeak = 0f
    private var hasPartial = false

    fun setFormat(sampleRate: Int, channels: Int) {
        require(sampleRate > 0 && channels > 0) { "invalid audio format $sampleRate Hz × $channels" }
        this.sampleRate = sampleRate
        this.channels = channels
    }

    /** Adds interleaved 16-bit samples. */
    fun addPcm16(samples: ShortArray, count: Int = samples.size) {
        check(sampleRate > 0) { "setFormat first" }
        var i = 0
        while (i + channels <= count) {
            var peak = 0f
            for (c in 0 until channels) {
                val v = kotlin.math.abs(samples[i + c].toInt()) / 32768f
                if (v > peak) peak = v
            }
            addFrame(peak)
            i += channels
        }
    }

    /** Adds interleaved float samples in −1..1. */
    fun addFloat(samples: FloatArray, count: Int = samples.size) {
        check(sampleRate > 0) { "setFormat first" }
        var i = 0
        while (i + channels <= count) {
            var peak = 0f
            for (c in 0 until channels) {
                val v = kotlin.math.abs(samples[i + c])
                if (v > peak) peak = v
            }
            addFrame(peak)
            i += channels
        }
    }

    private fun addFrame(peak: Float) {
        if (peak > bucketPeak) bucketPeak = peak
        hasPartial = true
        framesInBucketScaled += bucketsPerSecond
        if (framesInBucketScaled >= sampleRate) {
            framesInBucketScaled -= sampleRate
            flushBucket()
        }
    }

    private fun flushBucket() {
        out.write((bucketPeak.coerceIn(0f, 1f) * 255f + 0.5f).toInt())
        bucketPeak = 0f
        hasPartial = false
    }

    fun finish(): Waveform {
        if (hasPartial) flushBucket()
        return Waveform(bucketsPerSecond, out.toByteArray())
    }
}
