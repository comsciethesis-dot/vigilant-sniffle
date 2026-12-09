package com.vedit.engine.audio.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/**
 * The master limiter (AUD-09), always on at the mix's output, preview and export alike: no sample leaves above
 * [CEILING] (−1 dBFS). It looks [LOOKAHEAD] frames (5 ms) ahead: the gain needed by every frame in the window
 * (sliding minimum), smoothed by a moving average over the same window, so the gain is already down when a peak
 * arrives and never steps (no crackle at 1000 % volume); it recovers over [RELEASE_S]. The output is the input
 * [LOOKAHEAD] frames late: the mixer makes its sound that much ahead, so the result stays in sync.
 * Allocation-free; one instance per mix.
 */
class MasterLimiter {
    private val need = FloatArray(WINDOW)          // gain each frame needs, by frame
    private val minQueue = IntArray(WINDOW)        // monotonic queue of frame numbers (mod WINDOW) for the sliding minimum
    private val minFrame = LongArray(WINDOW)
    private var qHead = 0
    private var qSize = 0
    private val smooth = FloatArray(WINDOW)        // the released gains in the averaging window
    private var sum = 0.0
    private val delay = FloatArray(LOOKAHEAD * 2)
    private var n = 0L
    private var released = 1.0

    fun reset() {
        need.fill(1f); smooth.fill(1f); delay.fill(0f)
        qHead = 0; qSize = 0; sum = WINDOW.toDouble(); n = 0; released = 1.0
    }

    init { reset() }

    /**
     * Takes [frames] frames of [input] (from frame [inOffset]) and writes the limited sound, [LOOKAHEAD] frames late,
     * into [out] from frame [outOffset]. [input] and [out] may be the same array at the same offset.
     */
    fun process(input: FloatArray, inOffset: Int, out: FloatArray, outOffset: Int, frames: Int) {
        for (k in 0 until frames) {
            val i = (inOffset + k) * 2
            val l = input[i]
            val r = input[i + 1]
            val peak = maxOf(abs(l), abs(r))
            val g = if (peak > CEILING) CEILING / peak else 1f
            val slot = (n % WINDOW).toInt()
            // Sliding minimum over the frames n − LOOKAHEAD … n.
            while (qSize > 0 && minFrame[qHead] <= n - WINDOW) { qHead = (qHead + 1) % WINDOW; qSize-- }
            while (qSize > 0 && need[minQueue[(qHead + qSize - 1) % WINDOW]] >= g) qSize--
            need[slot] = g
            minQueue[(qHead + qSize) % WINDOW] = slot
            minFrame[(qHead + qSize) % WINDOW] = n
            qSize++
            val m = need[minQueue[qHead]].toDouble()
            // Release: rises slowly back towards 1, never above what the window needs.
            released = minOf(m, released + (1 - released) * RELEASE)
            sum += released - smooth[slot]
            smooth[slot] = released.toFloat()
            val gain = (sum / WINDOW).coerceAtMost(1.0)
            // The frame LOOKAHEAD back: every gain averaged above had it in its window.
            val d = (n % LOOKAHEAD).toInt()
            val dl = delay[d * 2]
            val dr = delay[d * 2 + 1]
            delay[d * 2] = l
            delay[d * 2 + 1] = r
            val o = (outOffset + k) * 2
            out[o] = (dl * gain).toFloat().coerceIn(-CEILING, CEILING)
            out[o + 1] = (dr * gain).toFloat().coerceIn(-CEILING, CEILING)
            n++
        }
    }

    companion object {
        val CEILING: Float = 10.0.pow(-1.0 / 20).toFloat()
        const val LOOKAHEAD = 240
        /** The window covers the delayed frame and the [LOOKAHEAD] frames after it. */
        private const val WINDOW = LOOKAHEAD + 1
        const val RELEASE_S = 0.08
        private val RELEASE = 1 - exp(-1.0 / (RELEASE_S * 48_000))
    }
}
