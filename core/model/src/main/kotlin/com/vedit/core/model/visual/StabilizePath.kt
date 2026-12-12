package com.vedit.core.model.visual

import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * From frame-to-frame camera motion to a [Stabilization] (VID-16): the motions are added up into the camera's path,
 * the path is smoothed (Gaussian, wider with [Stabilization.strength]), and each frame's correction is the path minus
 * its smoothed self, limited to the margin. Pure.
 */
object StabilizePath {
    /** Gaussian width in frames for a strength of 1..100 (about 0.2 s to 1.5 s at 30 fps). */
    fun sigmaFrames(strength: Int): Double = 6.0 + strength.coerceIn(1, 100) * 0.4

    /**
     * [motions][k] is the motion from frame k − 1 to frame k (the first is ignored), measured on [w]×[h] pictures;
     * [timesUs] the frames' source times.
     */
    fun build(timesUs: List<Long>, motions: List<MotionEstimator.Motion>, w: Int, h: Int, strength: Int, margin: Double): Stabilization {
        require(timesUs.size == motions.size && timesUs.isNotEmpty()) { "one motion per frame" }
        val n = timesUs.size
        val px = DoubleArray(n)
        val py = DoubleArray(n)
        val pa = DoubleArray(n)
        for (k in 1 until n) {
            px[k] = px[k - 1] + motions[k].dx
            py[k] = py[k - 1] + motions[k].dy
            pa[k] = pa[k - 1] + Math.toDegrees(motions[k].radians)
        }
        val sigma = sigmaFrames(strength)
        val sx = smooth(px, sigma)
        val sy = smooth(py, sigma)
        val sa = smooth(pa, sigma)
        val m = margin.coerceIn(Stabilization.MIN_MARGIN, Stabilization.MAX_MARGIN)
        val limit = (m * Stabilization.UNIT).roundToInt()
        return Stabilization(
            strength = strength.coerceIn(1, 100),
            margin = m,
            timesUs = timesUs,
            dx = List(n) { ((px[it] - sx[it]) / w * Stabilization.UNIT).roundToInt().coerceIn(-limit, limit) },
            dy = List(n) { ((py[it] - sy[it]) / h * Stabilization.UNIT).roundToInt().coerceIn(-limit, limit) },
            angle = List(n) { ((sa[it] - pa[it]) * Stabilization.ANGLE_UNIT).roundToInt().coerceIn(-MAX_TURN, MAX_TURN) },
        )
    }

    /** Turns beyond 5° are not corrected (that is the camera turning, not shaking). */
    private const val MAX_TURN = 5_000

    /** Gaussian smoothing; the ends are mirrored so the path does not bend towards zero there. */
    fun smooth(x: DoubleArray, sigma: Double): DoubleArray {
        val n = x.size
        val r = (3 * sigma).roundToInt().coerceAtLeast(1)
        val kernel = DoubleArray(2 * r + 1) { exp(-0.5 * ((it - r) / sigma).let { d -> d * d }) }
        return DoubleArray(n) { i ->
            var s = 0.0
            var wsum = 0.0
            for (k in -r..r) {
                var j = i + k
                // Point reflection keeps the path's direction at the ends.
                val v = when {
                    j < 0 -> 2 * x[0] - x[minOf(n - 1, -j)]
                    j >= n -> 2 * x[n - 1] - x[maxOf(0, 2 * (n - 1) - j)]
                    else -> x[j]
                }
                s += kernel[k + r] * v
                wsum += kernel[k + r]
            }
            s / wsum
        }
    }
}
