package com.vedit.core.model.color

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The colour maths on the CPU (COL-01..COL-06, VID-11): the reference the GPU shader (`ColorGlsl`) follows step by step,
 * used by the unit tests and by the emulator test that compares what `Compositor.renderFrame` draws with it (COL-08).
 * Colours are gamma-encoded RGB 0..1 (BT.709, the 8-bit SDR pipeline), not premultiplied.
 *
 * Order: exposure and white balance (in linear light) → brightness → contrast → highlights, shadows, whites, blacks →
 * saturation → HSL by hue range → lift, gamma, gain → curves → LUT. Then clamped to 0..1.
 */
object ColorMath {
    fun luma(r: Double, g: Double, b: Double) = 0.2126 * r + 0.7152 * g + 0.0722 * b

    fun toLinear(c: Double): Double { val x = max(c, 0.0); return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
    fun toGamma(l: Double): Double { val x = max(l, 0.0); return if (x <= 0.0031308) x * 12.92 else 1.055 * x.pow(1 / 2.4) - 0.055 }

    fun smoothstep(e0: Double, e1: Double, x: Double): Double { val t = ((x - e0) / (e1 - e0)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }

    /** GLSL's `hue()`: the fully saturated colour of hue [h] in turns. */
    fun hue(h: Double): DoubleArray = doubleArrayOf(0.0, 2.0 / 3, 1.0 / 3).map { o -> (abs(fract(h + o) * 6 - 3) - 1).coerceIn(0.0, 1.0) }.toDoubleArray()

    private fun fract(x: Double) = x - floor(x)

    /** The weights of the eight hue bands at hue [hDeg] (degrees): two neighbours share each hue linearly, summing to 1. */
    fun bandWeights(hDeg: Double): DoubleArray {
        val w = DoubleArray(HueBand.entries.size)
        val c = HueBand.entries.map { it.centre }
        val h = ((hDeg % 360) + 360) % 360
        for (i in c.indices) {
            val a = c[i]
            val b = if (i == c.lastIndex) 360.0 else c[i + 1]
            if (h >= a && h < b) {
                val t = (h - a) / (b - a)
                w[i] = 1 - t
                w[(i + 1) % c.size] += t
                break
            }
        }
        return w
    }

    /** The colour offset of a wheel at ([x], [y]) in the unit disc: the hue at its angle, minus its luma, times its distance. */
    fun wheelTint(x: Double, y: Double): DoubleArray {
        val r = min(1.0, hypot(x, y))
        if (r == 0.0) return doubleArrayOf(0.0, 0.0, 0.0)
        val h = hue(atan2(y, x) / (2 * PI))
        val l = luma(h[0], h[1], h[2])
        return doubleArrayOf((h[0] - l) * r, (h[1] - l) * r, (h[2] - l) * r)
    }

    /** [rgb] graded by [g]; [curves] are the grade's tables ([ToneCurve.table], master first) and [lut] its LUT, if any. */
    fun apply(rgb: DoubleArray, g: ColorGrade, curves: List<IntArray>? = null, lut: CubeLut? = null): DoubleArray {
        var c = rgb.copyOf()
        if (g.usesLinear) {
            val k = 2.0.pow(2 * g.exposure)
            val l = DoubleArray(3) { toLinear(c[it]) * k }
            l[0] *= 1 + 0.3 * g.temperature
            l[2] *= 1 - 0.3 * g.temperature
            l[1] *= 1 - 0.25 * g.tint
            c = DoubleArray(3) { toGamma(l[it]) }
        }
        if (g.brightness != 0.0) { val e = exp(-0.6 * g.brightness); c = DoubleArray(3) { max(c[it], 0.0).pow(e) } }
        if (g.contrast != 0.0) { val k = 2.0.pow(g.contrast); c = DoubleArray(3) { (c[it] - 0.5) * k + 0.5 } }
        if (g.highlights != 0.0 || g.shadows != 0.0) {
            val y = luma(c[0], c[1], c[2]).coerceIn(0.0, 1.0)
            val d = 0.3 * g.shadows * (1 - smoothstep(0.0, 0.6, y)) + 0.3 * g.highlights * smoothstep(0.4, 1.0, y)
            c = DoubleArray(3) { c[it] + d }
        }
        if (g.whites != 0.0 || g.blacks != 0.0) {
            val w = 1 - 0.3 * g.whites
            val b = -0.2 * g.blacks
            c = DoubleArray(3) { (c[it] - b) / (w - b) }
        }
        if (g.saturation != 0.0) {
            val y = luma(c[0], c[1], c[2])
            c = DoubleArray(3) { y + (c[it] - y) * (1 + g.saturation) }
        }
        if (g.usesHsl) c = hsl(c, g)
        if (g.usesWheels) {
            val lt = wheelTint(g.wheelX[0], g.wheelY[0])
            val gm = wheelTint(g.wheelX[1], g.wheelY[1])
            val gn = wheelTint(g.wheelX[2], g.wheelY[2])
            c = DoubleArray(3) {
                val lift = 0.25 * g.wheelLuma[0] + 0.25 * lt[it]
                val gain = 1 + 0.5 * g.wheelLuma[2] + 0.5 * gn[it]
                val gamma = max(0.2, 1 + 0.5 * g.wheelLuma[1] + 0.5 * gm[it])
                max(gain * (c[it] + lift * (1 - c[it])), 0.0).pow(1 / gamma)
            }
        }
        if (curves != null && g.usesCurves) {
            c = DoubleArray(3) { ToneCurve.sample(curves[it + 1], ToneCurve.sample(curves[0], c[it].coerceIn(0.0, 1.0))) }
        }
        if (lut != null && g.lutAmount > 0) {
            val cc = DoubleArray(3) { c[it].coerceIn(0.0, 1.0) }
            val l = lut.sample(cc)
            c = DoubleArray(3) { cc[it] + (l[it] - cc[it]) * g.lutAmount }
        }
        return DoubleArray(3) { c[it].coerceIn(0.0, 1.0) }
    }

    private fun hsl(rgb: DoubleArray, g: ColorGrade): DoubleArray {
        val c = DoubleArray(3) { rgb[it].coerceIn(0.0, 1.0) }
        val mx = max(c[0], max(c[1], c[2]))
        val mn = min(c[0], min(c[1], c[2]))
        val l = (mx + mn) / 2
        val d = mx - mn
        if (d < 1e-6) return c
        val s = d / (1 - abs(2 * l - 1))
        var h = when (mx) {
            c[0] -> ((c[1] - c[2]) / d).let { if (it < 0) it + 6 else it }
            c[1] -> (c[2] - c[0]) / d + 2
            else -> (c[0] - c[1]) / d + 4
        } * 60
        val w = bandWeights(h)
        var dh = 0.0; var ds = 0.0; var dl = 0.0
        for (i in w.indices) { dh += w[i] * g.hue[i]; ds += w[i] * g.sat[i]; dl += w[i] * g.light[i] }
        h += 30 * dh
        val s2 = (s * (1 + ds)).coerceIn(0.0, 1.0)
        val l2 = (l + 0.25 * dl * s).coerceIn(0.0, 1.0)
        return hslToRgb(h / 360, s2, l2)
    }

    fun hslToRgb(h: Double, s: Double, l: Double): DoubleArray {
        val k = hue(h)
        val chroma = (1 - abs(2 * l - 1)) * s
        return DoubleArray(3) { l + chroma * (k[it] - 0.5) }
    }

    /** Chroma key (VID-11): the alpha kept for [rgb] (1 opaque) and the colour with the key's spill removed. */
    fun chromaKey(rgb: DoubleArray, key: DoubleArray, intensity: Double, edge: Double, spill: Double): Pair<Double, DoubleArray> {
        val y = luma(rgb[0], rgb[1], rgb[2])
        var cb = (rgb[2] - y) / 1.8556
        var cr = (rgb[0] - y) / 1.5748
        val ky = luma(key[0], key[1], key[2])
        val kcb = (key[2] - ky) / 1.8556
        val kcr = (key[0] - ky) / 1.5748
        val dist = hypot(cb - kcb, cr - kcr)
        val t = 0.03 + 0.35 * intensity
        val alpha = smoothstep(t, t + 0.005 + 0.2 * edge, dist)
        val klen = sqrt(kcb * kcb + kcr * kcr)
        if (spill > 0 && klen > 1e-4) {
            val ux = kcb / klen
            val uy = kcr / klen
            val p = cb * ux + cr * uy
            if (p > 0) { cb -= ux * p * spill; cr -= uy * p * spill }
        }
        val r = y + 1.5748 * cr
        val b = y + 1.8556 * cb
        val gg = (y - 0.2126 * r - 0.0722 * b) / 0.7152
        return alpha to doubleArrayOf(r.coerceIn(0.0, 1.0), gg.coerceIn(0.0, 1.0), b.coerceIn(0.0, 1.0))
    }
}
