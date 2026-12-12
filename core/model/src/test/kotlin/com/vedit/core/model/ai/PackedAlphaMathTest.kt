package com.vedit.core.model.ai

import com.vedit.core.model.PackedAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** AI-06: how a video cut-out packs its picture and alpha, and the turns between stored and shown frames. */
class PackedAlphaMathTest {
    @Test fun alphaGoesAlongTheShorterSide() {
        assertEquals(PackedAlpha.BELOW, PackedAlphaMath.layoutFor(1920, 1080))
        assertEquals(PackedAlpha.RIGHT, PackedAlphaMath.layoutFor(1080, 1920))
        val s = PackedAlphaMath.chooseSize(1920, 1080) { _, _ -> true }!!
        assertEquals(1920 to 2160, s.codedWidth to s.codedHeight)
        assertEquals(1920 to 1080, s.pictureWidth to s.pictureHeight)
    }

    @Test fun shrinksUntilTheEncoderTakesIt() {
        // An encoder that takes at most 4096 × 2304 coded pixels: a 4K landscape picture must shrink to fit 2 × height.
        val s = PackedAlphaMath.chooseSize(3840, 2160) { w, h -> w <= 4096 && h <= 2304 }!!
        assertEquals(PackedAlpha.BELOW, s.layout)
        assertEquals(1920, s.pictureWidth)
        assertEquals(1080, s.pictureHeight)
        assertNull(PackedAlphaMath.chooseSize(1280, 720) { _, _ -> false })
    }

    @Test fun turnsRoundTrip() {
        for (r in listOf(0, 90, 180, 270, -90, 450)) {
            val (cx, cy) = PackedAlphaMath.uprightToCoded(0.2, 0.7, r)
            val (ux, uy) = PackedAlphaMath.codedToUpright(cx, cy, r)
            assertEquals(0.2, ux, 1e-12)
            assertEquals(0.7, uy, 1e-12)
        }
        // Turned 90° clockwise, the stored frame's top-left corner shows at the top right.
        assertEquals(1.0 to 0.0, PackedAlphaMath.codedToUpright(0.0, 0.0, 90))
        assertEquals(1080 to 1920, PackedAlphaMath.uprightSize(1920, 1080, 90))
    }

    @Test fun pictureRectFollowsTheTurn() {
        assertEquals(listOf(0.0, 0.0, 1.0, 0.5), PackedAlphaMath.uprightPictureRect(PackedAlpha.BELOW, 0).toList())
        // Stored landscape with the alpha below, shown turned 90° clockwise: the picture is the right half.
        assertEquals(listOf(0.5, 0.0, 1.0, 1.0), PackedAlphaMath.uprightPictureRect(PackedAlpha.BELOW, 90).toList())
        assertEquals(listOf(0.5, 0.0, 1.0, 1.0), PackedAlphaMath.uprightPictureRect(PackedAlpha.RIGHT, 180).toList())
    }

    @Test fun analysisSizeKeepsTheShape() {
        assertEquals(288 to 512, PackedAlphaMath.analysisSize(1080, 1920))
        assertEquals(320 to 240, PackedAlphaMath.analysisSize(320, 240))
    }

    @Test fun sampleIsBilinearAndLumaIsLimitedRange() {
        val a = floatArrayOf(0f, 1f, 0f, 1f) // 2 × 2: left column 0, right 1
        assertEquals(0f, PackedAlphaMath.sample(a, 2, 2, 0.25, 0.5), 1e-6f)
        assertEquals(1f, PackedAlphaMath.sample(a, 2, 2, 0.75, 0.5), 1e-6f)
        assertEquals(0.5f, PackedAlphaMath.sample(a, 2, 2, 0.5, 0.5), 1e-6f)
        assertEquals(16, PackedAlphaMath.lumaOf(0f))
        assertEquals(235, PackedAlphaMath.lumaOf(1f))
        assertEquals(235, PackedAlphaMath.lumaOf(3f))
    }
}
