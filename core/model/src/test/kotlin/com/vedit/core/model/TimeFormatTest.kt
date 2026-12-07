package com.vedit.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** UI-05: CapCut-style time display. */
class TimeFormatTest {
    private val fm30 = FrameMath(FrameRate.FPS_30)
    private val ntsc = FrameMath(FrameRate.FPS_29_97)

    @Test fun minutesAndSecondsUnderAnHour() {
        assertEquals("00:00 / 22:39", TimeFormat.playheadAndTotal(0, 1_359_000_000, fm30, frames = false))
        assertEquals("03:23 / 03:23", TimeFormat.playheadAndTotal(203_000_000, 203_000_000, fm30, frames = false))
        assertEquals("00:06", TimeFormat.clock(6_999_999, 60_000_000, fm30))
        assertEquals("59:59", TimeFormat.clock(3_599_999_999, 3_599_999_999, fm30))
    }

    @Test fun hoursOnlyForTimelinesOfAnHourOrMore() {
        val hour = 3_600_000_000L
        assertEquals("0:00:06 / 1:02:03", TimeFormat.playheadAndTotal(6_000_000, hour + 123_000_000, fm30, frames = false))
        assertEquals("1:00:00", TimeFormat.clock(hour, hour, fm30))
    }

    @Test fun framesOnlyWhenSteppingOrZoomedIn() {
        assertEquals("00:06+12f", TimeFormat.clock(fm30.timeOf(6 * 30 + 12), 60_000_000, fm30, frames = true))
        assertEquals("00:00+00f", TimeFormat.clock(0, 60_000_000, fm30, frames = true))
        // 29.97 fps: frame 30 starts at 1.001 s, so it is frame 0 of second 1.
        assertEquals("00:01+00f", TimeFormat.clock(ntsc.timeOf(30), 60_000_000, ntsc, frames = true))
        assertEquals("00:00+29f", TimeFormat.clock(ntsc.timeOf(29), 60_000_000, ntsc, frames = true))
        assertTrue(TimeFormat.showFrames(stepping = true, dpPerSecond = 60.0, fm = fm30))
        assertFalse(TimeFormat.showFrames(stepping = false, dpPerSecond = 60.0, fm = fm30))
        assertTrue(TimeFormat.showFrames(stepping = false, dpPerSecond = 30.0 * 12, fm = fm30))
    }

    @Test fun thePlayheadNeverReadsMoreThanTheTotal() {
        for (total in listOf(1L, 999_999L, 1_000_000L, 22_633_333L, 3_599_999_999L)) {
            val end = TimeFormat.clock(total, total, fm30)
            for (t in listOf(0L, total / 3, total - 1, total)) {
                val shown = TimeFormat.clock(t, total, fm30)
                assertEquals(end.length, shown.length)
                assertTrue("$shown > $end", shown <= end)
            }
        }
    }
}
