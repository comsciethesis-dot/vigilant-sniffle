package com.vedit.engine.audio.mix

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** Measurements on rendered stereo float sound (left channel unless said). */
object Analysis {
    fun rms(buf: FloatArray, from: Int, to: Int): Double {
        var s = 0.0
        for (k in from until to) { val v = buf[k * 2].toDouble(); s += v * v }
        return sqrt(s / (to - from))
    }

    fun db(x: Double) = 20 * log10(x)

    /** Amplitude of the [hz] component of frames [from]..[to] (Goertzel, left channel, Hann window). */
    fun toneAmplitude(buf: FloatArray, from: Int, to: Int, hz: Double): Double {
        val n = to - from
        var re = 0.0; var im = 0.0; var wsum = 0.0
        for (k in 0 until n) {
            val w = 0.5 - 0.5 * cos(2 * PI * k / (n - 1))
            val v = buf[(from + k) * 2] * w
            val ph = 2 * PI * hz * (from + k) / 48_000
            re += v * cos(ph); im += v * sin(ph); wsum += w
        }
        return 2 * sqrt(re * re + im * im) / wsum
    }

    /** The frequency between [lo] and [hi] (step [step]) with the most energy in frames [from]..[to]. */
    fun peakHz(buf: FloatArray, from: Int, to: Int, lo: Double, hi: Double, step: Double = 0.5): Double {
        var best = lo; var bestA = -1.0
        var f = lo
        while (f <= hi) { val a = toneAmplitude(buf, from, to, f); if (a > bestA) { bestA = a; best = f }; f += step }
        return best
    }

    /**
     * Spectrogram in dB: frames of 2048 (hop 1024), energy in 24 bands spaced logarithmically from 80 Hz to 16 kHz,
     * of the mono sum. Floor at −100 dB.
     */
    fun spectrogram(buf: FloatArray, frames: Int): Array<DoubleArray> {
        val size = 2048; val hop = 1024
        val edges = DoubleArray(25) { 80.0 * Math.pow(16_000.0 / 80, it / 24.0) }
        val out = ArrayList<DoubleArray>()
        val re = DoubleArray(size); val im = DoubleArray(size)
        var start = 0
        while (start + size <= frames) {
            for (k in 0 until size) {
                val w = 0.5 - 0.5 * cos(2 * PI * k / (size - 1))
                re[k] = (buf[(start + k) * 2] + buf[(start + k) * 2 + 1]) * 0.5 * w; im[k] = 0.0
            }
            fft(re, im)
            val bands = DoubleArray(24)
            for (bin in 1 until size / 2) {
                val hz = bin * 48_000.0 / size
                val b = edges.indexOfLast { it <= hz }
                if (b in 0 until 24) bands[b] += re[bin] * re[bin] + im[bin] * im[bin]
            }
            out += DoubleArray(24) { maxOf(-100.0, 10 * log10(bands[it] + 1e-12)) }
            start += hop
        }
        return out.toTypedArray()
    }

    /** Mean absolute difference in dB between two spectrograms, over cells where either is above −80 dB. */
    fun spectralDifference(a: Array<DoubleArray>, b: Array<DoubleArray>): Double {
        var sum = 0.0; var n = 0
        for (i in 0 until minOf(a.size, b.size)) for (j in 0 until 24) {
            if (a[i][j] < -80 && b[i][j] < -80) continue
            sum += kotlin.math.abs(a[i][j] - b[i][j]); n++
        }
        return if (n == 0) 0.0 else sum / n
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            for (i in 0 until n step len) for (k in 0 until len / 2) {
                val c = cos(ang * k); val s = sin(ang * k)
                val ur = re[i + k]; val ui = im[i + k]
                val vr = re[i + k + len / 2] * c - im[i + k + len / 2] * s
                val vi = re[i + k + len / 2] * s + im[i + k + len / 2] * c
                re[i + k] = ur + vr; im[i + k] = ui + vi
                re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
            }
            len = len shl 1
        }
    }
}
