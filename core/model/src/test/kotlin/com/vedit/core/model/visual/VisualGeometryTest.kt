package com.vedit.core.model.visual

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Acceptance criterion 2: transform maths, fit and fill, hit-testing and snapping. */
class VisualGeometryTest {
    private val eps = 1e-6

    private fun assertPt(x: Double, y: Double, p: Pt) {
        assertEquals("x", x, p.x, 1e-6)
        assertEquals("y", y, p.y, 1e-6)
    }

    /** Upright picture sizes: landscape, portrait, and a portrait phone video stored sideways (rotation 90). */
    private val landscape = VisualGeometry.upright(1920, 1080, 0)
    private val portrait = VisualGeometry.upright(1080, 1920, 0)
    private val rotated = VisualGeometry.upright(1920, 1080, 90)

    /** Width and height rounded to a thousandth of a pixel. */
    private fun size(picture: Pair<Int, Int>, canvasW: Int, canvasH: Int, fit: FitMode): Pair<Double, Double> {
        val g = VisualGeometry.layer(picture.first, picture.second, canvasW, canvasH, ClipVisual(fit = fit))
        return r(g.width) to r(g.height)
    }

    private fun r(v: Double) = Math.round(v * 1000) / 1000.0

    @Test fun rotatedSourcesAreUprightFirst() {
        assertEquals(1080 to 1920, rotated)
        assertEquals(portrait, rotated)
    }

    @Test fun fitAndFillInSixteenNineCanvas() {
        assertEquals(1920.0 to 1080.0, size(landscape, 1920, 1080, FitMode.FIT))
        assertEquals(1920.0 to 1080.0, size(landscape, 1920, 1080, FitMode.FILL))
        assertEquals(607.5 to 1080.0, size(portrait, 1920, 1080, FitMode.FIT)) // pillar-boxed
        assertEquals(1920.0 to r(1920.0 * 1920 / 1080), size(rotated, 1920, 1080, FitMode.FILL)) // fills the width, top and bottom cut
    }

    @Test fun fitAndFillInNineSixteenCanvas() {
        assertEquals(1080.0 to 607.5, size(landscape, 1080, 1920, FitMode.FIT)) // letter-boxed
        assertEquals(r(1920.0 * 1920 / 1080) to 1920.0, size(landscape, 1080, 1920, FitMode.FILL))
        assertEquals(1080.0 to 1920.0, size(portrait, 1080, 1920, FitMode.FIT))
        assertEquals(1080.0 to 1920.0, size(rotated, 1080, 1920, FitMode.FILL))
    }

    @Test fun fitAndFillInSquareCanvas() {
        assertEquals(1080.0 to 607.5, size(landscape, 1080, 1080, FitMode.FIT))
        assertEquals(1920.0 to 1080.0, size(landscape, 1080, 1080, FitMode.FILL))
        assertEquals(607.5 to 1080.0, size(rotated, 1080, 1080, FitMode.FIT))
        assertEquals(1080.0 to 1920.0, size(rotated, 1080, 1080, FitMode.FILL))
    }

    @Test fun defaultIsFittedCentredAndMapsCornersToThePicture() {
        val g = VisualGeometry.layer(1920, 1080, 1920, 1080, ClipVisual())
        assertPt(0.0, 0.0, g.toCanvas(0.0, 0.0))
        assertPt(1920.0, 1080.0, g.toCanvas(1.0, 1.0))
        assertPt(0.0, 0.0, g.toPicture(0.0, 0.0))
        assertTrue(g.coversCanvas(1920, 1080))
    }

    @Test fun positionScaleRotationFlipAndCropCombined() {
        // A 1000×500 picture in a 1000×1000 canvas: crop the right half → 500×500, fits to 1000×1000,
        // scale 0.5 → 500×500, rotate 90° clockwise, centre moved to (750, 250), mirrored left to right.
        val v = ClipVisual(x = 0.25, y = -0.25, scale = 0.5, rotation = 90.0, flipH = true, crop = CropRect(0.5, 0.0, 1.0, 1.0))
        val g = VisualGeometry.layer(1000, 500, 1000, 1000, v)
        assertEquals(500.0, g.width, eps)
        assertEquals(500.0, g.height, eps)
        // Rotated 90° clockwise: the picture's top-left corner goes to the top-right of the box.
        assertPt(1000.0, 0.0, g.toCanvas(0.0, 0.0))
        assertPt(1000.0, 500.0, g.toCanvas(1.0, 0.0))
        assertPt(500.0, 500.0, g.toCanvas(1.0, 1.0))
        assertPt(500.0, 0.0, g.toCanvas(0.0, 1.0))
        // Flipped: the quad's left edge shows the crop's right edge (the picture's right border).
        assertPt(1.0, 0.0, g.toPicture(0.0, 0.0))
        assertPt(0.5, 1.0, g.toPicture(1.0, 1.0))
        // toQuad inverts toCanvas.
        val q = g.toQuad(g.toCanvas(0.3, 0.8))
        assertPt(0.3, 0.8, q)
        // A 90° rotation that still covers the canvas is detected; this one doesn't cover it.
        assertFalse(g.coversCanvas(1000, 1000))
    }

    @Test fun ndcAndPictureMatricesAgreeWithThePoints() {
        val v = ClipVisual(x = 0.1, y = 0.2, scale = 0.7, rotation = 33.0, flipV = true, crop = CropRect(0.1, 0.2, 0.8, 0.9))
        val g = VisualGeometry.layer(1280, 720, 1080, 1920, v)
        val ndc = g.ndcMatrix(1080, 1920)
        val pic = g.pictureMatrix()
        for ((u, w) in listOf(0.0 to 0.0, 1.0 to 0.0, 0.25 to 0.75, 1.0 to 1.0)) {
            val p = g.toCanvas(u, w)
            val nx = ndc[0] * u + ndc[4] * w + ndc[12]
            val ny = ndc[1] * u + ndc[5] * w + ndc[13]
            assertEquals(p.x / 1080 * 2 - 1, nx.toDouble(), 1e-5)
            assertEquals(1 - p.y / 1920 * 2, ny.toDouble(), 1e-5)
            val t = g.toPicture(u, w)
            assertEquals(t.x, (pic[0] * u + pic[4] * w + pic[12]).toDouble(), 1e-5)
            assertEquals(t.y, (pic[1] * u + pic[5] * w + pic[13]).toDouble(), 1e-5)
        }
    }

    @Test fun hitTestingFollowsRotationAndSlop() {
        val g = VisualGeometry.layer(1000, 1000, 1000, 1000, ClipVisual(scale = 0.5, rotation = 45.0))
        // A 500×500 square rotated 45° around (500, 500): its corners are 353.6 px from the centre.
        assertTrue(g.contains(Pt(500.0, 500.0)))
        assertTrue(g.contains(Pt(500.0, 160.0))) // towards a corner (straight up)
        assertFalse(g.contains(Pt(270.0, 270.0))) // inside the unrotated box, outside the rotated one
        assertTrue(g.contains(Pt(500.0, 140.0), slop = 20.0))
        assertFalse(g.contains(Pt(500.0, 140.0)))
    }

    @Test fun snappingToCentreEdgesAndRightAngles() {
        // Centre 8 px off the vertical centre line: snaps; 30 px off: doesn't.
        val near = Snapping2D.snap(ClipVisual(scale = 0.5, x = 8.0 / 1080), 1920, 1080, 1080, 1920, thresholdPx = 12.0)
        assertEquals(0.0, near.visual.x, eps)
        assertEquals(listOf(Guide(vertical = true, position = 540.0)), near.guides.filter { it.vertical })
        val far = Snapping2D.snap(ClipVisual(scale = 0.5, x = 30.0 / 1080), 1920, 1080, 1080, 1920, thresholdPx = 12.0)
        assertEquals(30.0 / 1080, far.visual.x, eps)
        assertTrue(far.guides.none { it.vertical })
        // Left edge 5 px from the canvas edge snaps onto it.
        val box = VisualGeometry.layer(1920, 1080, 1080, 1920, ClipVisual(scale = 0.5))
        val toEdge = (5.0 - box.bounds[0]) / 1080
        val edge = Snapping2D.snap(ClipVisual(scale = 0.5, x = toEdge), 1920, 1080, 1080, 1920, thresholdPx = 12.0)
        assertEquals(0.0, VisualGeometry.layer(1920, 1080, 1080, 1920, edge.visual).bounds[0], 1e-6)
        assertEquals(Guide(true, 0.0), edge.guides.single { it.vertical })
        // Rotation within 4° of a right angle snaps to it.
        assertEquals(90.0, Snapping2D.snap(ClipVisual(rotation = 87.0), 100, 100, 100, 100, 1.0).visual.rotation, eps)
        assertEquals(80.0, Snapping2D.snap(ClipVisual(rotation = 80.0), 100, 100, 100, 100, 1.0).visual.rotation, eps)
        // M3 Part C2: snapping catches the multiple of 90 nearest the unbounded angle, never 0.
        assertEquals(450.0, Snapping2D.snap(ClipVisual(rotation = 452.0), 100, 100, 100, 100, 1.0).visual.rotation, eps)
        assertEquals(720.0, Snapping2D.snap(ClipVisual(rotation = 718.5), 100, 100, 100, 100, 1.0).visual.rotation, eps)
        assertEquals(-450.0, Snapping2D.snap(ClipVisual(rotation = -447.5), 100, 100, 100, 100, 1.0).visual.rotation, eps)
        assertEquals("4° away doesn't snap", 454.0, Snapping2D.snap(ClipVisual(rotation = 454.0), 100, 100, 100, 100, 1.0).visual.rotation, eps)
    }

    @Test fun cropPresetsHaveTheirShapeInPixels() {
        for ((w, h) in listOf(9 to 16, 16 to 9, 1 to 1, 4 to 5)) {
            val c = VisualGeometry.presetCrop(1920, 1080, w, h)
            assertEquals("$w:$h", w.toDouble() / h, c.width * 1920 / (c.height * 1080), 1e-9)
            assertTrue(c.left >= 0 && c.right <= 1 && c.top >= 0 && c.bottom <= 1)
            assertEquals(0.5, (c.left + c.right) / 2, 1e-9)
        }
        assertEquals(CropRect.FULL, VisualGeometry.presetCrop(1920, 1080, null, null))
    }

    @Test fun valuesAreClamped() {
        val v = ClipVisual(scale = 100.0, opacity = 1.5, rotation = 270.0, crop = CropRect(0.9, 0.0, 0.91, 1.0)).clamped()
        assertEquals(ClipVisual.MAX_SCALE, v.scale, eps)
        assertEquals(1.0, v.opacity, eps)
        assertEquals("rotation is kept as given (M3 Part C2)", 270.0, v.rotation, eps)
        assertEquals(1080.0, ClipVisual(rotation = 1080.0).clamped().rotation, eps)
        assertEquals(-450.0, ClipVisual(rotation = -450.0).clamped().rotation, eps)
        assertEquals(0.0, ClipVisual(rotation = Double.NaN).clamped().rotation, eps)
        assertTrue(v.crop.width >= CropRect.MIN_SIZE - eps)
    }
}
