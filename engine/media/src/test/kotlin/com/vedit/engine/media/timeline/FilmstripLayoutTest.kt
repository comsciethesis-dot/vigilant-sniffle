package com.vedit.engine.media.timeline

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class FilmstripLayoutTest {

    @Test fun shortVideosGetOneTilePerSecond() {
        val l = FilmstripLayout.forSource(10_000_000, 1920, 1080)
        assertEquals(1_000_000L, l.intervalUs)
        assertEquals(10, l.count)
        assertEquals(64, l.tileHeight)
        assertEquals(113, l.tileWidth)
        assertEquals(1, l.rows)
        assertEquals(10 * 113, l.spriteWidth)
    }

    @Test fun longVideosAreCappedAtOneHundredTiles() {
        val l = FilmstripLayout.forSource(3_600_000_000, 1080, 1920) // one hour, portrait
        assertEquals(100, l.count)
        assertEquals(36_000_000L, l.intervalUs)
        assertEquals(36, l.tileWidth)
        assertEquals(10, l.rows)
        assertEquals(640, l.spriteHeight)
    }

    @Test fun oddDurationsCoverTheWholeSource() {
        for (d in listOf(1L, 999_999L, 1_000_001L, 7_777_777L, 100_000_001L, 123_456_789_012L)) {
            val l = FilmstripLayout.forSource(d, 0, 0)
            assertTrue(l.count in 1..FilmstripLayout.MAX_TILES)
            assertTrue("duration $d not covered by $l", l.intervalUs * l.count >= d)
            assertEquals(l.count - 1, l.tileAt(d - 1))
            assertEquals(0, l.tileAt(0))
            assertEquals(l.count - 1, l.tileAt(Long.MAX_VALUE / 2))
        }
    }

    @Test fun tilesArePackedRowByRow() {
        val l = FilmstripLayout(1_000_000, 25, 100, 64, columns = 10)
        assertEquals(3, l.rows)
        assertEquals(500 to 128, l.tileLeft(15) to l.tileTop(20))
        assertEquals(4, l.tileAt(4_999_999))
        assertEquals(5_000_000, l.sampleTimeUs(5))
    }

    @Test fun headerRoundTripAndDamagedFilesAreRejected() {
        val l = FilmstripLayout(2_000_000, 42, 90, 64)
        val jpeg = ByteArray(300) { it.toByte() }
        val bytes = FilmstripLayout.encode(l, jpeg)
        val (back, backJpeg) = FilmstripLayout.decode(bytes.inputStream())
        assertEquals(l, back)
        assertArrayEquals(jpeg, backJpeg)
        assertThrows(IOException::class.java) { FilmstripLayout.decode(bytes.copyOf(40).inputStream()) }
        assertThrows(IOException::class.java) { FilmstripLayout.decode(ByteArray(64).inputStream()) }
    }
}
