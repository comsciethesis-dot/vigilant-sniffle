package com.vedit.core.model.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** KF-09: the cubic-bezier solver (Newton-Raphson with bisection fallback), overshoot in y, presets. */
class CubicBezierTest {

    @Test fun solverFindsTheParameterForEveryTimeOnRandomCurves() {
        val rnd = Random(9)
        repeat(400) {
            val c = CubicBezier(rnd.nextDouble(), rnd.nextDouble(-1.0, 2.0), rnd.nextDouble(), rnd.nextDouble(-1.0, 2.0))
            for (i in 1..99) {
                val x = i / 100.0
                val t = c.parameterFor(x)
                assertTrue("$c t=$t", t in 0.0..1.0)
                assertEquals("$c at $x", x, c.x(t), 1e-7)
            }
        }
    }

    /** Curves whose x slope is zero somewhere (x1 = x2 = 1, x1 = x2 = 0) make Newton stall; bisection still finds t. */
    @Test fun flatSlopesFallBackToBisection() {
        for (c in listOf(CubicBezier(1.0, 0.0, 1.0, 1.0), CubicBezier(0.0, 1.0, 0.0, 1.0), CubicBezier(1.0, 0.0, 0.0, 1.0), CubicBezier(0.5, 0.0, 0.5, 1.0))) {
            for (i in 0..200) {
                val x = i / 200.0
                assertEquals("$c at $x", x, c.x(c.parameterFor(x)), 1e-7)
            }
        }
    }

    @Test fun presetsMatchTheirReferenceValues() {
        // CSS reference values at x = 0.5.
        assertEquals(0.5, CubicBezier.LINEAR.progress(0.5), 0.0)
        assertEquals(0.3153, CubicBezier.EASE_IN.progress(0.5), 1e-4)
        assertEquals(0.6847, CubicBezier.EASE_OUT.progress(0.5), 1e-4)
        assertEquals(0.5, CubicBezier.EASE_IN_OUT.progress(0.5), 1e-9)
        assertEquals(listOf("Linear", "Ease in", "Ease out", "Ease in-out", "Overshoot"), CubicBezier.PRESETS.map { it.first })
        for ((_, c) in CubicBezier.PRESETS) {
            assertEquals(0.0, c.progress(0.0), 0.0)
            assertEquals(1.0, c.progress(1.0), 0.0)
        }
    }

    @Test fun overshootPassesTheEndAndSettlesBack() {
        val c = CubicBezier.OVERSHOOT
        assertTrue(c.overshoots)
        val samples = (0..1000).map { c.progress(it / 1000.0) }
        val peak = samples.max()
        assertTrue("peak $peak", peak in 1.05..1.2)
        val at = samples.indexOf(peak) / 1000.0
        assertTrue("peaks in the second half, at $at", at in 0.5..0.95)
        assertEquals(1.0, samples.last(), 0.0)
        // Anticipation: a control point below 0 pulls back first.
        val back = CubicBezier(0.36, -0.6, 0.5, 1.0)
        assertTrue(back.progress(0.15) < 0.0)
    }

    @Test fun clampedKeepsTimeForwardButAllowsOvershoot() {
        val c = CubicBezier(-0.5, 1.7, 1.4, -3.0).clamped()
        assertEquals(CubicBezier(0.0, 1.7, 1.0, CubicBezier.MIN_Y), c)
        assertEquals(CubicBezier(0.0, 0.0, 1.0, 1.0), CubicBezier(Double.NaN, Double.NaN, Double.POSITIVE_INFINITY, Double.NaN).clamped())
        assertEquals(false, CubicBezier.EASE_IN_OUT.overshoots)
    }

    @Test fun partsOfAnOvershootTraceTheSameCurve() {
        val c = CubicBezier.OVERSHOOT
        for (at in listOf(0.2, 0.5, 0.7, 0.9)) {
            val my = c.progress(at)
            val first = c.part(at, first = true)
            assertNotNull(first)
            first!!
            val second = c.part(at, first = false)
            for (i in 0..50) {
                val x = at * i / 50
                assertEquals("first part at $x", c.progress(x), my * first.progress(x / at), 1e-7)
            }
            if (second != null) for (i in 0..50) {
                val x = at + (1 - at) * i / 50
                assertEquals("second part at $x", c.progress(x), my + (1 - my) * second.progress((x - at) / (1 - at)), 1e-6)
            }
        }
    }
}
