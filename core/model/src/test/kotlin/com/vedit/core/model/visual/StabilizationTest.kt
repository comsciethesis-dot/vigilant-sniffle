package com.vedit.core.model.visual

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StabilizationTest {
    private fun roughness(p: DoubleArray) = (1 until p.size - 1).sumOf { val d = p[it + 1] - 2 * p[it] + p[it - 1]; d * d }

    @Test fun aShakyPanBecomesSmoothAndKeepsItsDirection() {
        val rnd = Random(3)
        val n = 240
        val w = 192
        val h = 108
        val pan = DoubleArray(n) { it * 0.6 }
        val path = DoubleArray(n) { pan[it] + rnd.nextDouble(-3.0, 3.0) }
        val motions = List(n) { k -> if (k == 0) MotionEstimator.Motion.NONE else MotionEstimator.Motion(path[k] - path[k - 1], 0.0, 0.0, 20) }
        val s = StabilizePath.build(List(n) { it * 33_333L }, motions, w, h, 50, 0.08)
        assertTrue(s.isValid)
        // What the viewer sees: the path minus the window's shift.
        val seen = DoubleArray(n) { path[it] - s.dx[it] / Stabilization.UNIT * w }
        println("roughness ${roughness(path)} -> ${roughness(seen)}")
        assertTrue(roughness(seen) < roughness(path) / 20)
        // The pan is kept: the seen path still moves ~0.6 px a frame in the middle.
        assertEquals(0.6 * 120, seen[180] - seen[60], 6.0)
    }

    @Test fun correctionsStayInsideTheMarginAndApplyAsCropTurnAndZoom() {
        val s = Stabilization(50, 0.1, listOf(0L, 33_333L), listOf(50_000, -3_000), listOf(0, 2_000), listOf(1_000, 0))
        val v0 = s.applyTo(ClipVisual.DEFAULT, 10_000L)
        // dx 0.5 is clamped to the 0.1 margin: the window sits against the right edge.
        assertEquals(CropRect(0.2, 0.1, 1.0, 0.9), v0.crop.let { CropRect(Math.round(it.left * 1e6) / 1e6, Math.round(it.top * 1e6) / 1e6, Math.round(it.right * 1e6) / 1e6, Math.round(it.bottom * 1e6) / 1e6) })
        assertEquals(1.0, v0.rotation, 1e-9)
        assertEquals(Stabilization.cover(1.0), v0.scale, 1e-9)
        val v1 = s.applyTo(ClipVisual.DEFAULT, 50_000L)
        assertEquals(0.1 - 0.03, v1.crop.left, 1e-9)
        assertEquals(0.12, v1.crop.top, 1e-9)
        assertEquals(1.0, v1.scale, 1e-9)
        assertEquals(0, s.indexAt(-5))
        assertEquals(1, s.indexAt(1_000_000))
    }
}

class StabilizeEditsTest {
    @Test fun setShowsInTheRenderedLookOnlyAndRemoveTakesItAway() {
        val clip = com.vedit.core.model.timeline.Clip(id = "v", mediaId = "m", kind = com.vedit.core.model.timeline.ClipKind.VIDEO, startUs = 1_000_000, endUs = 3_000_000, sourceInUs = 500_000, sourceDurationUs = 10_000_000)
        val t = com.vedit.core.model.timeline.Timeline(tracks = listOf(com.vedit.core.model.timeline.Track("t", com.vedit.core.model.timeline.TrackKind.VIDEO, "Video", listOf(clip))), nextId = 3)
        val s = Stabilization(50, 0.1, listOf(500_000L, 1_500_000L), listOf(0, 5_000), listOf(0, 0), listOf(0, 0))
        val r = com.vedit.core.model.timeline.StabilizeEdits.set(t, "v", s) as com.vedit.core.model.timeline.EditResult.Applied
        val c = r.timeline.clip("v")!!
        // Timeline 2.0 s shows source 1.5 s: the second sample, window moved right by 0.05.
        assertEquals(0.15, c.shownAt(2_000_000).crop.left, 1e-9)
        assertEquals(0.1, c.shownAt(1_200_000).crop.left, 1e-9)
        assertEquals(CropRect.FULL, c.visualAt(2_000_000).crop)
        val off = com.vedit.core.model.timeline.StabilizeEdits.remove(r.timeline, "v") as com.vedit.core.model.timeline.EditResult.Applied
        assertEquals(null, off.timeline.clip("v")!!.stabilization)
        assertTrue(com.vedit.core.model.timeline.StabilizeEdits.remove(t, "v") is com.vedit.core.model.timeline.EditResult.Rejected)
    }
}
