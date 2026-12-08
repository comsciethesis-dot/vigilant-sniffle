package com.vedit.core.model.keyframe

import kotlinx.serialization.Serializable

/**
 * How the motion leaves a keyframe towards the next one (KF-01, KF-02). The four presets are the CSS
 * cubic-bezier curves; [CUSTOM] uses the keyframe's own [BezierCurve].
 */
@Serializable
enum class Easing(val label: String) {
    LINEAR("Linear"), EASE_IN("Ease in"), EASE_OUT("Ease out"), EASE_IN_OUT("Ease in-out"), CUSTOM("Custom");

    /** The curve this easing follows; [CUSTOM] takes [custom] (linear when missing). */
    fun curve(custom: BezierCurve?): BezierCurve = when (this) {
        LINEAR -> BezierCurve.LINEAR
        EASE_IN -> BezierCurve.EASE_IN
        EASE_OUT -> BezierCurve.EASE_OUT
        EASE_IN_OUT -> BezierCurve.EASE_IN_OUT
        CUSTOM -> custom ?: BezierCurve.LINEAR
    }
}

/**
 * A timing curve from (0, 0) to (1, 1) with control points ([x1], [y1]) and ([x2], [y2]), as CSS
 * `cubic-bezier()`. Every coordinate is kept in 0..1 ([clamped]), so time runs forwards (x is monotonic)
 * and the progress never leaves 0..1: an animated value never overshoots its two keyframes.
 */
@Serializable
data class BezierCurve(val x1: Double, val y1: Double, val x2: Double, val y2: Double) {

    fun clamped(): BezierCurve = BezierCurve(x1.coerceIn(0.0, 1.0), y1.coerceIn(0.0, 1.0), x2.coerceIn(0.0, 1.0), y2.coerceIn(0.0, 1.0))

    val isLinear: Boolean get() = x1 == y1 && x2 == y2

    /** Progress (0..1) at time fraction [x] (0..1). Exact at the ends; bisection on x(t) elsewhere. */
    fun progress(x: Double): Double {
        if (x <= 0.0) return 0.0
        if (x >= 1.0) return 1.0
        if (isLinear) return x
        return y(parameterFor(x)).coerceIn(0.0, 1.0)
    }

    /** The curve parameter t whose x(t) is [x]; x(t) is non-decreasing because x1 and x2 are in 0..1. */
    fun parameterFor(x: Double): Double {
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

    /**
     * The part of this curve for time fractions 0..[at] ([first] = true) or [at]..1, stretched back to the unit
     * square, so a segment cut in two (a split clip, KF-06) keeps exactly the same motion in both halves.
     * Null when that part has no progress (the value doesn't change there, so any curve is the same). The part's
     * control points can lie outside the unit square (they are not clamped, which would change the motion), but
     * the part traces a piece of this curve, so its x still never runs backwards and its progress stays in 0..1.
     */
    fun part(at: Double, first: Boolean): BezierCurve? {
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
            if (mx <= 0.0 || my <= 0.0) null else BezierCurve(ax / mx, ay / my, dx / mx, dy / my)
        } else {
            val w = 1.0 - mx
            val h = 1.0 - my
            if (w <= 0.0 || h <= 0.0) null else BezierCurve((ex - mx) / w, (ey - my) / h, (cx - mx) / w, (cy - my) / h)
        }
    }

    companion object {
        val LINEAR = BezierCurve(0.0, 0.0, 1.0, 1.0)
        val EASE_IN = BezierCurve(0.42, 0.0, 1.0, 1.0)
        val EASE_OUT = BezierCurve(0.0, 0.0, 0.58, 1.0)
        val EASE_IN_OUT = BezierCurve(0.42, 0.0, 0.58, 1.0)

        private fun bez(t: Double, p1: Double, p2: Double): Double {
            val u = 1 - t
            return 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t
        }
    }
}
