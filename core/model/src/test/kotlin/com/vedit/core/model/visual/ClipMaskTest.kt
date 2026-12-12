package com.vedit.core.model.visual

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** VID-12: shape masks, the formulas the compositor's shader uses. */
class ClipMaskTest {
    private val w = 1920.0
    private val h = 1080.0

    private fun cov(m: ClipMask, u: Double, v: Double) = MaskMath.coverage(m, u, v, w, h)

    @Test fun circleKeepsItsInsideAndDropsItsOutside() {
        val m = ClipMask(MaskShape.CIRCLE, width = 0.5, height = 0.5)
        assertEquals(1.0, cov(m, 0.5, 0.5), 1e-9)
        assertEquals(0.0, cov(m, 0.05, 0.05), 1e-9)
        // Radius 270 px (a quarter of the short side): 260 px right of centre is inside, 280 px outside.
        assertEquals(1.0, cov(m, 0.5 + 260 / w, 0.5), 1e-9)
        assertEquals(0.0, cov(m, 0.5 + 280 / w, 0.5), 1e-9)
        // Exactly on the edge: half.
        assertEquals(0.5, cov(m, 0.5 + 270 / w, 0.5), 1e-9)
    }

    @Test fun featherMakesASoftEdgeOfItsWidth() {
        val m = ClipMask(MaskShape.CIRCLE, width = 0.5, height = 0.5, feather = 0.1) // 108 px
        val inside = cov(m, 0.5 + (270 - 60) / w, 0.5)
        val mid = cov(m, 0.5 + 270 / w, 0.5)
        val outside = cov(m, 0.5 + (270 + 60) / w, 0.5)
        assertEquals(1.0, inside, 1e-9)
        assertEquals(0.5, mid, 1e-9)
        assertEquals(0.0, outside, 1e-9)
        val partway = cov(m, 0.5 + (270 + 27) / w, 0.5)
        assertTrue("$partway is between", partway > 0.05 && partway < 0.5)
    }

    @Test fun invertKeepsTheOutside() {
        val m = ClipMask(MaskShape.CIRCLE, width = 0.5, height = 0.5, invert = true)
        assertEquals(0.0, cov(m, 0.5, 0.5), 1e-9)
        assertEquals(1.0, cov(m, 0.05, 0.05), 1e-9)
    }

    @Test fun linearKeepsTheTopAndTurnsWithItsRotation() {
        val m = ClipMask(MaskShape.LINEAR)
        assertEquals(1.0, cov(m, 0.5, 0.2), 1e-9)
        assertEquals(0.0, cov(m, 0.5, 0.8), 1e-9)
        val turned = m.copy(rotation = 90.0)
        // Turned clockwise by 90°, the kept side faces right.
        assertEquals(1.0, cov(turned, 0.8, 0.5), 1e-9)
        assertEquals(0.0, cov(turned, 0.2, 0.5), 1e-9)
    }

    @Test fun mirrorIsABandAndMovesWithItsCentre() {
        val m = ClipMask(MaskShape.MIRROR, height = 0.4, y = 0.25) // band 432 px high, centred 270 px below the middle
        assertEquals(1.0, cov(m, 0.5, 0.75), 1e-9)
        assertEquals(0.0, cov(m, 0.5, 0.3), 1e-9)
        assertEquals(1.0, cov(m, 0.5, 0.75 + 200 / h), 1e-9)
        assertEquals(0.0, cov(m, 0.5, 0.75 + 230 / h), 1e-9)
    }

    @Test fun rectangleCornersAreRounded() {
        val m = ClipMask(MaskShape.RECTANGLE, width = 1.0, height = 0.5, roundness = 1.0) // 1080 × 540, corner radius 270
        assertEquals(1.0, cov(m, 0.5, 0.5), 1e-9)
        // Just inside the straight top edge, then just inside the bounding box corner: the round corner cuts it.
        assertEquals(1.0, cov(m, 0.5, 0.5 - 260 / h), 1e-9)
        assertEquals(0.0, cov(m, 0.5 + 535 / w, 0.5 - 265 / h), 1e-9)
        val square = m.copy(roundness = 0.0)
        assertEquals(1.0, cov(square, 0.5 + 535 / w, 0.5 - 265 / h), 1e-9)
    }

    @Test fun clampedKeepsValuesInRange() {
        val c = ClipMask(MaskShape.CIRCLE, x = 9.0, width = -1.0, height = Double.NaN, feather = 3.0, roundness = 7.0).clamped()
        assertEquals(ClipMask.MAX_OFFSET, c.x, 0.0)
        assertEquals(ClipMask.MIN_SIZE, c.width, 0.0)
        assertEquals(0.6, c.height, 0.0)
        assertEquals(ClipMask.MAX_FEATHER, c.feather, 0.0)
        assertEquals(1.0, c.roundness, 0.0)
        assertEquals(c, ClipVisual(mask = ClipMask(MaskShape.CIRCLE, x = 9.0, width = -1.0, height = Double.NaN, feather = 3.0, roundness = 7.0)).clamped().mask)
    }
}
