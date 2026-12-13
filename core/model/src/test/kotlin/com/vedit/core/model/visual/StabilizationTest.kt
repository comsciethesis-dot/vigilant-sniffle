package com.vedit.core.model.visual

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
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

    @Test fun correctionsStayInsideTheMarginAndApplyAsCropAndPictureTurn() {
        val s = Stabilization(50, 0.1, listOf(0L, 33_333L), listOf(50_000, -3_000), listOf(0, 2_000), listOf(1_000, 0))
        val v0 = s.applyTo(ClipVisual.DEFAULT, 10_000L, 16.0 / 9)
        // dx 0.5 is clamped to the margin, then held back a little more so the 1° turned window stays in the picture.
        assertTrue(v0.crop.right <= 1.0 && v0.crop.left > 0.15)
        assertEquals(0.8, v0.crop.width, 1e-9)
        // The box never tilts or grows: the turn is the picture's, inside the box.
        assertEquals(0.0, v0.rotation, 1e-9)
        assertEquals(1.0, v0.scale, 1e-9)
        assertEquals(1.0, v0.pictureTurn, 1e-9)
        val v1 = s.applyTo(ClipVisual.DEFAULT, 50_000L, 16.0 / 9)
        assertEquals(0.1 - 0.03, v1.crop.left, 1e-9)
        assertEquals(0.12, v1.crop.top, 1e-9)
        assertEquals(0.0, v1.pictureTurn, 1e-9)
        assertEquals(0, s.indexAt(-5))
        assertEquals(1, s.indexAt(1_000_000))
    }

    /**
     * The bug from the phone (2026-12-13): a shaky clip that did not fill the canvas showed its picture tilting and
     * spilling past its box, with black corners. Now, for every shift and turn the path can hold, every point of the
     * box shows a point inside the picture (no edge shows), and the box itself is the unstabilized one.
     */
    @Test fun noCombinationOfShiftAndTurnShowsAnEdgeOrMovesTheBox() {
        val shifts = listOf(-50_000, -20_000, -8_000, 0, 8_000, 20_000, 50_000)
        val turns = listOf(-5_000, -2_500, -700, 0, 700, 2_500, 5_000)
        for ((pw, ph) in listOf(1080 to 1920, 1920 to 1080, 1000 to 1000, 640 to 360)) {
            for (margin in listOf(Stabilization.MIN_MARGIN, 0.05, 0.08, 0.12, Stabilization.MAX_MARGIN)) {
                for (crop in listOf(CropRect.FULL, CropRect(0.1, 0.2, 0.7, 0.9))) {
                    val look = ClipVisual(crop = crop, scale = 0.6, x = 0.1, flipH = true)
                    val plain = VisualGeometry.layer(pw, ph, 1080, 1080, look)
                    for (dx in shifts) for (dy in shifts) for (a in turns) {
                        val s = Stabilization(50, margin, listOf(0L), listOf(dx), listOf(dy), listOf(a))
                        val v = s.applyTo(look, 0L, pw.toDouble() / ph)
                        val g = VisualGeometry.layer(pw, ph, 1080, 1080, v)
                        val what = "picture ${pw}x$ph margin $margin crop $crop dx $dx dy $dy turn $a"
                        g.corners.zip(plain.corners).forEach { (p, q) -> assertTrue("$what: box moved", abs(p.x - q.x) < 1e-6 && abs(p.y - q.y) < 1e-6) }
                        for (u in 0..10) for (w in 0..10) {
                            val p = g.toPicture(u / 10.0, w / 10.0)
                            assertTrue("$what: ($u, $w) shows $p, outside the crop", p.x >= crop.left - 1e-9 && p.x <= crop.right + 1e-9 && p.y >= crop.top - 1e-9 && p.y <= crop.bottom + 1e-9)
                            val back = g.quadOfPicture(p)
                            assertTrue("$what: inverse", abs(back.x - u / 10.0) < 1e-9 && abs(back.y - w / 10.0) < 1e-9)
                        }
                    }
                }
            }
        }
    }

    @Test fun aSmallTurnStillZoomsOnlyByTheMargin() {
        // 0.5° on a 16:9 picture with an 8% margin fits without extra zoom.
        val s = Stabilization(50, 0.08, listOf(0L), listOf(0), listOf(0), listOf(500))
        val v = s.applyTo(ClipVisual.DEFAULT, 0L, 16.0 / 9)
        assertEquals(0.84, v.crop.width, 1e-9)
        assertEquals(0.84, v.crop.height, 1e-9)
    }

    @Test fun theTurnShowsThePictureTurnedClockwise() {
        // A point right of the window's centre is shown below the box's centre line when the picture turns clockwise.
        val s = Stabilization(50, 0.2, listOf(0L), listOf(0), listOf(0), listOf(5_000))
        val g = VisualGeometry.layer(1000, 1000, 1000, 1000, s.applyTo(ClipVisual.DEFAULT, 0L, 1.0))
        val q = g.quadOfPicture(Pt(0.7, 0.5))
        assertTrue("shown at $q", q.y > 0.5 && q.x > 0.5)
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
        assertEquals(0.15, c.shownAt(2_000_000, 16.0 / 9).crop.left, 1e-9)
        assertEquals(0.1, c.shownAt(1_200_000, 16.0 / 9).crop.left, 1e-9)
        assertEquals(CropRect.FULL, c.visualAt(2_000_000).crop)
        val off = com.vedit.core.model.timeline.StabilizeEdits.remove(r.timeline, "v") as com.vedit.core.model.timeline.EditResult.Applied
        assertEquals(null, off.timeline.clip("v")!!.stabilization)
        assertTrue(com.vedit.core.model.timeline.StabilizeEdits.remove(t, "v") is com.vedit.core.model.timeline.EditResult.Rejected)
    }
}
