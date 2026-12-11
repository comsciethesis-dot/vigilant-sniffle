package com.vedit.core.model.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** COL-04: monotone curves through the points, and the table the shader samples. */
class ToneCurveTest {
    private fun pts(vararg xy: Double) = xy.toList().chunked(2).map { CurvePoint(it[0], it[1]) }

    @Test fun theRestingCurveIsTheIdentity() {
        val p = (0..4).map { CurvePoint(it / 4.0, it / 4.0) }
        assertTrue(ToneCurve.isIdentity(p))
        val t = ToneCurve.table(p)
        for (i in 0 until 256) assertEquals(i, t[i])
    }

    @Test fun theCurvePassesThroughItsPoints() {
        val p = pts(0.0, 0.1, 0.3, 0.2, 0.5, 0.6, 0.8, 0.85, 1.0, 0.95)
        for (q in p) assertEquals(q.y, ToneCurve.eval(p, q.x), 1e-12)
    }

    @Test fun aRisingCurveNeverDips() {
        val p = pts(0.0, 0.0, 0.2, 0.7, 0.25, 0.72, 0.8, 0.75, 1.0, 1.0)
        var last = -1.0
        for (i in 0..1000) { val y = ToneCurve.eval(p, i / 1000.0); assertTrue(y >= last - 1e-12); last = y }
    }

    @Test fun pointsWithTheSameXStayAFunction() {
        val p = pts(0.0, 0.0, 0.5, 0.2, 0.5, 0.8, 1.0, 1.0)
        assertEquals(0.8, ToneCurve.eval(p, 0.5), 1e-12)
    }

    @Test fun samplingReadsTheTableLikeLinearFiltering() {
        val t = IntArray(256) { it }
        assertEquals(0.5, ToneCurve.sample(t, 0.5), 1e-9)
        val bytes = ToneCurve.textureBytes(ColorGrade.of(mapOf(ColorKeys.curveY(CurveChannel.GREEN, 4) to 0.0)))
        assertEquals(256 * 4 * 4, bytes.size)
        assertEquals(255, bytes[(0 * 256 + 255) * 4].toInt() and 0xFF) // master untouched
        assertEquals(0, bytes[(2 * 256 + 255) * 4].toInt() and 0xFF) // green ends at 0
    }
}
