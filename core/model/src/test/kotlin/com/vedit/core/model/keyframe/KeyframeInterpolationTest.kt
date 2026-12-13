package com.vedit.core.model.keyframe

import com.vedit.core.model.visual.CropRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** KF-01, KF-02: interpolation between keyframes, the easings, custom Bézier curves and cutting a motion in two. */
class KeyframeInterpolationTest {
    private val a = KeyValues(x = -0.2, y = 0.1, scale = 0.5, scaleX = 1.0, scaleY = 2.0, rotation = 10.0, opacity = 0.0, crop = CropRect(0.0, 0.0, 1.0, 1.0))
    private val b = KeyValues(x = 0.3, y = -0.3, scale = 1.5, scaleX = 3.0, scaleY = 1.0, rotation = 50.0, opacity = 1.0, crop = CropRect(0.2, 0.1, 0.8, 0.9))
    private val c = KeyValues(x = 0.0, y = 0.0, scale = 1.0, rotation = -20.0, opacity = 0.5)

    private fun keys(easing: Easing = Easing.LINEAR, curve: BezierCurve? = null) =
        listOf(Keyframe(1_000_000, a, easing, curve), Keyframe(3_000_000, b, easing, curve), Keyframe(4_000_000, c))

    @Test fun exactValuesAtKeyframesAndHeldBeforeTheFirstAndAfterTheLast() {
        for (e in Easing.entries) {
            val k = keys(e, BezierCurve(0.9, 0.1, 0.2, 0.8))
            assertEquals(a, Keyframes.valuesAt(k, 1_000_000))
            assertEquals(b, Keyframes.valuesAt(k, 3_000_000))
            assertEquals(c, Keyframes.valuesAt(k, 4_000_000))
            assertEquals(a, Keyframes.valuesAt(k, 0))
            assertEquals(a, Keyframes.valuesAt(k, -5_000_000))
            assertEquals(c, Keyframes.valuesAt(k, 4_000_001))
            assertEquals(c, Keyframes.valuesAt(k, 99_000_000))
        }
        assertEquals(null, Keyframes.valuesAt(emptyList(), 0))
        // One keyframe: held everywhere.
        assertEquals(b, Keyframes.valuesAt(listOf(Keyframe(500, b)), 0))
        assertEquals(b, Keyframes.valuesAt(listOf(Keyframe(500, b)), 10_000_000))
    }

    @Test fun linearMovesEveryValueInProportion() {
        val v = Keyframes.valuesAt(keys(), 1_500_000)!! // a quarter of the way from a to b
        assertEquals(-0.075, v.x, 1e-12)
        assertEquals(0.0, v.y, 1e-12)
        assertEquals(0.75, v.scale, 1e-12)
        assertEquals(1.5, v.scaleX, 1e-12)
        assertEquals(1.75, v.scaleY, 1e-12)
        assertEquals(20.0, v.rotation, 1e-12)
        assertEquals(0.25, v.opacity, 1e-12)
        assertEquals(CropRect(0.05, 0.025, 0.95, 0.975), v.crop.let { CropRect(r(it.left), r(it.top), r(it.right), r(it.bottom)) })
        // Between b and c, b's easing (linear) applies: halfway from 1.0 to 0.5.
        assertEquals(0.75, Keyframes.valuesAt(keys(), 3_500_000)!!.opacity, 1e-12)
    }

    private fun r(d: Double) = Math.round(d * 1e9) / 1e9

    @Test fun eachEasingShapesTheMotion() {
        fun opacityAt(e: Easing, us: Long) = Keyframes.valuesAt(keys(e), us)!!.opacity
        val mid = 2_000_000L
        assertEquals(0.5, opacityAt(Easing.LINEAR, mid), 1e-12)
        // CSS reference values at x = 0.5: ease-in 0.3153, ease-out 0.6847, ease-in-out 0.5.
        assertEquals(0.3153, opacityAt(Easing.EASE_IN, mid), 1e-4)
        assertEquals(0.6847, opacityAt(Easing.EASE_OUT, mid), 1e-4)
        assertEquals(0.5, opacityAt(Easing.EASE_IN_OUT, mid), 1e-9)
        // Ease in starts slowly, ease out ends slowly, ease in-out does both and is symmetric.
        val early = 1_200_000L
        val late = 2_800_000L
        assertTrue(opacityAt(Easing.EASE_IN, early) < opacityAt(Easing.LINEAR, early))
        assertTrue(opacityAt(Easing.EASE_OUT, early) > opacityAt(Easing.LINEAR, early))
        assertTrue(opacityAt(Easing.EASE_IN_OUT, early) < opacityAt(Easing.LINEAR, early))
        assertTrue(opacityAt(Easing.EASE_IN_OUT, late) > opacityAt(Easing.LINEAR, late))
        assertEquals(1.0, opacityAt(Easing.EASE_IN_OUT, early) + opacityAt(Easing.EASE_IN_OUT, late), 1e-9)
        // Custom with no curve is linear; a custom curve equal to a preset matches it.
        assertEquals(0.5, Keyframes.valuesAt(keys(Easing.CUSTOM, null), mid)!!.opacity, 1e-12)
        assertEquals(opacityAt(Easing.EASE_OUT, late), Keyframes.valuesAt(keys(Easing.CUSTOM, BezierCurve.EASE_OUT), late)!!.opacity, 1e-12)
    }

    /** Curves whose control points stay in the square (every preset but Overshoot) never leave their keyframes' range. */
    @Test fun bezierCurvesStayInRangeAndNeverRunBackwards() {
        val rnd = Random(42)
        repeat(500) {
            fun y() = rnd.nextDouble(-0.5, 1.5).coerceIn(0.0, 1.0)
            val curve = BezierCurve(rnd.nextDouble(-0.5, 1.5), y(), rnd.nextDouble(-0.5, 1.5), y()).clamped()
            var previous = 0.0
            for (i in 0..200) {
                val p = curve.progress(i / 200.0)
                assertTrue("$curve at ${i / 200.0}: $p", p in 0.0..1.0)
                assertTrue("$curve runs backwards at ${i / 200.0}", p >= previous - 1e-9)
                previous = p
            }
            assertEquals(0.0, curve.progress(0.0), 0.0)
            assertEquals(1.0, curve.progress(1.0), 0.0)
            // So an animated value never leaves the range of its two keyframes.
            val v = Keyframes.valuesAt(listOf(Keyframe(0, a, Easing.CUSTOM, curve), Keyframe(1000, b)), rnd.nextLong(0, 1000))!!
            assertTrue(v.x in a.x..b.x && v.scale in a.scale..b.scale && v.opacity in 0.0..1.0)
        }
    }

    /** M3 Part C2: rotation interpolates its raw, unbounded values, so 0 → 1080 is three full spins (CapCut). */
    @Test fun rotationFrom0To1080SpinsThreeTimes() {
        val k = listOf(Keyframe(0, KeyValues(rotation = 0.0)), Keyframe(1000, KeyValues(rotation = 1080.0)))
        assertEquals(540.0, Keyframes.valuesAt(k, 500)!!.rotation, 1e-9)
        assertEquals(270.0, Keyframes.valuesAt(k, 250)!!.rotation, 1e-9)
        assertEquals(1080.0, Keyframes.valuesAt(k, 1000)!!.rotation, 1e-9)
        // No shortcut across ±180 any more: 170 → -170 turns back 340°, as the values say.
        val back = listOf(Keyframe(0, KeyValues(rotation = 170.0)), Keyframe(1000, KeyValues(rotation = -170.0)))
        assertEquals(0.0, Keyframes.valuesAt(back, 500)!!.rotation, 1e-9)
        // Negative turns too.
        val neg = listOf(Keyframe(0, KeyValues(rotation = 0.0)), Keyframe(1000, KeyValues(rotation = -720.0)))
        assertEquals(-180.0, Keyframes.valuesAt(neg, 250)!!.rotation, 1e-9)
    }

    @Test fun cuttingAMotionKeepsItExactlyInBothParts() {
        val rnd = Random(7)
        val curves = listOf(BezierCurve.LINEAR, BezierCurve.EASE_IN, BezierCurve.EASE_OUT, BezierCurve.EASE_IN_OUT, BezierCurve(0.2, 0.9, 0.6, 0.3), BezierCurve(0.7, 0.05, 0.1, 0.95),
            // KF-09: overshoot and anticipation, cut anywhere, including inside the overshoot.
            BezierCurve.OVERSHOOT, BezierCurve(0.36, -0.6, 0.5, 1.8))
        for (curve in curves) for (easing in listOf(Easing.CUSTOM)) {
            val k = keys(easing, curve)
            for (cut in listOf(0L, 500_000L, 1_000_000L, 1_700_000L, 2_999_999L, 3_000_000L, 3_250_000L, 4_000_000L, 5_000_000L)) {
                val (left, right) = Keyframes.cut(k, cut)
                assertEquals(cut, left.last().offsetUs)
                assertEquals(0L, right.first().offsetUs)
                assertTrue(left.zipWithNext().all { (p, q) -> p.offsetUs < q.offsetUs })
                assertTrue(right.zipWithNext().all { (p, q) -> p.offsetUs < q.offsetUs })
                repeat(60) {
                    val t = rnd.nextLong(-1_000_000, 6_000_000)
                    val expected = Keyframes.valuesAt(k, t)!!
                    val got = if (t < cut) Keyframes.valuesAt(left, t)!! else Keyframes.valuesAt(right, t - cut)!!
                    assertClose("cut $cut at $t ($curve)", expected, got)
                }
            }
        }
    }

    private fun assertClose(what: String, e: KeyValues, g: KeyValues) {
        val d = listOf(e.x - g.x, e.y - g.y, e.scale - g.scale, e.scaleX - g.scaleX, e.scaleY - g.scaleY, e.rotation - g.rotation, e.opacity - g.opacity,
            e.crop.left - g.crop.left, e.crop.right - g.crop.right).maxOf { kotlin.math.abs(it) }
        assertTrue("$what: $e vs $g", d < 1e-6)
    }
}
