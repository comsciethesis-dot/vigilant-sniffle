package com.vedit.core.model.effect

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rules 3 and 4 of the owner's brief: the five flashing effects stay at or below 3 large flashes in any second at every
 * setting, and all randomness depends only on the effect clip's seed and the timeline time.
 */
class EffectSafetyTest {
    private val flashing = listOf("flash", "strobe", "glitch", "signal_lost", "disco_lights")

    private fun drive(def: EffectDef, values: Map<String, Double>, us: Long, seed: Int) =
        def.drive(DriveInput(def, values, us, 60_000_000, seed, 16.0 / 9))

    /** Every key at its maximum: Strength 100, Speed 100 (the most flashes). */
    private fun strongest(def: EffectDef) = def.normalized(def.defaults.mapValues { 1e9 })

    @Test fun exactlyTheFiveFlashingEffectsAreMarked() {
        assertEquals(flashing.toSet(), EffectRegistry.ALL.filter { it.flashing }.map { it.id }.toSet())
    }

    /**
     * Samples the brightness change every millisecond for 30 s and counts large flashes: a rise of at least 0.1 (10% of
     * full brightness, WCAG's general flash threshold) from the last low point. Any one-second window may hold at most 3.
     */
    @Test fun flashingEffectsStayAtOrBelowThreeLargeFlashesPerSecondAtTheirStrongest() {
        for (id in flashing) {
            val def = EffectRegistry.byId(id)!!
            for (values in listOf(strongest(def), def.defaults)) for (seed in listOf(1, 7, 99, -12345)) {
                val starts = ArrayList<Long>()
                var low = Float.MAX_VALUE
                var high = -Float.MAX_VALUE
                var rising = false
                for (ms in 0L..30_000L) {
                    val f = drive(def, values, ms * 1000, seed).flash
                    if (!rising) {
                        low = minOf(low, f)
                        if (f - low >= 0.1f) { rising = true; starts += ms; high = f }
                    } else {
                        high = maxOf(high, f)
                        if (high - f >= 0.1f) { rising = false; low = f }
                    }
                }
                assertTrue("$id flashes at all", starts.size >= 10 || values != strongest(def))
                for (i in starts.indices) {
                    val inWindow = starts.count { it >= starts[i] && it < starts[i] + 1000 }
                    assertTrue("$id seed $seed: $inWindow flashes within 1 s from ${starts[i]} ms", inWindow <= Flashes.LIMIT_PER_SECOND)
                }
            }
        }
    }

    @Test fun theFlashScheduleNeverAllowsMoreThanThreeSlotsInASecond() {
        val p = Flashes.period(1000.0)
        assertTrue(p >= 0.4 - 1e-12)
        // Slot starts are exact multiples of the period: at most 3 in any half-open second.
        for (startMs in 0..2000) {
            val count = (0..20).count { k -> val s = k * p * 1000; s >= startMs && s < startMs + 1000 }
            assertTrue(count <= 3)
        }
    }

    @Test fun drivesDependOnlyOnSeedAndTime() {
        for (def in EffectRegistry.ALL) {
            val values = def.defaults
            val times = listOf(0L, 41_666L, 1_234_567L, 2_500_000L, 9_999_999L)
            val forward = times.map { drive(def, values, it, 5) }
            // Asked in another order, and again: identical, so nothing depends on earlier frames or the clock.
            val backward = times.reversed().map { drive(def, values, it, 5) }.reversed()
            Thread.sleep(2)
            val again = times.map { drive(def, values, it, 5) }
            for (i in times.indices) {
                assertArrayEquals(def.name, forward[i].p, backward[i].p, 0f)
                assertArrayEquals(def.name, forward[i].p, again[i].p, 0f)
                assertEquals(forward[i].step, again[i].step)
                assertEquals(forward[i].flash, again[i].flash, 0f)
            }
        }
    }

    @Test fun randomEffectsChangeWithTheSeedAndGrainChangesWithTime() {
        for (id in listOf("camera_shake", "glitch", "old_film", "vhs", "lens_flare")) {
            val def = EffectRegistry.byId(id)!!
            val differs = (0 until 40).any { i ->
                val us = i * 77_777L
                !drive(def, def.defaults, us, 1).p.contentEquals(drive(def, def.defaults, us, 2).p)
            }
            assertTrue("$id depends on the seed", differs)
        }
        val grain = EffectRegistry.byId("grain")!!
        assertFalse(drive(grain, grain.defaults, 0, 1).step == drive(grain, grain.defaults, 100_000, 1).step)
        // Grain changes 24 times a second whatever the frame rate: the same step within one 24th of a second.
        assertEquals(drive(grain, grain.defaults, 30_000, 1).step, drive(grain, grain.defaults, 35_000, 1).step)
    }

    @Test fun particlesAreCappedAndDependOnlyOnSeedAndTime() {
        for (kind in ParticleKind.entries) {
            val a = Particles.buffer()
            val b = Particles.buffer()
            val n = Particles.fill(kind, 1.0, 1.0, 2.0, 0.3, 4.2, 9, 0.5625, a)
            assertTrue("$kind cap", n <= Particles.cap(kind) && Particles.cap(kind) <= Particles.MAX)
            val m = Particles.fill(kind, 1.0, 1.0, 2.0, 0.3, 4.2, 9, 0.5625, b)
            assertEquals(n, m)
            assertArrayEquals(a.copyOf(n * Particles.STRIDE), b.copyOf(m * Particles.STRIDE), 0f)
            val c = Particles.buffer()
            val k = Particles.fill(kind, 1.0, 1.0, 2.0, 0.3, 4.2, 10, 0.5625, c)
            assertFalse("$kind depends on the seed", a.copyOf(n * Particles.STRIDE).contentEquals(c.copyOf(k * Particles.STRIDE)))
            for (i in 0 until n) assertTrue("$kind alpha", a[i * Particles.STRIDE + 8] in 0f..1f)
        }
    }
}
