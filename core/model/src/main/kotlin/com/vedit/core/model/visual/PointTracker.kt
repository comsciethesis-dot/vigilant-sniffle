package com.vedit.core.model.visual

import kotlin.math.sqrt

/**
 * Follows one spot through a video (VID-18) on small luma pictures ([w]×[h], 0..255): the square of [box] pixels
 * around the start point is the template, each new frame is searched within [box] pixels of the last place by
 * normalised cross-correlation (coarse, then every pixel, then a sub-pixel peak), and the template slowly takes on
 * the spot's new look while the match is good. A match below [LOST] means the spot is lost (covered or gone). Pure.
 */
class PointTracker(private val w: Int, private val h: Int, startX: Double, startY: Double, private val box: Int) {
    data class Spot(val x: Double, val y: Double, val score: Double)

    private val half = box / 2
    private var x = startX
    private var y = startY
    private var template: DoubleArray? = null

    /** The spot in the next frame, or null once it is lost (later frames return null too). */
    fun push(luma: IntArray): Spot? {
        require(luma.size == w * h) { "pictures must be $w×$h" }
        val t = template
        if (t == null) {
            val cx = x.toInt().coerceIn(half, w - half - 1)
            val cy = y.toInt().coerceIn(half, h - half - 1)
            template = patch(luma, cx, cy) ?: return null
            return Spot(x, y, 1.0)
        }
        if (lost) return null
        val px = x.toInt()
        val py = y.toInt()
        val r = box
        var best = -2.0
        var bx = px
        var by = py
        // Coarse: every second pixel.
        var dy = -r
        while (dy <= r) {
            var dx = -r
            while (dx <= r) {
                val s = ncc(luma, t, px + dx, py + dy)
                if (s > best) { best = s; bx = px + dx; by = py + dy }
                dx += 2
            }
            dy += 2
        }
        // Fine: around the coarse peak.
        val cx0 = bx
        val cy0 = by
        for (fy in cy0 - 1..cy0 + 1) for (fx in cx0 - 1..cx0 + 1) {
            val s = ncc(luma, t, fx, fy)
            if (s > best) { best = s; bx = fx; by = fy }
        }
        if (best < LOST) { lost = true; return null }
        fun sub(m: Double, c: Double, p: Double): Double {
            val d = m - 2 * c + p
            return if (d < 0) (0.5 * (m - p) / d).coerceIn(-0.5, 0.5) else 0.0
        }
        val sx = bx + sub(ncc(luma, t, bx - 1, by), best, ncc(luma, t, bx + 1, by))
        val sy = by + sub(ncc(luma, t, bx, by - 1), best, ncc(luma, t, bx, by + 1))
        x = sx
        y = sy
        if (best > UPDATE_ABOVE) patch(luma, bx, by)?.let { p -> for (i in t.indices) t[i] = t[i] * (1 - LEARN) + p[i] * LEARN }
        return Spot(sx, sy, best)
    }

    private var lost = false

    private fun patch(luma: IntArray, cx: Int, cy: Int): DoubleArray? {
        if (cx - half < 0 || cy - half < 0 || cx + half >= w || cy + half >= h) return null
        return DoubleArray(box * box) { i -> luma[(cy - half + i / box) * w + cx - half + i % box].toDouble() }
    }

    /** Normalised cross-correlation of the template with the picture square centred at ([cx], [cy]); −1 off the picture. */
    private fun ncc(luma: IntArray, t: DoubleArray, cx: Int, cy: Int): Double {
        if (cx - half < 0 || cy - half < 0 || cx + half >= w || cy + half >= h) return -1.0
        val n = t.size
        var st = 0.0; var sp = 0.0; var stt = 0.0; var spp = 0.0; var stp = 0.0
        for (i in 0 until n) {
            val a = t[i]
            val b = luma[(cy - half + i / box) * w + cx - half + i % box].toDouble()
            st += a; sp += b; stt += a * a; spp += b * b; stp += a * b
        }
        val cov = stp - st * sp / n
        val vt = stt - st * st / n
        val vp = spp - sp * sp / n
        if (vt <= 1e-6 || vp <= 1e-6) return 0.0
        return cov / sqrt(vt * vp)
    }

    companion object {
        const val LOST = 0.5
        private const val UPDATE_ABOVE = 0.85
        private const val LEARN = 0.1
    }
}
