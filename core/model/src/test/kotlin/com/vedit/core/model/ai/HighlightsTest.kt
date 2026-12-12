package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightsTest {
    private val w = Highlights.WINDOW_US

    /** 60 windows (30 s): quiet and still, except a loud lively stretch at 10–14 s and a smaller one at 22–24 s. */
    private fun clip(): HighlightMeasures {
        val sound = List(60) { i -> when (i) { in 20..27 -> 6000 + i; in 44..47 -> 3000 + i; else -> 300 + i % 7 } }
        val motion = List(60) { i -> when (i) { in 20..27 -> 900; in 44..47 -> 500; else -> 40 + i % 5 } }
        return HighlightMeasures(1_000_000, 31_000_000, w, sound, motion)
    }

    @Test fun theLivelyStretchesAreChosenInTimeOrder() {
        val parts = Highlights.pick(clip(), 6_000_000)
        println(parts)
        assertEquals(2, parts.size)
        assertEquals(1_000_000 + 20 * w, parts[0].fromUs)
        assertEquals(1_000_000 + 28 * w, parts[0].untilUs)
        assertTrue(parts[1].fromUs >= 1_000_000 + 43 * w && parts[1].untilUs <= 1_000_000 + 49 * w)
        assertTrue(parts.all { it.lengthUs >= Highlights.MIN_PART_US })
    }

    @Test fun aShortTargetTakesOnlyTheBestPart() {
        val parts = Highlights.pick(clip(), 3_000_000)
        assertEquals(1, parts.size)
        assertTrue(parts[0].toString(), parts[0].fromUs >= 1_000_000 + 20 * w && parts[0].untilUs == 1_000_000 + 28 * w && parts[0].lengthUs >= 3_000_000)
    }

    @Test fun silentClipsUseMotionAlone() {
        val m = clip().copy(sound = List(60) { 0 })
        val parts = Highlights.pick(m, 3_000_000)
        assertTrue(parts.toString(), parts.first().fromUs >= 1_000_000 + 20 * w && parts.first().untilUs <= 1_000_000 + 28 * w)
    }

    @Test fun nothingAskedNothingGiven() {
        assertTrue(Highlights.pick(clip(), 0).isEmpty())
        assertTrue(Highlights.pick(HighlightMeasures(0, 0, w, emptyList(), emptyList()), 5_000_000).isEmpty())
    }
}
