package com.vedit.core.model.visual

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** VID-08 blend formulas and VID-19 black-bar detection (acceptance criteria 5 and 6, CPU side). */
class BlendAndAutoCropTest {
    /** Reference values worked out by hand from the W3C Compositing and Blending definitions. */
    @Test fun blendFormulasMatchTheReferenceForSamplePairs() {
        val cb = 0.25
        val cs = 0.8
        assertEquals(0.8, BlendMath.channel(BlendMode.NORMAL, cb, cs), 1e-12)
        assertEquals(0.2, BlendMath.channel(BlendMode.MULTIPLY, cb, cs), 1e-12)
        assertEquals(0.85, BlendMath.channel(BlendMode.SCREEN, cb, cs), 1e-12)
        assertEquals(0.4, BlendMath.channel(BlendMode.OVERLAY, cb, cs), 1e-12) // cb ≤ 0.5: 2·cb·cs
        assertEquals(0.76, BlendMath.channel(BlendMode.OVERLAY, 0.7, 0.6), 1e-12) // 1 − 2(0.3)(0.4)
        assertEquals(0.8, BlendMath.channel(BlendMode.LIGHTEN, cb, cs), 1e-12)
        assertEquals(0.25, BlendMath.channel(BlendMode.DARKEN, cb, cs), 1e-12)
        // With 60% opacity: (1 − 0.6)·cb + 0.6·B.
        assertEquals(0.4 * 0.25 + 0.6 * 0.2, BlendMath.composite(BlendMode.MULTIPLY, cb, cs, 0.6), 1e-12)
        // 8-bit values.
        assertEquals(0xC0C0C0, BlendMath.composite(BlendMode.SCREEN, 0x808080, 0x808080, 1.0)) // 2·(128/255) − (128/255)² → 191.75 → 192
        assertEquals(0x000000, BlendMath.composite(BlendMode.MULTIPLY, 0x000000, 0xFFFFFF, 1.0))
        assertEquals(0x406080, BlendMath.composite(BlendMode.NORMAL, 0xFF0000, 0x406080, 1.0))
    }

    private fun frame(w: Int, h: Int, top: Int, bottom: Int, left: Int, right: Int, seed: Int): LumaFrame {
        val r = java.util.Random(seed.toLong())
        val luma = ByteArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val inBar = y < top || y >= h - bottom || x < left || x >= w - right
            (if (inBar) r.nextInt(12) else 60 + r.nextInt(180)).toByte()
        }
        return LumaFrame(w, h, luma)
    }

    @Test fun detectsLetterboxBarsOnGeneratedFrames() {
        // A 16:9 game in a 9:16 recording: 640×1136 with 388-pixel bars above and below (1136 − 360 = 776).
        val frames = (0 until 5).map { frame(640, 1136, 388, 388, 0, 0, it) }
        val crop = AutoCrop.detect(frames)!!
        assertEquals(0.0, crop.left, 1e-9)
        assertEquals(1.0, crop.right, 1e-9)
        assertEquals(388.0 / 1136, crop.top, 1e-9)
        assertEquals(748.0 / 1136, crop.bottom, 1e-9)
    }

    @Test fun detectsPillarboxAndUnevenBars() {
        val frames = (0 until 4).map { frame(1280, 720, 10, 30, 160, 100, it) }
        val crop = AutoCrop.detect(frames)!!
        assertEquals(160.0 / 1280, crop.left, 1e-9)
        assertEquals(1180.0 / 1280, crop.right, 1e-9)
        assertEquals(10.0 / 720, crop.top, 1e-9)
        assertEquals(690.0 / 720, crop.bottom, 1e-9)
    }

    @Test fun noBarsADarkSceneOrAFlickerGiveNoCrop() {
        assertNull(AutoCrop.detect((0 until 3).map { frame(320, 240, 0, 0, 0, 0, it) }))
        // A bar on one frame only (a dark scene start) is not a bar.
        assertNull(AutoCrop.detect(listOf(frame(320, 240, 40, 40, 0, 0, 1), frame(320, 240, 0, 0, 0, 0, 2))))
        // All black: nothing to keep, no crop.
        assertNull(AutoCrop.detect(listOf(LumaFrame(64, 64, ByteArray(64 * 64)))))
    }
}
