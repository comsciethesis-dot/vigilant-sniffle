package com.vedit.core.model.animation

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * A timing curve from (0, 0) to (1, 1) with control points ([x1], [y1]) and ([x2], [y2]), as CSS `cubic-bezier()`
 * (KF-02, KF-09). x is time and must run forwards, so [clamped] keeps x1 and x2 in 0..1. y is progress and may leave
 * 0..1 (backlog item 2): a control point above 1 overshoots the next keyframe and settles back, one below 0 pulls back
 * before it starts (anticipation), Alight Motion-style.
 *
 * Stored in the manifest as the custom curve of a keyframe (`Keyframe.curve`, schema v6; y outside 0..1 from schema v19).
 * Pure Kotlin, shared by preview and export.
 */
@Serializable
data class CubicBezier(val x1: Double, val y1: Double, val x2: Double, val y2: Double) {

    /** x1 and x2 in 0..1 (time never runs backwards), y1 and y2 in [MIN_Y]..[MAX_Y]; NaN becomes the linear curve's value. */
    fun clamped(): CubicBezier = CubicBezier(
        x1.finiteOr(0.0).coerceIn(0.0, 1.0), y1.finiteOr(0.0).coerceIn(MIN_Y, MAX_Y),
        x2.finiteOr(1.0).coerceIn(0.0, 1.0), y2.finiteOr(1.0).coerceIn(MIN_Y, MAX_Y),
    )

    val isLinear: Boolean get() = x1 == y1 && x2 == y2

    /** True if a control point's y lies outside 0..1, so the progress can leave 0..1 somewhere in between. */
    val overshoots: Boolean get() = y1 < 0.0 || y1 > 1.0 || y2 < 0.0 || y2 > 1.0

    /**
     * Progress at time fraction [x]: exactly 0 at or before 0 and 1 at or after 1. In between it is y(t) for the t
     * with x(t) = [x] ([parameterFor]); it leaves 0..1 only when [overshoots].
     */
    fun progress(x: Double): Double {
        if (x <= 0.0) return 0.0
        if (x >= 1.0) return 1.0
        if (isLinear) return x
        return y(parameterFor(x))
    }

    /**
     * The curve parameter t in 0..1 whose x(t) is [x]. Newton-Raphson from t = x, which converges in a few steps on
     * every usual curve; when the slope is too flat or a step leaves 0..1, bisection on x(t), which is non-decreasing
     * because x1 and x2 lie in 0..1 (a [part] of such a curve is a piece of it, so its x never runs backwards either).
     */
    fun parameterFor(x: Double): Double {
        var t = x
        repeat(NEWTON_STEPS) {
            val err = x(t) - x
            if (abs(err) < EPSILON) return t
            val d = dx(t)
            if (abs(d) < MIN_SLOPE) return bisect(x)
            t -= err / d
            if (t < 0.0 || t > 1.0) return bisect(x)
        }
        return if (abs(x(t) - x) < EPSILON) t else bisect(x)
    }

    private fun bisect(x: Double): Double {
        var lo = 0.0
        var hi = 1.0
        repeat(64) {
            val mid = (lo + hi) / 2
            if (x(mid) < x) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    fun x(t: Double): Double = bez(t, x1, x2)
    fun y(t: Double): Double = bez(t, y1, y2)

    /** dx/dt. */
    fun dx(t: Double): Double {
        val u = 1 - t
        return 3 * u * u * x1 + 6 * u * t * (x2 - x1) + 3 * t * t * (1 - x2)
    }

    /**
     * The part of this curve for time fractions 0..[at] ([first] = true) or [at]..1, stretched back to the unit
     * square, so a segment cut in two (a split clip, KF-06) keeps exactly the same motion in both halves. Null when
     * that part ends where it began (progress 0 at the cut for the first part, 1 for the second): it can't be
     * stretched, and without overshoot the value doesn't change there, so any curve is the same. The part's control
     * points can lie outside the unit square (they are not clamped, which would change the motion), but the part
     * traces a piece of this curve, so its x still never runs backwards. Stretching divides by the part's progress,
     * which may be negative with overshoot; the motion stays exact because the value at the cut is scaled the same way.
     */
    fun part(at: Double, first: Boolean): CubicBezier? {
        if (isLinear) return LINEAR
        val t = parameterFor(at)
        // de Casteljau at t: P0 = (0,0), P1 = (x1,y1), P2 = (x2,y2), P3 = (1,1).
        fun lerp(a: Double, b: Double) = a + (b - a) * t
        val ax = lerp(0.0, x1); val ay = lerp(0.0, y1)
        val bx = lerp(x1, x2); val by = lerp(y1, y2)
        val cx = lerp(x2, 1.0); val cy = lerp(y2, 1.0)
        val dx = lerp(ax, bx); val dy = lerp(ay, by)
        val ex = lerp(bx, cx); val ey = lerp(by, cy)
        val mx = lerp(dx, ex); val my = lerp(dy, ey)
        return if (first) {
            if (mx <= 0.0 || abs(my) < FLAT) null else CubicBezier(ax / mx, ay / my, dx / mx, dy / my)
        } else {
            val w = 1.0 - mx
            val h = 1.0 - my
            if (w <= 0.0 || abs(h) < FLAT) null else CubicBezier((ex - mx) / w, (ey - my) / h, (cx - mx) / w, (cy - my) / h)
        }
    }

    companion object {
        val LINEAR = CubicBezier(0.0, 0.0, 1.0, 1.0)
        val EASE_IN = CubicBezier(0.42, 0.0, 1.0, 1.0)
        val EASE_OUT = CubicBezier(0.0, 0.0, 0.58, 1.0)
        val EASE_IN_OUT = CubicBezier(0.42, 0.0, 0.58, 1.0)
        /** Passes the next keyframe by about 10% and settles back ("ease out back"). */
        val OVERSHOOT = CubicBezier(0.34, 1.56, 0.64, 1.0)

        /** The presets by name, in the order the curve editor shows them. */
        val PRESETS: List<Pair<String, CubicBezier>> = listOf(
            "Linear" to LINEAR, "Ease in" to EASE_IN, "Ease out" to EASE_OUT, "Ease in-out" to EASE_IN_OUT, "Overshoot" to OVERSHOOT,
        )

        /** How far a control point's y may go; enough for a strong bounce, not so far that a value flies off. */
        const val MIN_Y = -1.0
        const val MAX_Y = 2.0

        private const val NEWTON_STEPS = 10
        private const val EPSILON = 1e-13
        private const val MIN_SLOPE = 1e-6
        private const val FLAT = 1e-12

        private fun Double.finiteOr(d: Double) = if (isFinite()) this else d

        private fun bez(t: Double, p1: Double, p2: Double): Double {
            val u = 1 - t
            return 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t
        }
    }
}
