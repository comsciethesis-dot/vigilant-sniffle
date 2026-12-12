package com.vedit.core.model.visual

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class PointTrackerTest {
    private val w = 256
    private val h = 144

    private fun background(x: Int, y: Int) = 110 + (40 * sin(x * 0.13) * cos(y * 0.11)).toInt()

    /** A frame with a textured badge (an overlay's anchor) centred at ([cx], [cy]); none when [cx] is null. */
    private fun frame(cx: Double?, cy: Double): IntArray = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        if (cx != null && kotlin.math.abs(x - cx) < 12 && kotlin.math.abs(y - cy) < 12) {
            val u = x - cx; val v = y - cy
            (128 + 90 * sin(u * 0.7) * cos(v * 0.5)).toInt().coerceIn(0, 255)
        } else background(x, y)
    }

    @Test fun followsAMovingSpot() {
        val path = (0 until 90).map { k -> (60 + k * 1.3) to (50 + 25 * sin(k * 0.08)) }
        val tr = PointTracker(w, h, path[0].first, path[0].second, 24)
        var worst = 0.0
        for ((x, y) in path) {
            val s = tr.push(frame(x, y))!!
            worst = maxOf(worst, kotlin.math.hypot(s.x - x, s.y - y))
        }
        println("worst error $worst px")
        assertTrue("worst $worst", worst < 1.0)
    }

    @Test fun saysWhenTheSpotIsGone() {
        val tr = PointTracker(w, h, 100.0, 70.0, 24)
        tr.push(frame(100.0, 70.0))
        assertEquals(101.0, tr.push(frame(101.0, 70.0))!!.x, 0.5)
        assertNull(tr.push(frame(null, 0.0)))
        assertNull(tr.push(frame(102.0, 70.0)))
    }
}
