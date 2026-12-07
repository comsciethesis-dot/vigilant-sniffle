package com.vedit.engine.render.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fit and centre (contain) placement for landscape, portrait and rotated sources in 16:9, 9:16 and 1:1 canvases. */
class PlacementTest {
    private fun assertRect(p: Placement, left: Double, top: Double, width: Double, height: Double, rotation: Int) {
        val eps = 1e-6
        assertEquals("left", left, p.left, eps)
        assertEquals("top", top, p.top, eps)
        assertEquals("width", width, p.width, eps)
        assertEquals("height", height, p.height, eps)
        assertEquals("rotation", rotation, p.rotationDegrees)
    }

    @Test fun landscapeSource() {
        // 16:9 canvas: fills it exactly.
        val wide = Fit.place(1920, 1080, 0, 1920, 1080)
        assertRect(wide, 0.0, 0.0, 1920.0, 1080.0, 0)
        assertTrue(wide.coversCanvas(1920, 1080))
        // A 4K source in a 1080p canvas is scaled down to fill it.
        assertRect(Fit.place(3840, 2160, 0, 1920, 1080), 0.0, 0.0, 1920.0, 1080.0, 0)
        // 9:16 canvas: full width, letterboxed top and bottom.
        val tall = Fit.place(1920, 1080, 0, 1080, 1920)
        assertRect(tall, 0.0, (1920 - 607.5) / 2, 1080.0, 607.5, 0)
        assertFalse(tall.coversCanvas(1080, 1920))
        // 1:1 canvas: full width, letterboxed.
        assertRect(Fit.place(1920, 1080, 0, 1080, 1080), 0.0, (1080 - 607.5) / 2, 1080.0, 607.5, 0)
    }

    @Test fun portraitSource() {
        // The owner's portrait screen recording (1080×2364) in a 16:9 project: small, pillarboxed. Correct.
        val inWide = Fit.place(1080, 2364, 0, 1920, 1080)
        val w = 1080.0 * 1080 / 2364
        assertRect(inWide, (1920 - w) / 2, 0.0, w, 1080.0, 0)
        // 9:16 canvas: a 9:16 source fills it.
        assertRect(Fit.place(1080, 1920, 0, 1080, 1920), 0.0, 0.0, 1080.0, 1920.0, 0)
        // 1:1 canvas: full height, pillarboxed.
        assertRect(Fit.place(1080, 1920, 0, 1080, 1080), (1080 - 607.5) / 2, 0.0, 607.5, 1080.0, 0)
    }

    @Test fun rotatedSourcesAreShownUpright() {
        // A phone's portrait video is stored 1920×1080 with rotation 90: it displays as 1080×1920.
        assertRect(Fit.place(1920, 1080, 90, 1080, 1920), 0.0, 0.0, 1080.0, 1920.0, 90)
        assertRect(Fit.place(1920, 1080, 270, 1920, 1080), (1920 - 607.5) / 2, 0.0, 607.5, 1080.0, 270)
        assertRect(Fit.place(1920, 1080, 90, 1080, 1080), (1080 - 607.5) / 2, 0.0, 607.5, 1080.0, 90)
        // 180 keeps the shape.
        assertRect(Fit.place(1920, 1080, 180, 1920, 1080), 0.0, 0.0, 1920.0, 1080.0, 180)
    }

    @Test fun rotationIsNormalised() {
        assertEquals(0, Fit.normalizeRotation(360))
        assertEquals(270, Fit.normalizeRotation(-90))
        assertEquals(90, Fit.normalizeRotation(450))
        assertEquals(90, Fit.place(1920, 1080, -270, 1080, 1920).rotationDegrees)
    }
}
