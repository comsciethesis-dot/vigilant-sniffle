package com.vedit.engine.audio.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A stereo second-order filter (Direct Form I, double precision), with the designs of R. Bristow-Johnson's "Audio EQ
 * Cookbook" (public domain formulas). Used by the equalizer (AUD-08), the voice effects and the loudness meter.
 * [process] works in place, per sample, and never allocates.
 */
class Biquad {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private var x1l = 0.0; private var x2l = 0.0; private var y1l = 0.0; private var y2l = 0.0
    private var x1r = 0.0; private var x2r = 0.0; private var y1r = 0.0; private var y2r = 0.0

    /** True when the filter passes the sound unchanged (and [process] can be skipped). */
    var isFlat = true
        private set

    fun flat(): Biquad = set(1.0, 0.0, 0.0, 1.0, 0.0, 0.0).also { isFlat = true }

    /** Low shelf at [f0] Hz, [gainDb], shelf slope 1. */
    fun lowShelf(f0: Double, gainDb: Double, fs: Double = FS): Biquad = shelf(true, f0, gainDb, fs)

    /** High shelf at [f0] Hz, [gainDb], shelf slope 1. */
    fun highShelf(f0: Double, gainDb: Double, fs: Double = FS): Biquad = shelf(false, f0, gainDb, fs)

    /** Peaking (bell) filter at [f0] Hz with quality [q]. */
    fun peak(f0: Double, gainDb: Double, q: Double, fs: Double = FS): Biquad {
        if (gainDb == 0.0) return flat()
        val a = 10.0.pow(gainDb / 40)
        val w0 = 2 * PI * f0 / fs
        val alpha = sin(w0) / (2 * q)
        val c = cos(w0)
        return set(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
    }

    fun lowPass(f0: Double, q: Double = 0.7071, fs: Double = FS): Biquad {
        val w0 = 2 * PI * f0 / fs
        val alpha = sin(w0) / (2 * q)
        val c = cos(w0)
        return set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha)
    }

    fun highPass(f0: Double, q: Double = 0.7071, fs: Double = FS): Biquad {
        val w0 = 2 * PI * f0 / fs
        val alpha = sin(w0) / (2 * q)
        val c = cos(w0)
        return set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
    }

    /** Raw coefficients (normalised by [a0]). */
    fun set(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double): Biquad {
        this.b0 = b0 / a0; this.b1 = b1 / a0; this.b2 = b2 / a0; this.a1 = a1 / a0; this.a2 = a2 / a0
        isFlat = this.b0 == 1.0 && this.b1 == 0.0 && this.b2 == 0.0 && this.a1 == 0.0 && this.a2 == 0.0
        return this
    }

    private fun shelf(low: Boolean, f0: Double, gainDb: Double, fs: Double): Biquad {
        if (gainDb == 0.0) return flat()
        val a = 10.0.pow(gainDb / 40)
        val w0 = 2 * PI * f0 / fs
        val c = cos(w0)
        val alpha = sin(w0) / 2 * sqrt(2.0) // shelf slope S = 1
        val sa = 2 * sqrt(a) * alpha
        return if (low) set(
            a * ((a + 1) - (a - 1) * c + sa), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - sa),
            (a + 1) + (a - 1) * c + sa, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - sa,
        ) else set(
            a * ((a + 1) + (a - 1) * c + sa), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - sa),
            (a + 1) - (a - 1) * c + sa, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - sa,
        )
    }

    fun reset() {
        x1l = 0.0; x2l = 0.0; y1l = 0.0; y2l = 0.0; x1r = 0.0; x2r = 0.0; y1r = 0.0; y2r = 0.0
    }

    /** Filters [frames] interleaved stereo frames of [buf] from frame [offset], in place. */
    fun process(buf: FloatArray, offset: Int, frames: Int) {
        var i = offset * 2
        val end = (offset + frames) * 2
        while (i < end) {
            val xl = buf[i].toDouble()
            val yl = b0 * xl + b1 * x1l + b2 * x2l - a1 * y1l - a2 * y2l
            x2l = x1l; x1l = xl; y2l = y1l; y1l = flush(yl)
            buf[i] = yl.toFloat()
            val xr = buf[i + 1].toDouble()
            val yr = b0 * xr + b1 * x1r + b2 * x2r - a1 * y1r - a2 * y2r
            x2r = x1r; x1r = xr; y2r = y1r; y1r = flush(yr)
            buf[i + 1] = yr.toFloat()
            i += 2
        }
    }

    /** One mono sample through the left channel's state (the loudness meter runs one filter per channel). */
    fun processLeft(x: Double): Double {
        val y = b0 * x + b1 * x1l + b2 * x2l - a1 * y1l - a2 * y2l
        x2l = x1l; x1l = x; y2l = y1l; y1l = flush(y)
        return y
    }

    companion object {
        const val FS = 48_000.0
        /** Denormals become zero, so silence after a sound costs nothing. */
        internal fun flush(v: Double): Double = if (v > -1e-25 && v < 1e-25) 0.0 else v
    }
}
