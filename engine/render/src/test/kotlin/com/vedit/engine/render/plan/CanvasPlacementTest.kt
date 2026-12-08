package com.vedit.engine.render.plan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The preview resize fix (PRV-01): wherever the divider, a rotation or full screen leaves the preview
 * area, the canvas is centred and as large as the area allows.
 */
class CanvasPlacementTest {
    private fun check(areaW: Int, areaH: Int, canvasW: Int, canvasH: Int) {
        val r = CanvasPlacement.fit(areaW, areaH, canvasW, canvasH)
        // Inside the area.
        assertTrue("$r in ${areaW}x$areaH", r.left >= 0 && r.top >= 0 && r.right <= areaW && r.bottom <= areaH)
        // As large as possible: one side fills the area.
        assertTrue("$r fills ${areaW}x$areaH", r.width == areaW || r.height == areaH)
        // Centred: equal margins, to the pixel.
        assertTrue("$r centred in ${areaW}x$areaH", kotlin.math.abs(r.left - (areaW - r.right)) <= 1 && kotlin.math.abs(r.top - (areaH - r.bottom)) <= 1)
        // The canvas's shape, to within rounding of one pixel.
        val expectedH = r.width.toDouble() * canvasH / canvasW
        val expectedW = r.height.toDouble() * canvasW / canvasH
        assertTrue("$r keeps ${canvasW}:$canvasH", kotlin.math.abs(r.height - expectedH) <= 1.0 || kotlin.math.abs(r.width - expectedW) <= 1.0)
    }

    @Test fun portraitCanvasFillsTheHeightOfTheDefaultPreview() {
        // GT 50 Pro: 1208 px wide; the default preview is about half of 2644 px.
        val r = CanvasPlacement.fit(1208, 1322, 1080, 1920)
        assertEquals(1322, r.height)
        assertEquals(744, r.width)
        assertEquals((1208 - 744) / 2, r.left)
        assertEquals(0, r.top)
    }

    @Test fun landscapeCanvasFillsTheWidth() {
        val r = CanvasPlacement.fit(1208, 1322, 1920, 1080)
        assertEquals(PixelRect(0, (1322 - 680) / 2, 1208, 680), r)
    }

    @Test fun everySizeTheDividerProducesKeepsTheCanvasCentredAndLargest() {
        val canvases = listOf(1920 to 1080, 1080 to 1920, 1080 to 1080, 1080 to 1350, 1440 to 1080, 2520 to 1080)
        // Divider drags from 25% to 80% of the space, in single-pixel steps around odd sizes, plus
        // full screen in both orientations.
        val heights = (300..2100 step 37) + listOf(661, 662, 663, 1321, 1322, 1323)
        for ((cw, ch) in canvases) {
            for (h in heights) check(1208, h, cw, ch)
            check(1208, 2644, cw, ch)
            check(2644, 1208, cw, ch)
        }
    }

    @Test fun anEmptyAreaDrawsNothing() {
        assertEquals(PixelRect(0, 0, 0, 0), CanvasPlacement.fit(0, 500, 1920, 1080))
    }
}
