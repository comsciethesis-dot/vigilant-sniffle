package com.vedit.core.model.color

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Auto enhance (AI-14): gentle Adjust settings (temperature, tint, exposure, contrast, saturation) for a clip, chosen
 * from sample pixels of a few of its frames: a grey-world white balance in linear light, exposure that brings the
 * middle tone near [MID], contrast when the picture is flat, and a little saturation when it is dull. Each step only
 * acts outside a dead band, so a good picture is left nearly alone, and the result is checked with [ColorMath.apply],
 * the reference the renderer's shader follows, so the look reported is what preview and export show. Classic image
 * statistics, not a learned model. Pure.
 */
object AutoEnhance {
    private const val MID = 0.46
    /** Share of the measured colour cast that is removed: some warmth or coolness is usually wanted. */
    private const val BALANCE = 0.7

    data class Result(val values: Map<String, Double>, val before: Look, val after: Look)

    /** Graded samples: middle luma, 2nd..98th percentile luma spread, colour cast (RGB means' distance from grey, relative to their level), mean chroma, clipped share. */
    data class Look(val mid: Double, val spread: Double, val cast: Double, val chroma: Double, val clipped: Double)

    /** [rgb]: sample pixels as packed 0xRRGGBB, at most a few thousand. Null when there are too few to judge. */
    fun choose(rgb: IntArray): Result? {
        if (rgb.size < 64) return null
        val px = Array(rgb.size) { i -> doubleArrayOf((rgb[i] shr 16 and 0xFF) / 255.0, (rgb[i] shr 8 and 0xFF) / 255.0, (rgb[i] and 0xFF) / 255.0) }
        val v = linkedMapOf(ColorKeys.TEMPERATURE to 0.0, ColorKeys.TINT to 0.0, ColorKeys.EXPOSURE to 0.0, ColorKeys.CONTRAST to 0.0, ColorKeys.SATURATION to 0.0)
        val before = look(px, v)

        // White balance, grey world in linear light: red × (1 + 0.3t) = blue × (1 − 0.3t), then green × (1 − 0.25u) = their mean.
        val lin = DoubleArray(3)
        for (c in px) for (k in 0..2) lin[k] += ColorMath.toLinear(c[k])
        if (lin.all { it > 1e-6 } && before.cast > 0.06) {
            val t = ((lin[2] - lin[0]) / (0.3 * (lin[0] + lin[2])) * BALANCE).coerceIn(-0.6, 0.6)
            val r = lin[0] * (1 + 0.3 * t)
            val b = lin[2] * (1 - 0.3 * t)
            val u = ((1 - (r + b) / 2 / lin[1]) / 0.25 * BALANCE).coerceIn(-0.4, 0.4)
            v[ColorKeys.TEMPERATURE] = round(t * 100)
            v[ColorKeys.TINT] = round(u * 100)
        }

        // Exposure: the middle tone to MID, if it is outside 0.38..0.56. Exposure multiplies linear light by 2^(2e).
        val wb = look(px, v)
        if (wb.mid < 0.38 || wb.mid > 0.56) {
            val e = ln(ColorMath.toLinear(MID) / max(ColorMath.toLinear(wb.mid), 1e-4)) / ln(2.0) / 2
            v[ColorKeys.EXPOSURE] = round(e.coerceIn(-0.5, 0.5) * 100)
        }

        // Contrast: a flat picture (spread under 0.55) gets up to +30, as long as almost nothing clips.
        val ex = look(px, v)
        if (ex.spread < 0.55) {
            var best = 0.0
            var c = 2.0
            while (c <= 30.0) {
                val trial = LinkedHashMap(v).apply { put(ColorKeys.CONTRAST, c) }
                val l = look(px, trial)
                if (l.spread > 0.8 || l.clipped > ex.clipped + 0.015) break
                best = c
                c += 2.0
            }
            v[ColorKeys.CONTRAST] = best
        }

        // Saturation: a dull picture (mean chroma under 0.12) gets up to +20.
        val ct = look(px, v)
        if (ct.chroma < 0.12) v[ColorKeys.SATURATION] = round(min(0.2, (0.12 - ct.chroma) * 2.5) * 100)

        return Result(v.toMap(), before, look(px, v))
    }

    private fun round(x: Double) = x.roundToInt().toDouble()

    fun look(px: Array<DoubleArray>, v: Map<String, Double>): Look {
        val g = ColorGrade.of(v)
        val out = Array(px.size) { ColorMath.apply(px[it], g) }
        val y = DoubleArray(out.size) { ColorMath.luma(out[it][0], out[it][1], out[it][2]) }.sortedArray()
        fun q(p: Double) = y[((y.size - 1) * p).toInt()]
        var r = 0.0; var gg = 0.0; var b = 0.0; var ch = 0.0; var clip = 0
        for (c in out) {
            r += c[0]; gg += c[1]; b += c[2]
            ch += max(c[0], max(c[1], c[2])) - min(c[0], min(c[1], c[2]))
            if (c.any { it >= 0.995 } || c.all { it <= 0.005 }) clip++
        }
        val n = out.size.toDouble()
        r /= n; gg /= n; b /= n
        val m = (r + gg + b) / 3
        return Look(q(0.5), q(0.98) - q(0.02), sqrt((r - m).pow(2) + (gg - m).pow(2) + (b - m).pow(2)) / max(m, 1e-3), ch / n, clip / n)
    }

    /** True when [r] changes something worth an undo step. */
    fun changes(r: Result): Boolean = r.values.values.any { abs(it) >= 1 }
}
