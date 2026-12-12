package com.vedit.core.model.ai

import kotlin.math.abs

/**
 * Hard cuts in a video (VID-13), from a small colour histogram of every frame ([histogram]: 32 luma and 8 + 8 chroma
 * bins of a sparse pixel grid). A frame starts a new scene when it differs from the one before by at least [MIN_JUMP]
 * and by [CONTRAST] times the usual change around it (so a moving camera or flicker does not count), and it is at
 * least [MIN_SCENE_US] after the previous cut. A single odd frame (a flash) whose neighbours match is not a cut.
 * Slow fades and dissolves are not found. Pure; keeps a few floats per frame.
 */
class SceneDetector {
    private val times = ArrayList<Long>()
    private val diffs = ArrayList<Float>()
    private val features = ArrayList<FloatArray>()

    /** Adds the frame shown from [ptsUs] with its [histogram] (from [histogram]). Frames must come in display order. */
    fun push(ptsUs: Long, histogram: FloatArray) {
        diffs += features.lastOrNull()?.let { distance(it, histogram) } ?: 0f
        times += ptsUs
        features += histogram
    }

    /** Where each new scene starts (the first frame's time), in order. */
    fun cuts(): List<Long> {
        val n = diffs.size
        val candidates = ArrayList<Int>()
        for (i in 1 until n) {
            val d = diffs[i]
            if (d < MIN_JUMP) continue
            val around = (maxOf(1, i - WINDOW)..minOf(n - 1, i + WINDOW)).filter { it != i && it != i + 1 }.map { diffs[it] }.sorted()
            val usual = if (around.isEmpty()) 0f else around[around.size / 2]
            if (d < CONTRAST * usual + 0.02f) continue
            // A flash: the frame after this one looks like the one before.
            if (i + 1 < n && distance(features[i - 1], features[i + 1]) < MIN_JUMP / 2) continue
            // ...and the frame after a flash, which looks like the one before the flash.
            if (i >= 2 && distance(features[i - 2], features[i]) < MIN_JUMP / 2) continue
            candidates += i
        }
        val kept = ArrayList<Int>()
        for (i in candidates) {
            val last = kept.lastOrNull()
            if (last != null && times[i] - times[last] < MIN_SCENE_US) {
                if (diffs[i] > diffs[last]) kept[kept.size - 1] = i
            } else kept += i
        }
        return kept.map { times[it] }
    }

    companion object {
        const val Y_BINS = 32
        const val C_BINS = 8
        const val SIZE = Y_BINS + 2 * C_BINS
        const val MIN_JUMP = 0.3f
        const val CONTRAST = 3f
        const val WINDOW = 15
        const val MIN_SCENE_US = 500_000L

        /** Half the L1 distance between two histograms, averaged over luma and chroma: 0 = same, 1 = nothing shared. */
        fun distance(a: FloatArray, b: FloatArray): Float {
            var y = 0f
            for (k in 0 until Y_BINS) y += abs(a[k] - b[k])
            var c = 0f
            for (k in Y_BINS until SIZE) c += abs(a[k] - b[k])
            return (y / 2f) * 0.6f + (c / 4f) * 0.4f
        }

        /**
         * The histogram of an 8-bit 4:2:0 picture read through [y], [u], [v] (pixel and chroma-sample coordinates),
         * sampling every [step]th pixel. Each part sums to 1.
         */
        fun histogram(width: Int, height: Int, step: Int, y: (Int, Int) -> Int, u: (Int, Int) -> Int, v: (Int, Int) -> Int): FloatArray {
            val h = FloatArray(SIZE)
            var ny = 0
            var nc = 0
            var r = 0
            while (r < height) {
                var x = 0
                while (x < width) {
                    h[(y(x, r) * Y_BINS) shr 8]++
                    ny++
                    if (r % 2 == 0 && x % 2 == 0) {
                        h[Y_BINS + ((u(x / 2, r / 2) * C_BINS) shr 8)]++
                        h[Y_BINS + C_BINS + ((v(x / 2, r / 2) * C_BINS) shr 8)]++
                        nc++
                    }
                    x += step
                }
                r += step
            }
            for (k in 0 until Y_BINS) h[k] /= maxOf(1, ny).toFloat()
            for (k in Y_BINS until SIZE) h[k] /= maxOf(1, nc).toFloat()
            return h
        }
    }
}
