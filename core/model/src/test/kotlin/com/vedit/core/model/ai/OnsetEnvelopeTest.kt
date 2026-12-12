package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnsetEnvelopeTest {
    @Test fun oneValueEvery10msAndPiecesDoNotMatter() {
        val s = SoundSignals.hits(3.0, listOf(1_000_000L))
        val whole = SoundSignals.envelope(s, s.size)
        val pieces = SoundSignals.envelope(s, 777)
        assertEquals((s.size - OnsetEnvelope.SIZE) / OnsetEnvelope.HOP + 1, whole.size)
        assertTrue(whole.contentEquals(pieces))
    }

    @Test fun aHitPeaksWhereOnsetUsSays() {
        for (at in listOf(500_000L, 1_234_000L, 2_007_000L)) {
            val env = SoundSignals.envelope(SoundSignals.hits(3.0, listOf(at)))
            val peak = env.indices.maxByOrNull { env[it] }!!
            val us = BeatTracker.timeOf(peak.toDouble())
            println("hit at $at: peak value $peak -> $us (error ${us - at})")
            assertTrue("hit at $at read as $us", kotlin.math.abs(us - at) <= 10_000)
        }
    }
}
