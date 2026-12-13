package com.vedit.core.model.ai

/**
 * Cleaner cut-out edges for background removal on photos (AI-05) and videos (AI-06). A segmenter answers on a
 * small grid (the selfie model at 256 px), so its matte scaled up to the picture has stair-stepped edges, a soft halo
 * where the old background shows through, and stray specks of background it half believed were the subject. Per frame:
 *
 * 1. Over time (videos only): each value leans halfway on the previous frame's where the two nearly agree, so edges
 *    stop shimmering; where they differ a lot (real movement) the new frame wins at once, so nothing trails behind.
 * 2. Contrast: values under [LOW] become 0 and over [HIGH] become 1, which removes the faint halo.
 * 3. Specks: subject islands much smaller than the subject are dropped, and small enclosed background holes filled
 *    ([MatteCleanup]).
 * 4. Edges: the matte is scaled up to the work size and run through a [GuidedFilter] guided by the picture's own
 *    luma, so its edge follows the hair, shirt and hand outlines in the picture instead of the model's grid.
 *
 * Pure maths, no Android: the AI engine calls it with the segmenter's output and the picture's luma, and the result
 * is baked into the cut-out (a PNG or the packed-alpha video), so preview and export draw the same matte at no cost.
 */
class MatteRefiner(private val overTime: Boolean) {
    private val filter = GuidedFilter()
    private var previous: FloatArray? = null

    /**
     * The refined matte at the guide's size ([gw] × [gh], row-major, 0..1) from [coarse] ([cw] × [ch], 0..1) and the
     * picture's luma [guide] (0..1) at the work size. [coarse] is not changed.
     */
    fun refine(coarse: FloatArray, cw: Int, ch: Int, guide: FloatArray, gw: Int, gh: Int): FloatArray {
        require(cw > 0 && ch > 0 && coarse.size == cw * ch) { "The matte has ${coarse.size} values, not ${cw}×$ch" }
        require(gw > 0 && gh > 0 && guide.size == gw * gh) { "The guide has ${guide.size} values, not ${gw}×$gh" }
        val c = coarse.copyOf()
        if (overTime) {
            val prev = previous
            if (prev != null && prev.size == c.size) {
                for (k in c.indices) c[k] = blendOverTime(prev[k], c[k])
            }
            previous = c.copyOf()
        }
        for (k in c.indices) c[k] = contrast(c[k])
        MatteCleanup.clean(c, cw, ch)
        val p = if (cw == gw && ch == gh) c else resample(c, cw, ch, gw, gh)
        val q = filter.apply(guide, p, gw, gh, radiusFor(gw, gh, cw, ch), EPS)
        for (k in q.indices) q[k] = snap(q[k])
        return q
    }

    companion object {
        /** Under this, background. */
        const val LOW = 0.2f
        /** Over this, subject. */
        const val HIGH = 0.8f
        /** Guided filter regularisation, for luma in 0..1: edges with a luma step of about 0.05 or more are kept. */
        const val EPS = 2e-3f
        /** Below this difference between frames the matte leans on the previous frame. */
        const val STILL = 0.1f
        /** From this difference on the new frame wins outright. */
        const val MOVING = 0.35f
        /** The longest side the refinement works at; the cut-out scales the result up bilinearly beyond it. */
        const val WORK_SIDE = 1024

        /** Half the previous frame's value where the two agree, none of it where the matte really moved. */
        fun blendOverTime(prev: Float, now: Float): Float {
            val d = kotlin.math.abs(now - prev)
            val k = 0.5f * (1f - smoothstep(STILL, MOVING, d))
            return now + (prev - now) * k
        }

        fun contrast(a: Float): Float = smoothstep(LOW, HIGH, a)

        /** Clamped to 0..1, with the last few percent at each end snapped flat so the cut-out has no faint veil. */
        fun snap(q: Float): Float = ((q - 0.03f) / 0.94f).coerceIn(0f, 1f)

        /**
         * The guided filter's window: wide enough to cover a step of the coarse grid scaled up, and about 0.5% of the
         * longer side, at least 2 px.
         */
        fun radiusFor(gw: Int, gh: Int, cw: Int, ch: Int): Int {
            val step = maxOf(gw.toDouble() / cw, gh.toDouble() / ch)
            return maxOf(2, Math.ceil(step * 1.5).toInt(), Math.round(maxOf(gw, gh) / 200.0).toInt())
        }

        /** Bilinear resample of a row-major matte, pixel centres aligned (as [PackedAlphaMath.sample]). */
        fun resample(a: FloatArray, w: Int, h: Int, tw: Int, th: Int): FloatArray {
            val out = FloatArray(tw * th)
            for (y in 0 until th) {
                val fy = ((y + 0.5) * h / th - 0.5).coerceIn(0.0, (h - 1).toDouble())
                val y0 = fy.toInt()
                val y1 = minOf(y0 + 1, h - 1)
                val ay = (fy - y0).toFloat()
                for (x in 0 until tw) {
                    val fx = ((x + 0.5) * w / tw - 0.5).coerceIn(0.0, (w - 1).toDouble())
                    val x0 = fx.toInt()
                    val x1 = minOf(x0 + 1, w - 1)
                    val ax = (fx - x0).toFloat()
                    val top = a[y0 * w + x0] * (1 - ax) + a[y0 * w + x1] * ax
                    val bottom = a[y1 * w + x0] * (1 - ax) + a[y1 * w + x1] * ax
                    out[y * tw + x] = top * (1 - ay) + bottom * ay
                }
            }
            return out
        }

        private fun smoothstep(lo: Float, hi: Float, v: Float): Float {
            val t = ((v - lo) / (hi - lo)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}

/** Drops stray subject specks and fills pinholes in a matte (AI-05, AI-06), in place. */
object MatteCleanup {
    /** Subject islands under this share of the picture are dropped, unless it is the biggest one. */
    const val MIN_ISLAND = 0.0025
    /** Enclosed background holes under this share of the picture are filled. */
    const val MAX_HOLE = 0.001

    fun clean(a: FloatArray, w: Int, h: Int) {
        val n = w * h
        val label = IntArray(n) { -1 }
        val stack = IntArray(n)
        val sizes = ArrayList<Int>()
        val touchesEdge = ArrayList<Boolean>()
        val isSubject = ArrayList<Boolean>()
        for (start in 0 until n) {
            if (label[start] >= 0) continue
            val id = sizes.size
            val subject = a[start] >= 0.5f
            var top = 0
            stack[top++] = start
            label[start] = id
            var count = 0
            var edge = false
            while (top > 0) {
                val k = stack[--top]
                count++
                val x = k % w
                val y = k / w
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) edge = true
                if (x > 0) top = push(a, label, stack, top, k - 1, id, subject)
                if (x < w - 1) top = push(a, label, stack, top, k + 1, id, subject)
                if (y > 0) top = push(a, label, stack, top, k - w, id, subject)
                if (y < h - 1) top = push(a, label, stack, top, k + w, id, subject)
            }
            sizes += count
            touchesEdge += edge
            isSubject += subject
        }
        var biggest = -1
        for (id in sizes.indices) if (isSubject[id] && (biggest < 0 || sizes[id] > sizes[biggest])) biggest = id
        val minIsland = maxOf(4.0, n * MIN_ISLAND)
        val maxHole = n * MAX_HOLE
        val drop = BooleanArray(sizes.size) { id -> isSubject[id] && id != biggest && sizes[id] < minIsland }
        val fill = BooleanArray(sizes.size) { id -> !isSubject[id] && !touchesEdge[id] && sizes[id] < maxHole }
        for (k in 0 until n) {
            val id = label[k]
            if (drop[id]) a[k] = 0f else if (fill[id]) a[k] = 1f
        }
    }

    private fun push(a: FloatArray, label: IntArray, stack: IntArray, top: Int, k: Int, id: Int, subject: Boolean): Int {
        if (label[k] >= 0 || (a[k] >= 0.5f) != subject) return top
        label[k] = id
        stack[top] = k
        return top + 1
    }
}
