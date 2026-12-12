package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** VID-14: the exact maths of speed ramps. */
class SpeedCurveTest {
    private val ramp = SpeedCurve(listOf(SpeedPoint(0, 100), SpeedPoint(1_000_000, 300), SpeedPoint(1_600_000, 50)))

    @Test fun aOnePointCurveIsAConstantSpeed() {
        val c = SpeedCurve(listOf(SpeedPoint(0, 150)))
        val r = Random(4)
        repeat(500) {
            val x = r.nextLong(-5_000_000, 50_000_000)
            assertEquals(Speed.sourceSpan(x, 150), SpeedCurves.sourceFloor(c, x))
            assertEquals(Speed.sourceSpanCeil(x, 150), SpeedCurves.sourceCeil(c, x))
        }
    }

    @Test fun integralOfALinearRamp() {
        // 100% → 300% over 1 s: half a second shows 0.5 + 0.25 = 0.75 s, the whole second 2 s.
        assertEquals(750_000L, SpeedCurves.sourceFloor(ramp, 500_000))
        assertEquals(2_000_000L, SpeedCurves.sourceFloor(ramp, 1_000_000))
        // Then 300% → 50% over 0.6 s: 0.6 × 175% = 1.05 s more; after the last point 50%.
        assertEquals(3_050_000L, SpeedCurves.sourceFloor(ramp, 1_600_000))
        assertEquals(3_550_000L, SpeedCurves.sourceFloor(ramp, 2_600_000))
        // Before the start, the first speed.
        assertEquals(-100_000L, SpeedCurves.sourceFloor(ramp, -100_000))
        assertEquals(200.0, SpeedCurves.percentAt(ramp, 500_000), 1e-9)
    }

    @Test fun floorCeilAndTheFloatingPointVersionAgree() {
        val r = Random(7)
        var last = Long.MIN_VALUE
        for (x in (0L..3_000_000L step 997) + List(300) { r.nextLong(0, 3_000_000) }.sorted()) {
            val lo = SpeedCurves.sourceFloor(ramp, x)
            val hi = SpeedCurves.sourceCeil(ramp, x)
            assertTrue(hi - lo in 0..1)
            val exact = SpeedCurves.sourceExact(ramp, x.toDouble())
            assertTrue("$x: $lo $exact $hi", exact >= lo - 1e-6 && exact <= hi + 1e-6)
            if (x >= last) { assertTrue(lo >= SpeedCurves.sourceFloor(ramp, maxOf(0, last))); last = x }
        }
    }

    @Test fun inversesAreTight() {
        val r = Random(9)
        repeat(300) {
            val s = r.nextLong(1, 5_000_000)
            val w = SpeedCurves.offsetWithin(ramp, s)
            assertTrue(SpeedCurves.sourceCeil(ramp, w) <= s)
            assertTrue(SpeedCurves.sourceCeil(ramp, w + 1) > s)
            val o = SpeedCurves.offsetOf(ramp, s)
            assertTrue(SpeedCurves.sourceFloor(ramp, o) <= s)
            assertTrue(SpeedCurves.sourceFloor(ramp, o + 1) > s)
        }
    }

    @Test fun cuttingAtAPointKeepsBothHalvesExact() {
        val left = SpeedCurves.cutAt(ramp, 1_000_000)
        val right = SpeedCurves.shifted(ramp, 1_000_000)
        assertEquals(listOf(SpeedPoint(0, 100), SpeedPoint(1_000_000, 300)), left.points)
        assertEquals(listOf(SpeedPoint(0, 300), SpeedPoint(600_000, 50)), right.points)
        for (x in 0L..1_000_000L step 12_345) assertEquals(SpeedCurves.sourceFloor(ramp, x), SpeedCurves.sourceFloor(left, x))
        val at = SpeedCurves.sourceFloor(ramp, 1_000_000)
        for (x in 0L..1_500_000L step 12_345) assertEquals(SpeedCurves.sourceFloor(ramp, 1_000_000 + x) - at, SpeedCurves.sourceFloor(right, x))
    }

    @Test fun cuttingBetweenPointsAddsAPointAtTheSpeedThere() {
        val right = SpeedCurves.shifted(ramp, 500_000)
        assertEquals(SpeedPoint(0, 200), right.points.first())
        assertEquals(500_000L, right.points[1].offsetUs)
        val left = SpeedCurves.cutAt(ramp, 500_000)
        assertEquals(SpeedPoint(500_000, 200), left.points.last())
        // Extending the head: the first speed carries on before the old start.
        val earlier = SpeedCurves.shifted(ramp, -200_000)
        assertEquals(listOf(SpeedPoint(0, 100), SpeedPoint(200_000, 100), SpeedPoint(1_200_000, 300), SpeedPoint(1_800_000, 50)), earlier.points)
    }

    @Test fun everyPresetIsValid() {
        for (r in SpeedCurves.ramps) {
            val c = SpeedCurves.shaped(r, 4_000_000)
            assertTrue("$r", SpeedCurves.valid(c))
            assertEquals(r, c.ramp)
            assertEquals(4_000_000L, c.points.last().offsetUs)
        }
    }
}
