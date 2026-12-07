package com.vedit.engine.render.plan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepUpMeterTest {
    @Test fun dropsOverFifteenPercentShowTheIndicatorAndRecover() {
        val m = KeepUpMeter()
        var now = 0L
        val frame = 33_333_333L
        // 30 fps, every frame drawn: keeping up.
        repeat(60) { m.onRequested(now); m.onDrawn(now); now += frame }
        assertFalse(m.behind(now))
        // Only every other frame drawn for a second: behind.
        repeat(30) { i -> m.onRequested(now); if (i % 2 == 0) m.onDrawn(now); now += frame }
        assertTrue(m.behind(now))
        // Back to every frame: the indicator clears within a second.
        repeat(31) { m.onRequested(now); m.onDrawn(now); now += frame }
        assertFalse(m.behind(now))
    }
}
