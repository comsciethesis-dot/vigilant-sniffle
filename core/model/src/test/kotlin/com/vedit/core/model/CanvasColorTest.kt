package com.vedit.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasColorTest {
    @Test fun hexParsesLongShortAndAnyCase() {
        assertEquals(CanvasColor.rgb(255, 85, 0), CanvasColor.parseHex("#FF5500"))
        assertEquals(CanvasColor.rgb(255, 85, 0), CanvasColor.parseHex(" ff5500 "))
        assertEquals(CanvasColor.rgb(255, 85, 0), CanvasColor.parseHex("#f50"))
        assertNull(CanvasColor.parseHex("#FF550"))
        assertNull(CanvasColor.parseHex("#GG0000"))
        assertNull(CanvasColor.parseHex(""))
        assertNull(CanvasColor.parseHex("#FF000000"))
    }

    @Test fun hexAndChannelsRoundTrip() {
        val c = CanvasColor.rgb(18, 52, 86)
        assertEquals("#123456", CanvasColor.toHex(c))
        assertEquals(c, CanvasColor.parseHex(CanvasColor.toHex(c)))
        assertEquals(18, CanvasColor.red(c)); assertEquals(52, CanvasColor.green(c)); assertEquals(86, CanvasColor.blue(c))
        assertEquals(CanvasColor.rgb(255, 0, 0), CanvasColor.rgb(300, -5, 0))
    }

    @Test fun canvasIsAlwaysOpaqueAndOldDefaultIsBlack() {
        assertEquals(CanvasColor.BLACK, ProjectSettings.DEFAULT.backgroundColor)
        val s = ProjectSettings.of(AspectRatio.PORTRAIT_9_16, 1080, FrameRate.FPS_30, backgroundColor = 0x00336699)
        assertEquals(0xFF336699.toInt(), s.backgroundColor)
        assertEquals(Resolution(1080, 1920), s.resolution)
        assertEquals(s.backgroundColor, s.withAspect(AspectRatio.SQUARE_1_1).backgroundColor)
    }

    @Test fun swatchLibraryIsLargeOpaqueAndDistinct() {
        val all = CanvasColor.SWATCHES
        assertTrue(all.size >= 30)
        assertTrue(all.all { (it.argb ushr 24) == 0xFF })
        assertEquals(all.size, all.map { it.argb }.toSet().size)
        assertEquals(all.size, all.map { it.name }.toSet().size)
    }
}
