package com.vedit.core.model.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class AutoEnhanceTest {
    /** A varied scene (0..1 values), then darkened, tinted and flattened as a bad camera would. */
    private fun scene(dark: Double, warm: Double, flat: Double): IntArray = IntArray(2048) { i ->
        val x = i % 64; val y = i / 64
        val base = doubleArrayOf(
            0.5 + 0.38 * sin(x * 0.21 + y * 0.05), 0.5 + 0.38 * sin(x * 0.13 - y * 0.17 + 1), 0.5 + 0.38 * sin(y * 0.19 + x * 0.07 + 2),
        )
        val c = DoubleArray(3) { k -> ((base[k] - 0.5) * (1 - flat) + 0.5) * dark * (if (k == 0) 1 + warm else if (k == 2) 1 - warm else 1.0) }
        val q = c.map { (it.coerceIn(0.0, 1.0) * 255).roundToInt() }
        (q[0] shl 16) or (q[1] shl 8) or q[2]
    }

    @Test fun aDarkWarmFlatPictureIsBrightenedNeutralisedAndGivenContrast() {
        val r = AutoEnhance.choose(scene(dark = 0.55, warm = 0.1, flat = 0.4))!!
        println(r)
        assertTrue("brighter: ${r.values}", r.values.getValue(ColorKeys.EXPOSURE) > 0)
        assertTrue("cooler: ${r.values}", r.values.getValue(ColorKeys.TEMPERATURE) < 0)
        assertTrue("middle luma ${r.before.mid} → ${r.after.mid}", r.after.mid > r.before.mid + 0.08)
        assertTrue("cast ${r.before.cast} → ${r.after.cast}", r.after.cast < r.before.cast * 0.6)
        assertTrue("spread ${r.before.spread} → ${r.after.spread}", r.after.spread > r.before.spread)
    }

    @Test fun aGoodPictureIsLeftNearlyAlone() {
        val r = AutoEnhance.choose(scene(dark = 1.0, warm = 0.0, flat = 0.0))!!
        println(r)
        assertTrue("small changes: ${r.values}", r.values.values.all { abs(it) <= 8 })
    }

    @Test fun tooFewSamplesGiveNothing() {
        assertNull(AutoEnhance.choose(IntArray(10)))
        assertEquals(5, AutoEnhance.choose(scene(1.0, 0.0, 0.0))!!.values.size)
    }
}
