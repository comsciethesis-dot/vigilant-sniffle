package com.vedit.core.model.visual

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Camera motion between two frames for stabilization (VID-16): small luma pictures ([w]×[h], 0..255, row by row)
 * are compared block by block (24 blocks, sum of absolute differences, searched at half size then refined at full
 * size), and a turn-and-shift is fitted to the block vectors by least squares with the worst ones dropped, so a
 * person walking through the picture does not move the camera. Pure.
 */
object MotionEstimator {
    /** Content moved by ([dx], [dy]) pixels and turned by [radians] (clockwise, about the centre) from the first frame to the second. */
    data class Motion(val dx: Double, val dy: Double, val radians: Double, val blocks: Int) {
        companion object { val NONE = Motion(0.0, 0.0, 0.0, 0) }
    }

    private const val BLOCK = 16
    private const val COLS = 6
    private const val ROWS = 4
    private const val COARSE_RADIUS = 8
    private const val FINE_RADIUS = 2
    private const val MIN_SPREAD = 6.0

    fun estimate(a: IntArray, b: IntArray, w: Int, h: Int): Motion {
        require(a.size == w * h && b.size == w * h) { "pictures must be $w×$h" }
        val ha = half(a, w, h)
        val hb = half(b, w, h)
        val hw = w / 2
        val hh = h / 2
        val vectors = ArrayList<DoubleArray>() // x, y (block centre, full size, from the picture centre), vx, vy
        val marginX = (w - COLS * BLOCK) / (COLS + 1)
        val marginY = (h - ROWS * BLOCK) / (ROWS + 1)
        if (marginX < 0 || marginY < 0) return Motion.NONE
        for (r in 0 until ROWS) for (c in 0 until COLS) {
            val x0 = marginX + c * (BLOCK + marginX)
            val y0 = marginY + r * (BLOCK + marginY)
            if (spread(a, w, x0, y0) < MIN_SPREAD) continue
            // Half size: an 8×8 block searched ±8 (±16 at full size).
            var best = Long.MAX_VALUE
            var bx = 0
            var by = 0
            for (vy in -COARSE_RADIUS..COARSE_RADIUS) for (vx in -COARSE_RADIUS..COARSE_RADIUS) {
                val s = sad(ha, hb, hw, hh, x0 / 2, y0 / 2, vx, vy, BLOCK / 2, best)
                if (s < best) { best = s; bx = vx; by = vy }
            }
            best = Long.MAX_VALUE
            var fx = 0
            var fy = 0
            val sads = HashMap<Long, Long>()
            for (vy in 2 * by - FINE_RADIUS..2 * by + FINE_RADIUS) for (vx in 2 * bx - FINE_RADIUS..2 * bx + FINE_RADIUS) {
                val s = sad(a, b, w, h, x0, y0, vx, vy, BLOCK, Long.MAX_VALUE)
                sads[key(vx, vy)] = s
                if (s < best) { best = s; fx = vx; fy = vy }
            }
            if (best == Long.MAX_VALUE) continue
            // Sub-pixel: a parabola through the neighbours on each axis.
            fun sub(m: Long?, p: Long?): Double {
                if (m == null || p == null || m == Long.MAX_VALUE || p == Long.MAX_VALUE) return 0.0
                val d = m - 2.0 * best + p
                return if (d > 0) ((m - p) / (2 * d)).coerceIn(-0.5, 0.5) else 0.0
            }
            val sx = fx + sub(sads[key(fx - 1, fy)], sads[key(fx + 1, fy)])
            val sy = fy + sub(sads[key(fx, fy - 1)], sads[key(fx, fy + 1)])
            vectors += doubleArrayOf(x0 + BLOCK / 2.0 - w / 2.0, y0 + BLOCK / 2.0 - h / 2.0, sx, sy)
        }
        if (vectors.size < 3) return Motion.NONE
        var fit = fit(vectors)
        // Drop the vectors that disagree most (moving subjects), then fit again.
        repeat(2) {
            val res = vectors.map { residual(fit, it) }
            val limit = maxOf(0.75, 2.5 * res.sorted()[res.size / 2])
            val kept = vectors.filterIndexed { i, _ -> res[i] <= limit }
            if (kept.size >= 3 && kept.size < vectors.size) { vectors.retainAll(kept.toSet()); fit = fit(vectors) }
        }
        return Motion(fit[2], fit[3], atan2(fit[1], fit[0]), vectors.size)
    }

    private fun key(x: Int, y: Int) = (x.toLong() shl 32) xor (y.toLong() and 0xFFFFFFFFL)

    /** a, b, tx, ty of x' = a x − b y + tx, y' = b x + a y + ty, fitted to the block vectors (p → p + v). */
    private fun fit(v: List<DoubleArray>): DoubleArray {
        // Unknowns a, b, tx, ty; normal equations of the similarity fit.
        var sxx = 0.0; var sx = 0.0; var sy = 0.0; var n = 0.0
        var r1 = 0.0; var r2 = 0.0; var r3 = 0.0; var r4 = 0.0
        for (p in v) {
            val x = p[0]; val y = p[1]
            val u = x + p[2]; val w = y + p[3]
            sxx += x * x + y * y; sx += x; sy += y; n += 1
            r1 += x * u + y * w; r2 += x * w - y * u; r3 += u; r4 += w
        }
        // Solve [[sxx,0,sx,sy],[0,sxx,-sy,sx],[sx,-sy,n,0],[sy,sx,0,n]] · [a,b,tx,ty] = [r1,r2,r3,r4].
        val m = arrayOf(
            doubleArrayOf(sxx, 0.0, sx, sy, r1), doubleArrayOf(0.0, sxx, -sy, sx, r2),
            doubleArrayOf(sx, -sy, n, 0.0, r3), doubleArrayOf(sy, sx, 0.0, n, r4),
        )
        for (col in 0 until 4) {
            val piv = (col until 4).maxByOrNull { abs(m[it][col]) }!!
            val t = m[col]; m[col] = m[piv]; m[piv] = t
            if (abs(m[col][col]) < 1e-12) return doubleArrayOf(1.0, 0.0, 0.0, 0.0)
            for (r in 0 until 4) if (r != col) {
                val f = m[r][col] / m[col][col]
                for (k in col..4) m[r][k] -= f * m[col][k]
            }
        }
        val a = m[0][4] / m[0][0]; val bb = m[1][4] / m[1][1]
        val s = sqrt(a * a + bb * bb)
        return doubleArrayOf(a / s, bb / s, m[2][4] / m[2][2], m[3][4] / m[3][3])
    }

    private fun residual(f: DoubleArray, p: DoubleArray): Double {
        val x = p[0]; val y = p[1]
        val ex = f[0] * x - f[1] * y + f[2] - (x + p[2])
        val ey = f[1] * x + f[0] * y + f[3] - (y + p[3])
        return sqrt(ex * ex + ey * ey)
    }

    private fun spread(a: IntArray, w: Int, x0: Int, y0: Int): Double {
        var s = 0.0; var s2 = 0.0
        for (y in y0 until y0 + BLOCK) for (x in x0 until x0 + BLOCK) { val v = a[y * w + x].toDouble(); s += v; s2 += v * v }
        val n = (BLOCK * BLOCK).toDouble()
        return sqrt(maxOf(0.0, s2 / n - (s / n) * (s / n)))
    }

    private fun sad(a: IntArray, b: IntArray, w: Int, h: Int, x0: Int, y0: Int, vx: Int, vy: Int, size: Int, stopAbove: Long): Long {
        if (x0 + vx < 0 || y0 + vy < 0 || x0 + vx + size > w || y0 + vy + size > h) return Long.MAX_VALUE
        var s = 0L
        for (y in 0 until size) {
            val ra = (y0 + y) * w + x0
            val rb = (y0 + y + vy) * w + x0 + vx
            for (x in 0 until size) s += abs(a[ra + x] - b[rb + x])
            if (s >= stopAbove) return s
        }
        return s
    }

    private fun half(a: IntArray, w: Int, h: Int): IntArray {
        val hw = w / 2
        val hh = h / 2
        return IntArray(hw * hh) { i ->
            val x = (i % hw) * 2
            val y = (i / hw) * 2
            (a[y * w + x] + a[y * w + x + 1] + a[(y + 1) * w + x] + a[(y + 1) * w + x + 1]) / 4
        }
    }
}
