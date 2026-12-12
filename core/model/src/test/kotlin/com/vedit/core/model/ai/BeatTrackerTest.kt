package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BeatTrackerTest {
    private fun beatsAt(bpm: Double, fromUs: Long, untilUs: Long): List<Long> {
        val step = 60_000_000.0 / bpm
        return generateSequence(0) { it + 1 }.map { fromUs + (it * step).toLong() }.takeWhile { it < untilUs }.toList()
    }

    /** Every expected beat has a found beat within [tolUs], and nothing extra beyond one. */
    private fun assertBeats(expected: List<Long>, found: List<Long>, tolUs: Long) {
        val missed = expected.filter { e -> found.none { abs(it - e) <= tolUs } }
        assertTrue("missed ${missed.size} of ${expected.size}: $missed (found $found)", missed.size <= 1)
        val extra = found.filter { f -> expected.none { abs(it - f) <= tolUs } }
        assertTrue("extra beats $extra", extra.size <= 1)
    }

    @Test fun aSteady120BpmPulse() {
        val expected = beatsAt(120.0, 1_000_000L, 19_000_000L)
        val r = BeatTracker.track(SoundSignals.envelope(SoundSignals.hits(20.0, expected)))
        println("120: ${r.bpm} bpm, ${r.timesUs.size} beats")
        assertEquals(120.0, r.bpm!!, 1.0)
        assertBeats(expected, r.timesUs, 20_000)
    }

    @Test fun beatsWithWeakOffbeatsAt97Bpm() {
        val beats = beatsAt(97.0, 700_000L, 24_000_000L)
        val step = 60_000_000.0 / 97 / 2
        val all = (beats + beats.map { it + step.toLong() }).sorted()
        val gain: (Int) -> Double = { k -> if (k % 2 == 0) 1.0 else 0.25 }
        val r = BeatTracker.track(SoundSignals.envelope(SoundSignals.hits(25.0, all, gain)))
        println("97: ${r.bpm} bpm, ${r.timesUs.size} beats")
        assertEquals(97.0, r.bpm!!, 1.5)
        assertBeats(beats, r.timesUs, 20_000)
    }

    @Test fun noBeatsInNearSilenceAndNoneOverSilentEnds() {
        val quiet = BeatTracker.track(SoundSignals.envelope(SoundSignals.hits(10.0, emptyList())))
        assertTrue(quiet.timesUs.isEmpty())
        val expected = beatsAt(128.0, 4_000_000L, 12_000_000L)
        val r = BeatTracker.track(SoundSignals.envelope(SoundSignals.hits(16.0, expected)))
        assertTrue("first ${r.timesUs.first()}", r.timesUs.first() >= 3_800_000L)
        assertTrue("last ${r.timesUs.last()}", r.timesUs.last() <= 12_200_000L)
    }

    @Test fun tooShortGivesNothing() {
        val r = BeatTracker.track(SoundSignals.envelope(SoundSignals.hits(2.0, listOf(500_000L, 1_000_000L, 1_500_000L))))
        assertTrue(r.timesUs.isEmpty())
        assertNull(r.bpm)
    }
}
