package com.vedit.core.model.ai

/**
 * The grey guided filter (He, Sun and Tang, "Guided Image Filtering", 2010): smooths a rough input [p] while keeping
 * the edges of a guide picture [i], so a matte cut on a coarse grid snaps to the subject's real outline. Every step is
 * a box mean, so the cost is linear in the pixel count whatever the radius. Buffers are kept between calls of the same
 * size, so a video job allocates them once.
 */
class GuidedFilter {
    private var size = 0
    private lateinit var meanI: FloatArray
    private lateinit var meanP: FloatArray
    private lateinit var corrIp: FloatArray
    private lateinit var corrIi: FloatArray
    private lateinit var prod: FloatArray
    private lateinit var tmp: FloatArray
    private lateinit var row: DoubleArray

    /**
     * Filters [p] (0..1, row-major [w] × [h]) guided by [i] (luma 0..1, same size) over square windows of [radius]
     * pixels, with regularisation [eps] (bigger is smoother). Returns a new array.
     */
    fun apply(i: FloatArray, p: FloatArray, w: Int, h: Int, radius: Int, eps: Float): FloatArray {
        require(w > 0 && h > 0 && i.size == w * h && p.size == w * h) { "Sizes differ: guide ${i.size}, input ${p.size}, ${w}×$h" }
        val n = w * h
        if (size != n || row.size != w) {
            size = n
            meanI = FloatArray(n); meanP = FloatArray(n); corrIp = FloatArray(n); corrIi = FloatArray(n); prod = FloatArray(n); tmp = FloatArray(n)
            row = DoubleArray(w)
        }
        val r = radius.coerceAtLeast(1)
        box(i, meanI, w, h, r)
        box(p, meanP, w, h, r)
        for (k in 0 until n) prod[k] = i[k] * p[k]
        box(prod, corrIp, w, h, r)
        for (k in 0 until n) prod[k] = i[k] * i[k]
        box(prod, corrIi, w, h, r)
        // a and b of each window, written over corrIp (a) and corrIi (b).
        for (k in 0 until n) {
            val mi = meanI[k]
            val a = (corrIp[k] - mi * meanP[k]) / (corrIi[k] - mi * mi + eps)
            corrIp[k] = a
            corrIi[k] = meanP[k] - a * mi
        }
        box(corrIp, meanI, w, h, r)
        box(corrIi, meanP, w, h, r)
        val q = FloatArray(n)
        for (k in 0 until n) q[k] = meanI[k] * i[k] + meanP[k]
        return q
    }

    /** Mean of [src] over the window of [r] around each pixel, clipped at the borders, into [dst] (via [tmp]). */
    private fun box(src: FloatArray, dst: FloatArray, w: Int, h: Int, r: Int) {
        val t = src
        // Rows: running sum over x - r .. x + r.
        for (y in 0 until h) {
            val o = y * w
            var sum = 0.0
            for (x in 0..minOf(r, w - 1)) sum += t[o + x]
            for (x in 0 until w) {
                val lo = maxOf(0, x - r)
                val hi = minOf(w - 1, x + r)
                tmp[o + x] = (sum / (hi - lo + 1)).toFloat()
                if (x + r + 1 < w) sum += t[o + x + r + 1]
                if (x - r >= 0) sum -= t[o + x - r]
            }
        }
        // Columns: one running sum per column, a row at a time.
        val col = row
        col.fill(0.0)
        for (y in 0..minOf(r, h - 1)) { val o = y * w; for (x in 0 until w) col[x] += tmp[o + x] }
        for (y in 0 until h) {
            val count = minOf(h - 1, y + r) - maxOf(0, y - r) + 1
            val o = y * w
            for (x in 0 until w) dst[o + x] = (col[x] / count).toFloat()
            if (y + r + 1 < h) { val a = (y + r + 1) * w; for (x in 0 until w) col[x] += tmp[a + x] }
            if (y - r >= 0) { val s = (y - r) * w; for (x in 0 until w) col[x] -= tmp[s + x] }
        }
    }
}
