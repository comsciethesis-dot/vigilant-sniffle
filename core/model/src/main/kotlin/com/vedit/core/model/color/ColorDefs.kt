package com.vedit.core.model.color

import com.vedit.core.model.effect.EffectDef
import com.vedit.core.model.effect.EffectGroup
import com.vedit.core.model.effect.EffectSetting

/** The eight hue ranges of HSL (COL-03), CapCut's order, with their centre hue in degrees. */
enum class HueBand(val label: String, val key: String, val centre: Double) {
    RED("Red", "red", 0.0), ORANGE("Orange", "orange", 30.0), YELLOW("Yellow", "yellow", 60.0), GREEN("Green", "green", 120.0),
    AQUA("Aqua", "aqua", 180.0), BLUE("Blue", "blue", 240.0), PURPLE("Purple", "purple", 270.0), MAGENTA("Magenta", "magenta", 300.0),
}

/** The three colour wheels (COL-05). */
enum class Wheel(val label: String, val key: String) { LIFT("Lift", "lift"), GAMMA("Gamma", "gamma"), GAIN("Gain", "gain") }

/** The four curves (COL-04): the master curve (all channels), then red, green and blue. */
enum class CurveChannel(val label: String, val key: String) { MASTER("Master", "m"), RED("Red", "r"), GREEN("Green", "g"), BLUE("Blue", "b") }

/**
 * Storage keys of the colour settings (COL-01..COL-07). Every one is a number, so every one is keyframed like an
 * effect setting (KF-05), except the filter choice (`preset#`), which holds.
 */
object ColorKeys {
    const val EXPOSURE = "exposure"
    const val BRIGHTNESS = "brightness"
    const val CONTRAST = "contrast"
    const val SATURATION = "saturation"
    const val TEMPERATURE = "temperature"
    const val TINT = "tint"
    const val HIGHLIGHTS = "highlights"
    const val SHADOWS = "shadows"
    const val WHITES = "whites"
    const val BLACKS = "blacks"
    const val LUT_AMOUNT = "lut.amount"
    /** The built-in filter (COL-07): 0 = none, else 1 + its index in [ColorPresets.BUILT_IN]. */
    const val PRESET = "preset"
    const val PRESET_KEY = "preset#"
    const val PRESET_AMOUNT = "preset.amount"

    val BASIC: List<String> = listOf(EXPOSURE, BRIGHTNESS, CONTRAST, SATURATION, TEMPERATURE, TINT)
    val TONE: List<String> = listOf(HIGHLIGHTS, SHADOWS, WHITES, BLACKS)

    fun hue(b: HueBand) = "hsl.${b.key}.h"
    fun sat(b: HueBand) = "hsl.${b.key}.s"
    fun light(b: HueBand) = "hsl.${b.key}.l"
    fun wheelX(w: Wheel) = "${w.key}.x"
    fun wheelY(w: Wheel) = "${w.key}.y"
    fun wheelLuma(w: Wheel) = "${w.key}.l"

    /** Points of a curve: 0 and 4 are the ends (x fixed at 0 and 100), 1..3 move freely between them. */
    const val CURVE_POINTS = 5
    fun curveX(c: CurveChannel, i: Int) = "curve.${c.key}.$i.x"
    fun curveY(c: CurveChannel, i: Int) = "curve.${c.key}.$i.y"
    /** A curve point's resting place: the straight line, at 0, 25, 50, 75 and 100. */
    fun curveRest(i: Int): Double = i * 100.0 / (CURVE_POINTS - 1)
}

/**
 * The colour tools, stored as effect clips (DECISIONS.md 2026-12-11, "Colour as effect clips"): they sit on Effects
 * tracks, apply to all layers below, the main track or one layer, are keyframed, split and copied like effects, and
 * are drawn inside `Compositor.renderFrame` by their own shaders (`ColorRenderer`). They are not in the effects library.
 *
 * - [ADJUST] (`color`): the grade. Basic and tone sliders (COL-01, COL-02), HSL by hue range (COL-03), RGB curves
 *   (COL-04), lift/gamma/gain wheels (COL-05), a `.cube` LUT with its intensity (COL-06) and a built-in filter with
 *   its strength (COL-07).
 * - [CHROMA_KEY] (`chroma_key`): keys out a colour (VID-11).
 */
object ColorDefs {
    const val ADJUST_ID = "color"
    const val CHROMA_ID = "chroma_key"

    private fun signed(id: String, label: String) = EffectSetting.Number(id, label, -100.0, 100.0, 0.0, unit = "")

    private val adjustSettings: List<EffectSetting> = buildList {
        add(signed(ColorKeys.EXPOSURE, "Exposure"))
        add(signed(ColorKeys.BRIGHTNESS, "Brightness"))
        add(signed(ColorKeys.CONTRAST, "Contrast"))
        add(signed(ColorKeys.SATURATION, "Saturation"))
        add(signed(ColorKeys.TEMPERATURE, "Temperature"))
        add(signed(ColorKeys.TINT, "Tint"))
        add(signed(ColorKeys.HIGHLIGHTS, "Highlights"))
        add(signed(ColorKeys.SHADOWS, "Shadows"))
        add(signed(ColorKeys.WHITES, "Whites"))
        add(signed(ColorKeys.BLACKS, "Blacks"))
        for (b in HueBand.entries) {
            add(signed(ColorKeys.hue(b), "${b.label} hue"))
            add(signed(ColorKeys.sat(b), "${b.label} saturation"))
            add(signed(ColorKeys.light(b), "${b.label} lightness"))
        }
        for (w in Wheel.entries) {
            add(signed(ColorKeys.wheelX(w), "${w.label} colour X"))
            add(signed(ColorKeys.wheelY(w), "${w.label} colour Y"))
            add(signed(ColorKeys.wheelLuma(w), "${w.label} brightness"))
        }
        for (c in CurveChannel.entries) for (i in 0 until ColorKeys.CURVE_POINTS) {
            val rest = ColorKeys.curveRest(i)
            if (i in 1 until ColorKeys.CURVE_POINTS - 1) add(EffectSetting.Number(ColorKeys.curveX(c, i), "${c.label} point $i X", 0.0, 100.0, rest, unit = ""))
            add(EffectSetting.Number(ColorKeys.curveY(c, i), "${c.label} point $i Y", 0.0, 100.0, rest, unit = ""))
        }
        add(EffectSetting.Number(ColorKeys.LUT_AMOUNT, "LUT intensity", 0.0, 100.0, 100.0))
        add(EffectSetting.Choice(ColorKeys.PRESET, "Filter", listOf("None") + ColorPresets.BUILT_IN.map { it.name }, 0))
        add(EffectSetting.Number(ColorKeys.PRESET_AMOUNT, "Filter strength", 0.0, 100.0, 100.0))
    }

    val ADJUST = EffectDef(
        ADJUST_ID, "Adjust", EffectGroup.BASIC,
        "Colour grading: exposure, contrast, white balance, tones, HSL, curves, wheels, LUTs and filters.",
        adjustSettings, manySettings = true,
    ) { }

    const val KEY_COLOUR = "key"
    const val KEY_INTENSITY = "intensity"
    const val KEY_EDGE = "edge"
    const val KEY_SPILL = "spill"

    val CHROMA_KEY = EffectDef(
        CHROMA_ID, "Chroma key", EffectGroup.BASIC,
        "Makes one colour of the picture transparent (green or blue screen), so the layers below show through.",
        listOf(
            EffectSetting.Colour(KEY_COLOUR, "Key colour", 0x00FF00),
            EffectSetting.Number(KEY_INTENSITY, "Intensity", 0.0, 100.0, 40.0),
            EffectSetting.Number(KEY_EDGE, "Edge softness", 0.0, 100.0, 20.0),
            EffectSetting.Number(KEY_SPILL, "Spill removal", 0.0, 100.0, 50.0),
        ),
        manySettings = true,
    ) { }

    val ALL: List<EffectDef> = listOf(ADJUST, CHROMA_KEY)

    fun isColor(id: String?): Boolean = id == ADJUST_ID
    fun isChroma(id: String?): Boolean = id == CHROMA_ID
    /** Colour tools are drawn by `ColorRenderer`, not by effect passes. */
    fun isColorTool(id: String?): Boolean = id == ADJUST_ID || id == CHROMA_ID
}
