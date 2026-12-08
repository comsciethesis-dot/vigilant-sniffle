package com.vedit.engine.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** EXP-01: AAC units are stamped by count without the priming, and the end padding is dropped. */
class AacTimingTest {
    @Test fun primingUnitsAreDroppedAndTheRestStartAtZero() {
        val t = AacTiming(2048, 48_000)
        assertEquals(2, t.skip)
        assertNull(t.ptsOf(0))
        assertNull(t.ptsOf(1))
        assertEquals(0L, t.ptsOf(2))
        assertEquals(21_333L, t.ptsOf(3))
        // Unit 2 + 234 carries samples from 234 × 1024 = 239 616: still inside a 5 s (240 000-sample) export.
        assertEquals(234L * 1024 * 1_000_000 / 48_000, t.ptsOf(236))
    }

    @Test fun aDelayThatIsNotAWholeUnitRoundsToTheNearestUnit() {
        assertEquals(2, AacTiming(2112, 48_000).skip) // 64 samples (1.3 ms) left over
        assertEquals(1, AacTiming(1024 + 511, 48_000).skip)
        assertEquals(2, AacTiming(1024 + 512, 48_000).skip)
        assertEquals(0, AacTiming(0, 48_000).skip)
    }

    @Test fun unitsPastTheEndArePadding() {
        val t = AacTiming(2048, 48_000)
        val end = 240_000L // 5 s
        // 240 000 / 1024 = 234.4: unit 2 + 234 still holds sound, unit 2 + 235 starts after the end.
        assertFalse(t.isPadding(2 + 234, end))
        assertTrue(t.isPadding(2 + 235, end))
        // Kept units: 0..234 → 235 × 1024 = 240 640 samples, ended by the muxer's end marker at 240 000.
        val kept = (0L until 300L).count { t.ptsOf(it) != null && !t.isPadding(it, end) }
        assertEquals(235, kept)
    }

    @Test fun theProbeSignalStartsAfterSilence() {
        val s = AacDelay.probeSignal()
        val onset = AacDelay.onset(s)
        assertTrue("onset $onset", onset in 2048..2052)
    }
}
