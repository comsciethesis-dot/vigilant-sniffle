package com.vedit.core.model.color

import kotlin.math.roundToInt

/** A curve point, x and y in 0..1. */
data class CurvePoint(val x: Double, val y: Double)

/**
 * The grade of a colour clip at one moment (COL-01..COL-07), in working units: sliders −1..1, curve points and
 * amounts 0..1. Built from the clip's settings by [of], with the built-in filter already added ([effective]).
 * [ColorMath] and the GLSL in `:engine:render` (`ColorGlsl`) both read it, so the CPU reference and the GPU agree.
 */
class ColorGrade(
    val exposure: Double, val brightness: Double, val contrast: Double, val saturation: Double, val temperature: Double, val tint: Double,
    val highlights: Double, val shadows: Double, val whites: Double, val blacks: Double,
    /** Per [HueBand]: hue shift, saturation and lightness, −1..1. */
    val hue: DoubleArray, val sat: DoubleArray, val light: DoubleArray,
    /** Per [Wheel]: x, y (in the unit disc) and brightness, −1..1. */
    val wheelX: DoubleArray, val wheelY: DoubleArray, val wheelLuma: DoubleArray,
    /** Per [CurveChannel]: the points, sorted by x. */
    val curves: List<List<CurvePoint>>,
    val lutAmount: Double,
) {
    val usesLinear: Boolean get() = exposure != 0.0 || temperature != 0.0 || tint != 0.0
    val usesHsl: Boolean get() = hue.any { it != 0.0 } || sat.any { it != 0.0 } || light.any { it != 0.0 }
    val usesWheels: Boolean get() = wheelX.any { it != 0.0 } || wheelY.any { it != 0.0 } || wheelLuma.any { it != 0.0 }
    val usesCurves: Boolean get() = curves.any { c -> !ToneCurve.isIdentity(c) }

    companion object {
        /**
         * [values] (the clip's settings, every key of [ColorDefs.ADJUST]) with the chosen built-in filter added on top,
         * scaled by its strength: each setting the filter sets moves by `(filter value − default) × strength`, then is kept in
         * range. Without a filter, [values] in range.
         */
        fun effective(values: Map<String, Double>): Map<String, Double> {
            val def = ColorDefs.ADJUST
            val base = def.normalized(values)
            val preset = ColorPresets.byIndex((base[ColorKeys.PRESET_KEY] ?: 0.0).roundToInt()) ?: return base
            val amount = (base[ColorKeys.PRESET_AMOUNT] ?: 100.0) / 100.0
            if (amount == 0.0) return base
            val out = LinkedHashMap(base)
            for ((k, v) in preset.values) {
                val d = def.defaults[k] ?: continue
                out[k] = (out.getValue(k) + (v - d) * amount)
            }
            return def.normalized(out)
        }

        /** The grade of colour settings [values] ([effective] is applied here). */
        fun of(values: Map<String, Double>): ColorGrade {
            val v = effective(values)
            fun s(k: String) = (v[k] ?: 0.0) / 100.0
            val curves = CurveChannel.entries.map { c ->
                (0 until ColorKeys.CURVE_POINTS).map { i ->
                    val x = if (i == 0) 0.0 else if (i == ColorKeys.CURVE_POINTS - 1) 1.0 else s(ColorKeys.curveX(c, i))
                    CurvePoint(x, s(ColorKeys.curveY(c, i)))
                }.sortedBy { it.x }
            }
            return ColorGrade(
                s(ColorKeys.EXPOSURE), s(ColorKeys.BRIGHTNESS), s(ColorKeys.CONTRAST), s(ColorKeys.SATURATION), s(ColorKeys.TEMPERATURE), s(ColorKeys.TINT),
                s(ColorKeys.HIGHLIGHTS), s(ColorKeys.SHADOWS), s(ColorKeys.WHITES), s(ColorKeys.BLACKS),
                HueBand.entries.map { s(ColorKeys.hue(it)) }.toDoubleArray(),
                HueBand.entries.map { s(ColorKeys.sat(it)) }.toDoubleArray(),
                HueBand.entries.map { s(ColorKeys.light(it)) }.toDoubleArray(),
                Wheel.entries.map { s(ColorKeys.wheelX(it)) }.toDoubleArray(),
                Wheel.entries.map { s(ColorKeys.wheelY(it)) }.toDoubleArray(),
                Wheel.entries.map { s(ColorKeys.wheelLuma(it)) }.toDoubleArray(),
                curves,
                s(ColorKeys.LUT_AMOUNT),
            )
        }

        /** True when [values] change nothing apart from a LUT (all sliders, HSL, wheels and curves at rest, no filter). */
        fun isNeutral(values: Map<String, Double>): Boolean {
            val g = of(values)
            return ColorKeys.BASIC.all { (effective(values)[it] ?: 0.0) == 0.0 } && ColorKeys.TONE.all { (effective(values)[it] ?: 0.0) == 0.0 } &&
                !g.usesHsl && !g.usesWheels && !g.usesCurves
        }
    }
}
