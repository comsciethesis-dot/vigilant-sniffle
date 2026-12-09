package com.vedit.core.model.visual

import kotlin.math.cos
import kotlin.math.sin

/**
 * Column-major 4×4 matrices in doubles for flat pictures moved in 3D (M3 Part D): text pieces, and later the
 * effects of Part E and Milestone 5. Coordinates are canvas-like (x right, y down, z towards the viewer).
 * A perspective step makes w = 1 − z / distance and then flattens z to 0, so the result is a projective map
 * of the plane: it can be multiplied with any 2D affine matrix and drawn by the vertex shader as it is (the
 * GPU divides by w and interpolates texture coordinates perspective-correctly). Pure and unit-tested.
 */
object Transform3D {
    fun identity(): DoubleArray = DoubleArray(16).also { it[0] = 1.0; it[5] = 1.0; it[10] = 1.0; it[15] = 1.0 }

    /** a × b (apply b first). */
    fun multiply(a: DoubleArray, b: DoubleArray): DoubleArray {
        val r = DoubleArray(16)
        for (col in 0 until 4) for (row in 0 until 4) {
            var s = 0.0
            for (k in 0 until 4) s += a[k * 4 + row] * b[col * 4 + k]
            r[col * 4 + row] = s
        }
        return r
    }

    fun translate(x: Double, y: Double): DoubleArray = identity().also { it[12] = x; it[13] = y }

    fun scale(x: Double, y: Double): DoubleArray = identity().also { it[0] = x; it[5] = y }

    /** Clockwise on screen (y down), degrees. */
    fun rotateZ(degrees: Double): DoubleArray {
        val r = Math.toRadians(degrees); val c = cos(r); val s = sin(r)
        return identity().also { it[0] = c; it[1] = s; it[4] = -s; it[5] = c }
    }

    /** Tilt about the horizontal axis, degrees: positive takes the top edge away from the viewer. */
    fun rotateX(degrees: Double): DoubleArray {
        val r = Math.toRadians(degrees); val c = cos(r); val s = sin(r)
        return identity().also { it[5] = c; it[6] = s; it[9] = -s; it[10] = c }
    }

    /** Turn about the vertical axis, degrees: positive takes the right edge away from the viewer. */
    fun rotateY(degrees: Double): DoubleArray {
        val r = Math.toRadians(degrees); val c = cos(r); val s = sin(r)
        return identity().also { it[0] = c; it[2] = -s; it[8] = s; it[10] = c }
    }

    /** x' = x + tan(degrees) × y. */
    fun skewX(degrees: Double): DoubleArray = identity().also { it[4] = Math.tan(Math.toRadians(degrees)) }

    /** Perspective seen from [distance] in front of the plane z = 0, then z flattened to 0. */
    fun perspective(distance: Double): DoubleArray = identity().also { it[10] = 0.0; it[11] = -1.0 / distance; it[14] = 0.0 }

    /** Maps (x, y) through [m] with the perspective divide. */
    fun apply(m: DoubleArray, x: Double, y: Double): Pt {
        val w = m[3] * x + m[7] * y + m[15]
        return Pt((m[0] * x + m[4] * y + m[12]) / w, (m[1] * x + m[5] * y + m[13]) / w)
    }

    /** The w a point gets (> 0 while it is in front of the viewer). */
    fun wOf(m: DoubleArray, x: Double, y: Double): Double = m[3] * x + m[7] * y + m[15]

    /** Affine map of the unit square onto the rectangle (x, y, w, h). */
    fun rectFromUnit(x: Double, y: Double, w: Double, h: Double): DoubleArray = identity().also { it[0] = w; it[5] = h; it[12] = x; it[13] = y }

    fun toFloats(m: DoubleArray): FloatArray = FloatArray(16) { m[it].toFloat() }

    fun fromFloats(m: FloatArray): DoubleArray = DoubleArray(16) { m[it].toDouble() }

    fun isIdentity(m: DoubleArray, tolerance: Double): Boolean {
        val id = identity()
        return m.indices.all { kotlin.math.abs(m[it] - id[it]) <= tolerance }
    }
}
