package com.vedit.engine.audio.dsp

import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * Reverb (AUD-12): Schroeder–Moorer reverb in the layout of Jezar's Freeverb (public domain): per channel eight
 * damped feedback combs in parallel, then four allpasses in series; the right channel's delays are 23 frames longer
 * for width. Delay lengths are Freeverb's, scaled from 44.1 to 48 kHz. The space sets the combs' feedback, the
 * damping and a pre-delay; the tail rings out after the clip ends ([tailFrames]).
 */
class Reverb {
    /** A space: comb feedback, damping (0..1), pre-delay in ms. */
    data class Space(val feedback: Double, val damp: Double, val preDelayMs: Double)

    private val combL = COMBS.map { Comb(scale(it)) }.toTypedArray()
    private val combR = COMBS.map { Comb(scale(it + SPREAD)) }.toTypedArray()
    private val apL = ALLPASSES.map { Allpass(scale(it)) }.toTypedArray()
    private val apR = ALLPASSES.map { Allpass(scale(it + SPREAD)) }.toTypedArray()
    private val pre = FloatArray(MAX_PRE * 2)
    private var prePos = 0
    private var preFrames = 0
    private var wet = 0.0
    private var feedback = 0.84
    var tailFrames = 0
        private set

    val active: Boolean get() = wet > 0.0

    fun set(space: Space, wet: Double) {
        this.wet = wet.coerceAtLeast(0.0) * WET_SCALE
        feedback = space.feedback
        for (c in combL) c.set(space.feedback, space.damp)
        for (c in combR) c.set(space.feedback, space.damp)
        preFrames = (space.preDelayMs * 48).roundToInt().coerceIn(0, MAX_PRE - 1)
        // RT60 of the longest comb: 60 dB / (−20·log10(g) per pass).
        val longest = scale(COMBS.last() + SPREAD)
        tailFrames = if (!active) 0 else minOf(MAX_TAIL, preFrames + (3.0 * longest / -log10(feedback)).toInt() + 4_800)
    }

    fun reset() {
        for (c in combL) c.reset(); for (c in combR) c.reset()
        for (a in apL) a.reset(); for (a in apR) a.reset()
        pre.fill(0f); prePos = 0
    }

    fun process(buf: FloatArray, offset: Int, frames: Int) {
        for (k in 0 until frames) {
            val i = (offset + k) * 2
            val xl = buf[i]
            val xr = buf[i + 1]
            // Pre-delay on the mono input.
            var read = prePos - preFrames
            if (read < 0) read += MAX_PRE
            val input = if (preFrames == 0) (xl + xr) * INPUT_GAIN else pre[read]
            pre[prePos] = (xl + xr) * INPUT_GAIN
            prePos++; if (prePos == MAX_PRE) prePos = 0
            var ol = 0f
            var or = 0f
            for (c in combL) ol += c.process(input)
            for (c in combR) or += c.process(input)
            for (a in apL) ol = a.process(ol)
            for (a in apR) or = a.process(or)
            buf[i] = (xl + wet * ol).toFloat()
            buf[i + 1] = (xr + wet * or).toFloat()
        }
    }

    private class Comb(size: Int) {
        private val b = FloatArray(size)
        private var p = 0
        private var store = 0f
        private var fb = 0.84f
        private var d1 = 0.2f
        private var d2 = 0.8f
        fun set(feedback: Double, damp: Double) { fb = feedback.toFloat(); d1 = damp.toFloat(); d2 = 1 - d1 }
        fun reset() { b.fill(0f); store = 0f; p = 0 }
        fun process(x: Float): Float {
            val out = b[p]
            store = out * d2 + store * d1
            if (store > -1e-20f && store < 1e-20f) store = 0f
            b[p] = x + store * fb
            p++; if (p == b.size) p = 0
            return out
        }
    }

    private class Allpass(size: Int) {
        private val b = FloatArray(size)
        private var p = 0
        fun reset() { b.fill(0f); p = 0 }
        fun process(x: Float): Float {
            val buffered = b[p]
            val out = buffered - x
            var v = x + buffered * 0.5f
            if (v > -1e-20f && v < 1e-20f) v = 0f
            b[p] = v
            p++; if (p == b.size) p = 0
            return out
        }
    }

    companion object {
        private val COMBS = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        private val ALLPASSES = intArrayOf(556, 441, 341, 225)
        private const val SPREAD = 23
        private const val INPUT_GAIN = 0.015f
        private const val WET_SCALE = 2.0
        private const val MAX_PRE = 4_800
        const val MAX_TAIL = 6 * 48_000
        private fun scale(n: Int) = (n * 48_000.0 / 44_100.0).roundToInt()

        val ROOM = Space(feedback = 0.80, damp = 0.35, preDelayMs = 8.0)
        val HALL = Space(feedback = 0.88, damp = 0.30, preDelayMs = 25.0)
        val CHURCH = Space(feedback = 0.93, damp = 0.20, preDelayMs = 40.0)
        val SMALL = Space(feedback = 0.72, damp = 0.45, preDelayMs = 4.0)
        val CAVE = Space(feedback = 0.94, damp = 0.65, preDelayMs = 30.0)
    }
}
