package com.vedit.core.model.effect

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The shared particle system (FX-06; Sparkle, Dust, Confetti, Snow and Rain). Particles have no state: each one's
 * place, size, turn, colour and opacity are worked out from the effect's seed, its index and the effect time, so
 * any frame can be drawn on its own (seeking, export) and looks the same every time (rule 4). Counts are capped
 * ([MAX] in all, and a smaller cap per kind).
 *
 * [fill] writes [STRIDE] floats per particle: x, y (canvas 0..1 from the top-left), width and height (canvas
 * heights), angle (radians, clockwise), red, green, blue, opacity, and the [Shape] index.
 */
object Particles {
    const val STRIDE = 10
    const val MAX = 400

    enum class Shape { SOFT_DOT, RECTANGLE, STREAK, STAR, DOT }

    /** The cap of each kind. */
    fun cap(kind: ParticleKind): Int = when (kind) {
        ParticleKind.SPARKLE -> 80
        ParticleKind.DUST -> 120
        ParticleKind.CONFETTI -> 200
        ParticleKind.SNOW -> 300
        ParticleKind.RAIN -> MAX
    }

    /** A buffer big enough for any kind. */
    fun buffer(): FloatArray = FloatArray(MAX * STRIDE)

    private val CONFETTI_COLOURS = intArrayOf(0xFF3B5C, 0xFFC531, 0x31D3FF, 0x7CFF4F, 0xB35CFF, 0xFF8A2B, 0xFFFFFF)

    /**
     * Fills [out] for [kind] at [input]'s moment. [amount] and [size] are 0..1; [speed] is a multiplier; [extra] is
     * the kind's own setting (Snow: wind −1..1; Rain: slant in degrees; Sparkle: colour as 0xRRGGBB). Returns how
     * many particles were written.
     */
    fun fill(kind: ParticleKind, amount: Double, size: Double, speed: Double, extra: Double, seconds: Double, seed: Int, aspect: Double, out: FloatArray): Int {
        val cap = cap(kind)
        val n = when (kind) {
            ParticleKind.SPARKLE -> 10 + amount * 70
            ParticleKind.DUST -> 10 + amount * 110
            ParticleKind.CONFETTI -> 30 + amount * 170
            ParticleKind.SNOW -> 40 + amount * 260
            ParticleKind.RAIN -> 60 + amount * 340
        }.toInt().coerceIn(0, min(cap, out.size / STRIDE))
        var w = 0
        for (i in 0 until n) {
            val o = w * STRIDE
            val r = { k: Int -> Noise.unit(seed, i * 16L + k) }
            when (kind) {
                ParticleKind.SNOW -> {
                    val fall = (0.06 + 0.12 * r(1)) * speed
                    val big = 0.5 + 1.5 * size
                    val y = wrap(r(2) + fall * seconds)
                    val sway = 0.02 * sin(seconds * (0.8 + r(3)) + r(4) * 2 * PI)
                    val x = wrap(r(5) + extra * 0.08 * seconds / aspect + sway / aspect)
                    val d = (0.004 + 0.01 * r(6).pow(2)) * big
                    put(out, o, x, y * 1.1 - 0.05, d, d, 0.0, 1.0, 1.0, 1.0, 0.65 + 0.35 * r(7), Shape.SOFT_DOT)
                }
                ParticleKind.RAIN -> {
                    val slant = extra * PI / 180.0
                    val v = (1.4 + 0.8 * r(1)) * speed
                    val len = (0.04 + 0.05 * r(2)) * (0.6 + 0.8 * size)
                    val travel = r(3) + v * seconds
                    val y = wrap(travel) * 1.2 - 0.1
                    val x = wrap(r(4) + (travel * sin(slant) / cos(slant).coerceAtLeast(0.2)) / aspect)
                    put(out, o, x, y, 0.0016 * (0.7 + size), len, -slant, 0.78, 0.86, 1.0, 0.3 + 0.3 * r(5), Shape.STREAK)
                }
                ParticleKind.CONFETTI -> {
                    val fall = (0.12 + 0.2 * r(1)) * speed
                    val y = wrap(r(2) + fall * seconds) * 1.15 - 0.075
                    val x = wrap(r(3) + 0.03 * sin(seconds * (1.5 + r(4) * 2) + r(5) * 6.28) / aspect)
                    val big = 0.5 + 1.2 * size
                    val spin = seconds * (2 + 5 * r(6)) * (if (r(7) < 0.5) -1 else 1) + r(8) * 6.28
                    // A tumbling piece shows its width shrinking and growing as it turns.
                    val flip = 0.25 + 0.75 * kotlin.math.abs(cos(seconds * (3 + 4 * r(9)) + r(10) * 6.28))
                    val c = CONFETTI_COLOURS[(r(11) * CONFETTI_COLOURS.size).toInt().coerceAtMost(CONFETTI_COLOURS.size - 1)]
                    put(out, o, x, y, 0.016 * big * flip, 0.009 * big, spin, ((c shr 16) and 0xFF) / 255.0, ((c shr 8) and 0xFF) / 255.0, (c and 0xFF) / 255.0, 1.0, Shape.RECTANGLE)
                }
                ParticleKind.DUST -> {
                    // Film dust flickers: each speck sits still for a twelfth of a second, then jumps elsewhere.
                    val step = floor(seconds * 12).toLong()
                    val q = { k: Int -> Noise.unit(seed, (step * 997 + i) * 16L + k) }
                    if (q(0) > 0.35) continue
                    val d = (0.002 + 0.006 * q(1).pow(3)) * (0.5 + 1.5 * size)
                    val dark = q(2) < 0.7
                    val g = if (dark) 0.08 else 0.92
                    put(out, o, q(3), q(4), d * (1 + q(5)), d, q(6) * 6.28, g, g, g, 0.55 + 0.4 * q(7), Shape.DOT)
                }
                ParticleKind.SPARKLE -> {
                    val life = 1.2 + 1.6 * r(1)
                    val phase = seconds / life + r(2)
                    val cycle = floor(phase).toLong()
                    val f = phase - cycle
                    val q = { k: Int -> Noise.unit(seed, (cycle * 131 + i) * 16L + k) }
                    val twinkle = sin(f * PI).pow(3)
                    if (twinkle < 0.02) continue
                    val d = (0.015 + 0.04 * q(1).pow(2)) * (0.4 + 1.2 * size) * (0.5 + 0.5 * twinkle)
                    val c = extra.toInt()
                    put(out, o, q(2), q(3), d, d, seconds * 0.6 + q(4), ((c shr 16) and 0xFF) / 255.0, ((c shr 8) and 0xFF) / 255.0, (c and 0xFF) / 255.0, twinkle, Shape.STAR)
                }
            }
            w++
        }
        return w
    }

    private fun wrap(v: Double): Double = v - floor(v)

    private fun put(out: FloatArray, o: Int, x: Double, y: Double, w: Double, h: Double, angle: Double, r: Double, g: Double, b: Double, a: Double, shape: Shape) {
        out[o] = x.toFloat(); out[o + 1] = y.toFloat(); out[o + 2] = max(w, 0.0).toFloat(); out[o + 3] = max(h, 0.0).toFloat()
        out[o + 4] = angle.toFloat(); out[o + 5] = r.toFloat(); out[o + 6] = g.toFloat(); out[o + 7] = b.toFloat()
        out[o + 8] = a.coerceIn(0.0, 1.0).toFloat(); out[o + 9] = shape.ordinal.toFloat()
    }
}
