package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/** AI-05, AI-06: cleaner cut-out edges from a coarse segmenter matte. */
class MatteRefinerTest {
    private val gw = 512
    private val gh = 288
    private val cw = 128
    private val ch = 72

    /** A disc subject (bright) on a darker background, its true alpha, at the guide size. */
    private fun inDisc(x: Double, y: Double, w: Int, h: Int) = hypot(x - w * 0.5, y - h * 0.55) < h * 0.35

    private fun truth() = FloatArray(gw * gh) { k -> if (inDisc(k % gw + 0.5, k / gw + 0.5, gw, gh)) 1f else 0f }
    private fun guide() = FloatArray(gw * gh) { k -> if (inDisc(k % gw + 0.5, k / gw + 0.5, gw, gh)) 0.8f else 0.3f }

    /** What a segmenter gives: the subject on its own coarse grid, cell by cell (stair-stepped once scaled up). */
    private fun coarse() = FloatArray(cw * ch) { k ->
        val x = (k % cw + 0.5) * gw / cw
        val y = (k / cw + 0.5) * gh / ch
        if (inDisc(x, y, gw, gh)) 0.95f else 0.05f
    }

    /** Mean error within 12 px of the true edge, where stairs and halos show. */
    private fun edgeError(a: FloatArray): Double {
        val t = truth()
        var sum = 0.0
        var n = 0
        for (k in t.indices) {
            val d = hypot(k % gw + 0.5 - gw * 0.5, k / gw + 0.5 - gh * 0.55) - gh * 0.35
            if (abs(d) < 12) { sum += abs(a[k] - t[k]); n++ }
        }
        return sum / n
    }

    @Test fun edgesFollowThePictureNotTheModelsGrid() {
        val plain = MatteRefiner.resample(coarse(), cw, ch, gw, gh)
        val refined = MatteRefiner(overTime = false).refine(coarse(), cw, ch, guide(), gw, gh)
        val before = edgeError(plain)
        val after = edgeError(refined)
        println("Edge error: scaled up ${"%.4f".format(before)}, refined ${"%.4f".format(after)}")
        assertTrue("refined $after should be well under plain $before", after < before * 0.5)
    }

    @Test fun solidAreasStayFullyInOrOut() {
        val refined = MatteRefiner(overTime = false).refine(coarse(), cw, ch, guide(), gw, gh)
        // The disc's centre and the far corners.
        assertEquals(1f, refined[(gh * 55 / 100) * gw + gw / 2], 0f)
        assertEquals(0f, refined[0], 0f)
        assertEquals(0f, refined[gw * gh - 1], 0f)
        val all = MatteRefiner(overTime = false).refine(FloatArray(cw * ch) { 1f }, cw, ch, guide(), gw, gh)
        assertTrue(all.all { it == 1f })
        val none = MatteRefiner(overTime = false).refine(FloatArray(cw * ch), cw, ch, guide(), gw, gh)
        assertTrue(none.all { it == 0f })
    }

    @Test fun faintHaloIsRemoved() {
        // The model half-believes a band around the subject: 0.15 to 0.2 alpha, where the old background showed.
        val c = coarse()
        for (k in c.indices) if (c[k] < 0.5f) c[k] = 0.18f
        val refined = MatteRefiner(overTime = false).refine(c, cw, ch, guide(), gw, gh)
        assertEquals(0f, refined[0], 0f)
        assertEquals(0f, refined[gw * 10 + 10], 0f)
    }

    @Test fun strayBackgroundSpecksAreDroppedAndPinholesFilled() {
        val w = 100
        val h = 60
        val a = FloatArray(w * h)
        for (y in 10 until 50) for (x in 30 until 70) a[y * w + x] = 1f // the subject: 1600 px
        for (y in 5..6) for (x in 5..6) a[y * w + x] = 0.9f // a 4 px speck of background taken for subject
        a[45 * w + 35] = 0.1f // a pinhole inside the subject
        for (y in 20 until 40) for (x in 40 until 60) if (x in 45..54 && y in 25..34) a[y * w + x] = 0f // a real 100 px gap
        val gapBefore = a[30 * w + 47]
        MatteCleanup.clean(a, w, h)
        assertEquals(0f, a[5 * w + 5], 0f)
        assertEquals(1f, a[45 * w + 35], 0f)
        assertEquals(gapBefore, a[30 * w + 47], 0f) // big holes (like the gap between an arm and the body) stay
        assertEquals(1f, a[15 * w + 35], 0f)
    }

    @Test fun aSecondSubjectOfRealSizeIsKept() {
        val w = 100
        val h = 60
        val a = FloatArray(w * h)
        for (y in 10 until 50) for (x in 10 until 40) a[y * w + x] = 1f
        for (y in 20 until 40) for (x in 60 until 80) a[y * w + x] = 1f // 400 px, 6.7% of the picture
        MatteCleanup.clean(a, w, h)
        assertEquals(1f, a[30 * w + 70], 0f)
    }

    @Test fun edgesStopShimmeringButMovementIsFollowedAtOnce() {
        // Small frame-to-frame wobble is halved...
        val wobble = MatteRefiner.blendOverTime(0.5f, 0.56f)
        assertEquals(0.53f, wobble, 0.001f)
        // ...but a real change (the subject moved away from this pixel) wins outright.
        assertEquals(0f, MatteRefiner.blendOverTime(1f, 0f), 0f)
        assertEquals(1f, MatteRefiner.blendOverTime(0f, 1f), 0f)

        // On whole frames: an edge column whose confidence wobbles each frame (0.42, 0.62, 0.42...) flickers less.
        val r = MatteRefiner(overTime = true)
        val plain = MatteRefiner(overTime = false)
        fun frame(odd: Int) = FloatArray(cw * ch) { k ->
            val x = k % cw
            if (x < cw / 2) 0.9f else if (x == cw / 2) (if (odd == 1) 0.62f else 0.42f) else 0.1f
        }
        val flat = FloatArray(gw * gh) { 0.5f }
        var smoothed: FloatArray? = null
        var raw: FloatArray? = null
        var smoothChange = 0.0
        var rawChange = 0.0
        for (f in 0 until 8) {
            val s = r.refine(frame(f % 2), cw, ch, flat, gw, gh)
            val p = plain.refine(frame(f % 2), cw, ch, flat, gw, gh)
            smoothed?.let { prev -> smoothChange += s.indices.sumOf { abs(s[it] - prev[it]).toDouble() } }
            raw?.let { prev -> rawChange += p.indices.sumOf { abs(p[it] - prev[it]).toDouble() } }
            smoothed = s
            raw = p
        }
        assertTrue("smoothed $smoothChange vs raw $rawChange", smoothChange < rawChange * 0.7)
    }

    @Test fun guidedFilterKeepsAFlatInputAndASharpGuidedEdge() {
        val w = 40
        val h = 20
        val gf = GuidedFilter()
        val flat = gf.apply(FloatArray(w * h) { (it % 7) / 7f }, FloatArray(w * h) { 0.4f }, w, h, 3, 1e-3f)
        assertTrue(flat.all { abs(it - 0.4f) < 1e-4f })
        // A blurry step in p and a sharp step in the guide at the same place: the output gets the sharp one.
        val i = FloatArray(w * h) { if (it % w < 20) 0.2f else 0.9f }
        val p = FloatArray(w * h) { ((it % w - 14) / 12f).coerceIn(0f, 1f) }
        val q = gf.apply(i, p, w, h, 4, 1e-4f)
        val row = 10 * w
        assertTrue(q[row + 17] < 0.3f && q[row + 22] > 0.7f)
    }

    @Test fun radiusCoversTheModelsGridStep() {
        assertEquals(6, MatteRefiner.radiusFor(1024, 576, 256, 144))
        assertEquals(5, MatteRefiner.radiusFor(1024, 576, 1024, 576))
        assertEquals(2, MatteRefiner.radiusFor(64, 64, 64, 64))
    }
}
