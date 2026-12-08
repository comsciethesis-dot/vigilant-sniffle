package com.vedit.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameMathTest {
    private val tenHoursUs = 10L * 3600 * 1_000_000

    /** Acceptance criterion 3: frame → time → frame is exact for every frame of 10 hours. */
    @Test fun roundTripsEveryFrameOfTenHours() {
        val rates = listOf(FrameRate.FPS_24, FrameRate.FPS_25, FrameRate.FPS_30, FrameRate.FPS_29_97, FrameRate.FPS_60)
        for (rate in rates) {
            val fm = FrameMath(rate)
            val lastFrame = fm.frameOf(tenHoursUs)
            var previous = -1L
            var checked = 0L
            for (frame in 0..lastFrame) {
                val t = fm.timeOf(frame)
                assertEquals("${rate.label} fps frame $frame", frame, fm.frameOf(t))
                assertTrue("${rate.label} fps times must increase", t > previous)
                assertTrue(fm.isBoundary(t))
                // The last microsecond of a frame still belongs to it.
                if (frame > 0) assertEquals(frame - 1, fm.frameOf(t - 1))
                previous = t
                checked++
            }
            val expectedFrames = 10L * 3600 * rate.numerator / rate.denominator
            assertEquals("${rate.label} fps frame count over 10 h", expectedFrames + 1, checked)
        }
    }

    @Test fun knownBoundaries() {
        val ntsc = FrameMath(FrameRate.FPS_29_97)
        assertEquals(0L, ntsc.timeOf(0))
        assertEquals(33_366L, ntsc.timeOf(1))
        assertEquals(1_001_000L, ntsc.timeOf(30))
        assertEquals(3_603_600_000L, ntsc.timeOf(108_000)) // one hour of 29.97 is 3603.6 s
        val p25 = FrameMath(FrameRate.FPS_25)
        assertEquals(40_000L, p25.timeOf(1))
        assertEquals(25L, p25.frameOf(1_000_000))
        assertEquals(24L, p25.frameOf(999_999))
    }

    @Test fun nearestFrameAndSnap() {
        val fm = FrameMath(FrameRate.FPS_25) // 40 ms frames
        assertEquals(0L, fm.nearestFrame(19_999))
        assertEquals(0L, fm.nearestFrame(20_000)) // tie goes to the earlier frame
        assertEquals(1L, fm.nearestFrame(20_001))
        assertEquals(40_000L, fm.snap(55_000))
        assertEquals(80_000L, fm.snap(65_000))
        assertFalse(fm.isBoundary(55_000))
        assertEquals(0L, fm.nearestFrame(-5))
    }

    @Test fun spansBracketEveryPlacement() {
        for (rate in FrameRate.PRESETS) {
            val fm = FrameMath(rate)
            for (n in listOf(1L, 2L, 7L, 30L, 1001L, 12345L)) {
                for (start in 0L..200L) {
                    val span = fm.timeOf(start + n) - fm.timeOf(start)
                    assertTrue(span >= fm.minSpanUs(n) && span <= fm.maxSpanUs(n))
                }
                assertTrue(fm.maxSpanUs(n) - fm.minSpanUs(n) <= 1)
            }
        }
    }

    @Test fun framesWithinNeverExceedsTheLimit() {
        val fm = FrameMath(FrameRate.FPS_29_97)
        for (us in listOf(1L, 33_366L, 33_367L, 1_000_000L, 1_001_000L, 9_876_543L)) {
            val n = fm.framesWithin(us)
            assertTrue(fm.maxSpanUs(n) <= us)
            assertTrue(fm.maxSpanUs(n + 1) > us)
        }
        assertEquals(0L, fm.framesWithin(33_366))
        assertEquals(1L, fm.framesWithin(33_367))
    }

    @Test fun timecodes() {
        val fm = FrameMath(FrameRate.FPS_30)
        assertEquals("0:00:00:00", fm.timecode(0))
        assertEquals("0:00:01:15", fm.timecode(fm.timeOf(45)))
        assertEquals("1:01:01:29", fm.timecode(fm.timeOf((3661L * 30) + 29)))
        val ntsc = FrameMath(FrameRate.FPS_29_97)
        assertEquals("0:00:01:00", ntsc.timecode(ntsc.timeOf(30)))
        assertEquals("0:00:00:29", ntsc.timecode(ntsc.timeOf(29)))
    }

    @Test fun nearestFrameAtAnotherRateIsExact() {
        val f30 = FrameMath(FrameRate.FPS_30)
        val f60 = FrameMath(FrameRate.FPS_60)
        // 30 fps frames shown at 60 fps: the half-frame tie goes to the earlier frame, every time.
        assertEquals(listOf(0L, 0, 1, 1, 2, 2, 3, 3), (0L until 8).map { f30.nearestFrameTo(it, FrameRate.FPS_60) })
        assertEquals(listOf(0L, 2, 4, 6), (0L until 4).map { f60.nearestFrameTo(it, FrameRate.FPS_30) })
        // 23.976 ↔ 29.97 is exactly 4:5, like 24 ↔ 30.
        val ntsc = FrameMath(FrameRate.FPS_29_97)
        val film = FrameMath(FrameRate.FPS_23_976)
        for (n in 0L until 10_000L) {
            assertEquals(FrameMath(FrameRate.FPS_24).nearestFrameTo(n, FrameRate.FPS_30), film.nearestFrameTo(n, FrameRate.FPS_29_97))
            // Same rate: identity, even across equivalent fractions.
            assertEquals(n, ntsc.nearestFrameTo(n, FrameRate(60000, 2002)))
        }
        // Ten hours at 59.94 into 25 fps without overflow, within half a frame.
        val n = 10L * 3600 * 60
        val k = FrameMath(FrameRate.FPS_25).nearestFrameTo(n, FrameRate.FPS_59_94)
        assertEquals(n * 1001 * 25 / 60000.0, k.toDouble(), 0.5)
    }
}
