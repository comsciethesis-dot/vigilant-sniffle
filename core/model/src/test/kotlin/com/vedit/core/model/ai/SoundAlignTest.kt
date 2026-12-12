package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class SoundAlignTest {
    /** Irregular hits (like speech or a scene's sounds) over [seconds]. */
    private fun scene(seconds: Double, seed: Int): List<Long> {
        val rnd = Random(seed)
        val out = ArrayList<Long>()
        var t = 200_000L
        while (t < seconds * 1_000_000) { out += t; t += rnd.nextLong(120_000L, 900_000L) }
        return out
    }

    @Test fun findsTheOffsetOfALaterStartingQuieterNoisierCopy() {
        val events = scene(40.0, 3)
        val reference = SoundSignals.hits(40.0, events, gain = { 1.0 }, seed = 5)
        // The other recorder started 7.237 s later, hears it at a third of the level with more noise.
        val lag = 7_237_000L
        val other = SoundSignals.hits(25.0, events.map { it - lag }, gain = { 0.33 }, floor = 0.02, seed = 9)
        val m = SoundAlign.align(SoundSignals.envelope(reference), SoundSignals.envelope(other))
        println("match $m")
        assertNotNull(m)
        assertEquals(lag.toDouble(), m!!.lagUs.toDouble(), 10_000.0)
    }

    @Test fun findsANegativeOffset() {
        val events = scene(30.0, 4)
        val lag = -2_500_000L
        val reference = SoundSignals.hits(20.0, events.map { it + lag }, seed = 1)
        val other = SoundSignals.hits(30.0, events, gain = { 0.7 }, seed = 2)
        val m = SoundAlign.align(SoundSignals.envelope(reference), SoundSignals.envelope(other))
        println("negative $m")
        assertEquals(lag.toDouble(), m!!.lagUs.toDouble(), 10_000.0)
    }

    @Test fun unrelatedRecordingsDoNotMatch() {
        val a = SoundSignals.hits(30.0, scene(30.0, 11), seed = 1)
        val b = SoundSignals.hits(30.0, scene(30.0, 12), seed = 2)
        val m = SoundAlign.align(SoundSignals.envelope(a), SoundSignals.envelope(b))
        println("unrelated $m")
        assertNull(m)
    }
}
