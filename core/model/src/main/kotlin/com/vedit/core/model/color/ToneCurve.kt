package com.vedit.core.model.color

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * RGB curves (COL-04): a smooth curve through the points that never overshoots between them (monotone cubic
 * Hermite, Fritsch–Carlson), so a curve that only rises never dips. Drawn as a 256-entry table per channel, one byte
 * per entry, which the shader samples with linear filtering; [ColorMath] reads the same bytes the same way, so the
 * CPU reference matches the GPU.
 */
object ToneCurve {
    const val SIZE = 256

    fun isIdentity(points: List<CurvePoint>): Boolean = points.all { abs(it.x - it.y) < 1e-9 }

    /** The curve through [points] (sorted by x, x from 0 to 1) at [x]. */
    fun eval(points: List<CurvePoint>, x: Double): Double {
        val p = distinct(points)
        if (p.size == 1) return p[0].y.coerceIn(0.0, 1.0)
        if (x <= p.first().x) return p.first().y.coerceIn(0.0, 1.0)
        if (x >= p.last().x) return p.last().y.coerceIn(0.0, 1.0)
        val m = tangents(p)
        var i = 0
        while (x > p[i + 1].x) i++
        val h = p[i + 1].x - p[i].x
        val t = (x - p[i].x) / h
        val t2 = t * t
        val t3 = t2 * t
        val y = (2 * t3 - 3 * t2 + 1) * p[i].y + (t3 - 2 * t2 + t) * h * m[i] + (-2 * t3 + 3 * t2) * p[i + 1].y + (t3 - t2) * h * m[i + 1]
        return y.coerceIn(0.0, 1.0)
    }

    /** Points with the same x merged (the later one wins), so the curve stays a function. */
    private fun distinct(points: List<CurvePoint>): List<CurvePoint> {
        val out = ArrayList<CurvePoint>()
        for (pt in points.sortedBy { it.x }) {
            if (out.isNotEmpty() && pt.x - out.last().x < 1e-6) out[out.lastIndex] = pt else out += pt
        }
        return out
    }

    private fun tangents(p: List<CurvePoint>): DoubleArray {
        val n = p.size
        val d = DoubleArray(n - 1) { (p[it + 1].y - p[it].y) / (p[it + 1].x - p[it].x) }
        val m = DoubleArray(n)
        m[0] = d[0]
        m[n - 1] = d[n - 2]
        for (i in 1 until n - 1) m[i] = if (d[i - 1] * d[i] <= 0) 0.0 else (d[i - 1] + d[i]) / 2
        for (i in 0 until n - 1) {
            if (d[i] == 0.0) { m[i] = 0.0; m[i + 1] = 0.0; continue }
            val a = m[i] / d[i]
            val b = m[i + 1] / d[i]
            val s = a * a + b * b
            if (s > 9) {
                val k = 3 / sqrt(s)
                m[i] = k * a * d[i]
                m[i + 1] = k * b * d[i]
            }
        }
        return m
    }

    /** The table of [points]: entry i is the curve at i / 255, as a byte 0..255. */
    fun table(points: List<CurvePoint>): IntArray = IntArray(SIZE) { (eval(points, it / (SIZE - 1.0)) * 255).roundToInt().coerceIn(0, 255) }

    /**
     * The four tables of a grade as RGBA rows for the shader's 256×4 texture: row 0 master, rows 1..3 red, green and
     * blue, each in all four bytes of its texels.
     */
    fun textureBytes(grade: ColorGrade): ByteArray {
        val out = ByteArray(SIZE * 4 * 4)
        for ((row, c) in grade.curves.withIndex()) {
            val t = table(c)
            for (i in 0 until SIZE) for (k in 0 until 4) out[(row * SIZE + i) * 4 + k] = t[i].toByte()
        }
        return out
    }

    /** Table [t] read at [x] (0..1) the way linear texture filtering reads it. */
    fun sample(t: IntArray, x: Double): Double {
        val f = x.coerceIn(0.0, 1.0) * (SIZE - 1)
        val i = f.toInt().coerceAtMost(SIZE - 2)
        val w = f - i
        return (t[i] * (1 - w) + t[i + 1] * w) / 255.0
    }
}
