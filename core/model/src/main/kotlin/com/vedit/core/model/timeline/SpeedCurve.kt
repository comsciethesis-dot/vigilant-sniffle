package com.vedit.core.model.timeline

import kotlinx.serialization.Serializable
import java.math.BigInteger

/** One point of a speed ramp (VID-14): at [offsetUs] into the clip (timeline time) the speed is [percent]. */
@Serializable
data class SpeedPoint(val offsetUs: Long, val percent: Int)

/** The ramp shapes offered in the editor; [CUSTOM] once a point was changed by hand. */
@Serializable
enum class SpeedRamp(val label: String) {
    MONTAGE("Montage"),
    HERO("Hero"),
    BULLET("Bullet"),
    JUMP_CUT("Jump cut"),
    FLASH_IN("Flash in"),
    FLASH_OUT("Flash out"),
    CUSTOM("Custom"),
}

/**
 * A speed ramp (VID-14): the speed changes in straight lines between [points] (sorted by offset, the first at 0),
 * and stays at the first point's speed before it and the last point's after it. Offsets are timeline
 * microseconds from the clip's start, so a tail trim leaves the rest of the ramp as it was.
 */
@Serializable
data class SpeedCurve(val points: List<SpeedPoint>, val ramp: SpeedRamp = SpeedRamp.CUSTOM) {
    val startPercent: Int get() = points.first().percent
    val endPercent: Int get() = points.last().percent
}

/**
 * Exact maths for speed ramps: source time is the integral of the speed over timeline time. Within a segment the
 * speed is linear, so the integral is quadratic; it is evaluated with integers (BigInteger for the square) and
 * rounded down or up as asked, the same in preview, export and every edit. Offsets before 0 or after the last
 * point run at the edge speed, which is what transitions use for footage past a clip's edges.
 */
object SpeedCurves {
    const val MAX_POINTS = 12

    /** Shapes in ten-thousandths of the clip (0..10000) and percent, inside [Speed.MIN_PERCENT]..[Speed.MAX_PERCENT]. */
    private val SHAPES: Map<SpeedRamp, List<Pair<Int, Int>>> = mapOf(
        SpeedRamp.MONTAGE to listOf(0 to 200, 2000 to 200, 3500 to 50, 6500 to 50, 8000 to 200, 10000 to 200),
        SpeedRamp.HERO to listOf(0 to 250, 3000 to 250, 4500 to 30, 5500 to 30, 7000 to 250, 10000 to 250),
        SpeedRamp.BULLET to listOf(0 to 300, 3500 to 100, 5000 to 25, 6500 to 100, 10000 to 300),
        SpeedRamp.JUMP_CUT to listOf(0 to 100, 4000 to 100, 4500 to 400, 5500 to 400, 6000 to 100, 10000 to 100),
        SpeedRamp.FLASH_IN to listOf(0 to 400, 4000 to 400, 7000 to 100, 10000 to 100),
        SpeedRamp.FLASH_OUT to listOf(0 to 100, 3000 to 100, 6000 to 400, 10000 to 400),
    )

    val ramps: List<SpeedRamp> get() = SHAPES.keys.toList()

    /** [ramp]'s shape over a clip [durationUs] long. */
    fun shaped(ramp: SpeedRamp, durationUs: Long): SpeedCurve {
        val shape = requireNotNull(SHAPES[ramp]) { "No shape for $ramp" }
        return SpeedCurve(shape.map { (u, p) -> SpeedPoint(Math.floorDiv(Math.multiplyExact(durationUs, u.toLong()), 10_000L), p) }.dedupe(), ramp)
    }

    /** Speed in percent at [offsetUs] (not rounded). */
    fun percentAt(c: SpeedCurve, offsetUs: Long): Double {
        val p = c.points
        if (offsetUs <= p.first().offsetUs) return p.first().percent.toDouble()
        if (offsetUs >= p.last().offsetUs) return p.last().percent.toDouble()
        val i = segmentOf(p, offsetUs)
        val a = p[i]; val b = p[i + 1]
        return a.percent + (b.percent - a.percent) * (offsetUs - a.offsetUs).toDouble() / (b.offsetUs - a.offsetUs)
    }

    /** Source microseconds shown in the first [offsetUs] of the clip (negative before its start), rounded down. */
    fun sourceFloor(c: SpeedCurve, offsetUs: Long): Long = integral(c, offsetUs, roundUp = false)

    /** Source microseconds needed to show the first [offsetUs] of the clip, rounded up. */
    fun sourceCeil(c: SpeedCurve, offsetUs: Long): Long = integral(c, offsetUs, roundUp = true)

    /** The same integral in floating point, for the sound's speed stage only (sub-sample positions). */
    fun sourceExact(c: SpeedCurve, offsetUs: Double): Double {
        val p = c.points
        if (offsetUs <= 0.0) return offsetUs * p.first().percent / 100.0
        var acc = 0.0
        for (i in 0 until p.size - 1) {
            val a = p[i]; val b = p[i + 1]
            if (offsetUs <= b.offsetUs) {
                val dt = offsetUs - a.offsetUs
                val len = (b.offsetUs - a.offsetUs).toDouble()
                return (acc + a.percent * dt + (b.percent - a.percent) * dt * dt / (2 * len)) / 100.0
            }
            acc += (a.percent + b.percent) * (b.offsetUs - a.offsetUs) / 2.0
        }
        return (acc + p.last().percent * (offsetUs - p.last().offsetUs)) / 100.0
    }

    /** The longest offset ≥ 0 whose source need ([sourceCeil]) fits in [sourceUs]; 0 if none. */
    fun offsetWithin(c: SpeedCurve, sourceUs: Long): Long {
        if (sourceUs <= 0) return 0
        var lo = 0L
        var hi = Math.floorDiv(Math.multiplyExact(sourceUs, 100L), Speed.MIN_PERCENT.toLong().coerceAtMost(minPercent(c).toLong())) + 1
        while (lo < hi) { // largest x in [0, hi] with ceil(x) <= sourceUs
            val mid = lo + (hi - lo + 1) / 2
            if (sourceCeil(c, mid) <= sourceUs) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** The offset (rounded to the nearest microsecond below) at which the clip shows [sourceUs] past its source in. */
    fun offsetOf(c: SpeedCurve, sourceUs: Long): Long {
        if (sourceUs <= 0) return -Math.floorDiv(Math.multiplyExact(-sourceUs, 100L), c.startPercent.toLong())
        var lo = 0L
        var hi = Math.floorDiv(Math.multiplyExact(sourceUs, 100L), minPercent(c).toLong()) + 1
        while (lo < hi) { // largest x with floor(x) <= sourceUs
            val mid = lo + (hi - lo + 1) / 2
            if (sourceFloor(c, mid) <= sourceUs) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** The ramp with its content moved [deltaUs] earlier (a head trim of [deltaUs], or a split at [deltaUs]). */
    fun shifted(c: SpeedCurve, deltaUs: Long): SpeedCurve {
        if (deltaUs == 0L) return c
        val head = SpeedPoint(0, Math.round(percentAt(c, deltaUs)).toInt())
        val rest = c.points.map { it.copy(offsetUs = it.offsetUs - deltaUs) }.filter { it.offsetUs > 0 }
        return c.copy(points = (listOf(head) + rest).dedupe())
    }

    /** The ramp up to [durationUs] (a split's first half): later points dropped, one added at the end. */
    fun cutAt(c: SpeedCurve, durationUs: Long): SpeedCurve {
        if (c.points.last().offsetUs <= durationUs) return c
        val kept = c.points.filter { it.offsetUs < durationUs }
        return c.copy(points = (kept + SpeedPoint(durationUs, Math.round(percentAt(c, durationUs)).toInt())).dedupe())
    }

    /** True if every point is in range, sorted, the first at 0. */
    fun valid(c: SpeedCurve): Boolean =
        c.points.isNotEmpty() && c.points.size <= MAX_POINTS && c.points.first().offsetUs == 0L &&
            c.points.zipWithNext().all { (a, b) -> b.offsetUs > a.offsetUs } &&
            c.points.all { it.percent in Speed.MIN_PERCENT..Speed.MAX_PERCENT }

    fun minPercent(c: SpeedCurve): Int = c.points.minOf { it.percent }

    fun maxPercent(c: SpeedCurve): Int = c.points.maxOf { it.percent }

    private fun List<SpeedPoint>.dedupe(): List<SpeedPoint> =
        sortedBy { it.offsetUs }.fold(ArrayList<SpeedPoint>()) { acc, p -> if (acc.isNotEmpty() && acc.last().offsetUs == p.offsetUs) acc[acc.size - 1] = p else acc += p; acc }

    /** Index i of the segment [p_i, p_{i+1}) holding [offsetUs] (strictly inside the points' range). */
    private fun segmentOf(p: List<SpeedPoint>, offsetUs: Long): Int {
        var lo = 0
        var hi = p.size - 2
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (p[mid].offsetUs <= offsetUs) lo = mid else hi = mid - 1
        }
        return lo
    }

    private fun integral(c: SpeedCurve, offsetUs: Long, roundUp: Boolean): Long {
        val p = c.points
        fun div(num: Long, den: Long) = if (roundUp) -Math.floorDiv(-num, den) else Math.floorDiv(num, den)
        if (offsetUs <= 0) return div(Math.multiplyExact(offsetUs, p.first().percent.toLong()), 100L)
        // Twice the integral in percent·µs of the whole segments before the offset.
        var whole2 = 0L
        var i = 0
        while (i < p.size - 1 && p[i + 1].offsetUs <= offsetUs) {
            whole2 = Math.addExact(whole2, Math.multiplyExact((p[i].percent + p[i + 1].percent).toLong(), p[i + 1].offsetUs - p[i].offsetUs))
            i++
        }
        if (i == p.size - 1) {
            val tail2 = Math.multiplyExact(2L * p.last().percent, offsetUs - p.last().offsetUs)
            return div(Math.addExact(whole2, tail2), 200L)
        }
        // Partial segment: 2 × (p_i dt + (p_{i+1} − p_i) dt² / 2L) = (2 p_i dt L + (p_{i+1} − p_i) dt²) / L.
        val a = p[i]; val b = p[i + 1]
        val len = BigInteger.valueOf(b.offsetUs - a.offsetUs)
        val dt = BigInteger.valueOf(offsetUs - a.offsetUs)
        val num = BigInteger.valueOf(whole2).multiply(len)
            .add(BigInteger.valueOf(2L * a.percent).multiply(dt).multiply(len))
            .add(BigInteger.valueOf((b.percent - a.percent).toLong()).multiply(dt).multiply(dt))
        val den = len.multiply(BigInteger.valueOf(200L))
        val q = num.divideAndRemainder(den)
        var r = q[0]
        if (q[1].signum() != 0 && roundUp) r = r.add(BigInteger.ONE) // num and den are positive here
        return r.longValueExact()
    }
}
