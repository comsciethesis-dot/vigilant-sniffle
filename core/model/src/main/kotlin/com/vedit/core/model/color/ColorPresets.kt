package com.vedit.core.model.color

/** One built-in filter (COL-07): the colour settings it sets, in their own units (see [ColorDefs.ADJUST]). */
class ColorPreset(val name: String, val values: Map<String, Double>)

/**
 * The built-in filters (COL-07), CapCut's "Filters": looks made from the grade's own settings, so they need no files and
 * look the same in preview and export. A filter is added on top of the clip's own settings, scaled by its strength
 * ([ColorGrade.effective]), so the sliders still work under it. Projects store a filter by its place in this list:
 * **only append to it**, never reorder or remove (a removed look would change old projects).
 */
object ColorPresets {
    private fun wheel(w: Wheel, hueDegrees: Double, amount: Double): Map<String, Double> {
        val a = Math.toRadians(hueDegrees)
        return mapOf(ColorKeys.wheelX(w) to Math.cos(a) * amount, ColorKeys.wheelY(w) to Math.sin(a) * amount)
    }

    val BUILT_IN: List<ColorPreset> = listOf(
        ColorPreset("Vivid", mapOf(ColorKeys.SATURATION to 35.0, ColorKeys.CONTRAST to 15.0, ColorKeys.HIGHLIGHTS to -10.0)),
        ColorPreset("Warm", mapOf(ColorKeys.TEMPERATURE to 40.0, ColorKeys.TINT to 6.0, ColorKeys.SATURATION to 8.0)),
        ColorPreset("Cool", mapOf(ColorKeys.TEMPERATURE to -40.0, ColorKeys.TINT to -6.0)),
        ColorPreset("Mono", mapOf(ColorKeys.SATURATION to -100.0, ColorKeys.CONTRAST to 15.0)),
        ColorPreset("Noir", mapOf(ColorKeys.SATURATION to -100.0, ColorKeys.CONTRAST to 45.0, ColorKeys.BLACKS to -25.0, ColorKeys.SHADOWS to -20.0)),
        ColorPreset("Fade", mapOf(ColorKeys.CONTRAST to -25.0, ColorKeys.BLACKS to 35.0, ColorKeys.SATURATION to -20.0)),
        ColorPreset("Teal & Orange", wheel(Wheel.LIFT, 190.0, 30.0) + wheel(Wheel.GAIN, 30.0, 25.0) + mapOf(ColorKeys.SATURATION to 12.0, ColorKeys.CONTRAST to 10.0)),
        ColorPreset("Vintage", mapOf(ColorKeys.curveY(CurveChannel.MASTER, 0) to 14.0, ColorKeys.curveY(CurveChannel.MASTER, 4) to 90.0,
            ColorKeys.TEMPERATURE to 18.0, ColorKeys.SATURATION to -25.0, ColorKeys.curveY(CurveChannel.BLUE, 0) to 12.0)),
        ColorPreset("Cinematic", wheel(Wheel.LIFT, 200.0, 18.0) + mapOf(ColorKeys.CONTRAST to 20.0, ColorKeys.SATURATION to -12.0, ColorKeys.HIGHLIGHTS to -25.0)),
        ColorPreset("Pastel", mapOf(ColorKeys.CONTRAST to -22.0, ColorKeys.SATURATION to -25.0, ColorKeys.BRIGHTNESS to 18.0, ColorKeys.WHITES to 10.0)),
        ColorPreset("Sunset", mapOf(ColorKeys.TEMPERATURE to 45.0, ColorKeys.TINT to 15.0, ColorKeys.sat(HueBand.ORANGE) to 25.0, ColorKeys.sat(HueBand.RED) to 15.0)),
        ColorPreset("Forest", mapOf(ColorKeys.sat(HueBand.GREEN) to 30.0, ColorKeys.light(HueBand.GREEN) to -15.0, ColorKeys.hue(HueBand.YELLOW) to 25.0, ColorKeys.CONTRAST to 8.0)),
        ColorPreset("Matte", mapOf(ColorKeys.curveY(CurveChannel.MASTER, 0) to 16.0, ColorKeys.curveY(CurveChannel.MASTER, 4) to 94.0, ColorKeys.CONTRAST to 10.0)),
        ColorPreset("Neon", mapOf(ColorKeys.TEMPERATURE to -25.0, ColorKeys.TINT to 30.0, ColorKeys.CONTRAST to 20.0, ColorKeys.SATURATION to 25.0)),
    )

    /** The filter stored as [index] (`preset#`): 0 is none, 1 the first built-in filter. */
    fun byIndex(index: Int): ColorPreset? = BUILT_IN.getOrNull(index - 1)
}
