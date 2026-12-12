package com.vedit.core.model.visual

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class MotionEstimatorTest {
    private val w = 192
    private val h = 108

    /** A detailed scene, defined everywhere so a moved camera can see it. */
    private fun scene(x: Double, y: Double): Double =
        128 + 50 * sin(x * 0.21) * cos(y * 0.17) + 35 * sin((x + 2 * y) * 0.09) + 25 * cos(x * 0.5 - y * 0.33) + 15 * sin(x * y * 0.003)

    /** The frame a camera sees with content moved by ([dx], [dy]) and turned [deg] clockwise about the centre. */
    private fun frame(dx: Double, dy: Double, deg: Double, person: Pair<Int, Int>? = null): IntArray {
        val r = Math.toRadians(deg)
        val c = cos(r); val s = sin(r)
        return IntArray(w * h) { i ->
            val px = i % w - w / 2.0
            val py = i / w - h / 2.0
            // Inverse map: which scene point lands here.
            val qx = px - dx; val qy = py - dy
            val sx = c * qx + s * qy
            val sy = -s * qx + c * qy
            var v = scene(sx, sy)
            if (person != null && px + w / 2 in person.first.toDouble()..person.first + 40.0 && py + h / 2 in person.second.toDouble()..person.second + 60.0) v = 30.0 + ((px.toInt() * 7) % 50)
            v.toInt().coerceIn(0, 255)
        }
    }

    @Test fun findsAShift() {
        val m = MotionEstimator.estimate(frame(0.0, 0.0, 0.0), frame(3.4, -2.2, 0.0), w, h)
        println("shift $m")
        assertEquals(3.4, m.dx, 0.35)
        assertEquals(-2.2, m.dy, 0.35)
        assertEquals(0.0, Math.toDegrees(m.radians), 0.15)
    }

    @Test fun findsATurnAndShift() {
        val m = MotionEstimator.estimate(frame(0.0, 0.0, 0.0), frame(-5.0, 1.5, 1.2), w, h)
        println("turn $m")
        assertEquals(-5.0, m.dx, 0.5)
        assertEquals(1.5, m.dy, 0.5)
        assertEquals(1.2, Math.toDegrees(m.radians), 0.25)
    }

    @Test fun aSubjectMovingAloneDoesNotMoveTheCamera() {
        val m = MotionEstimator.estimate(frame(0.0, 0.0, 0.0, person = 20 to 20), frame(0.0, 0.0, 0.0, person = 34 to 22), w, h)
        println("person $m")
        assertEquals(0.0, m.dx, 0.3)
        assertEquals(0.0, m.dy, 0.3)
    }
}
