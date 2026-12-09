package com.vedit.core.model.effect

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How an effect's settings are described to the owner (Effects Studio, UI-07, and docs/EFFECTS.md): each setting's
 * name, range and default in one short phrase. Pure, so the Studio and the docs say exactly the same thing.
 */
object EffectDocs {
    fun describe(s: EffectSetting): String = when (s) {
        is EffectSetting.Number -> "${s.label}: ${num(s.min)} to ${num(s.max)}${s.unit} (default ${num(s.default)}${s.unit})"
        is EffectSetting.Angle -> "${s.label}: 0 to 360° (default ${num(s.default)}°)"
        is EffectSetting.Colour -> "${s.label}: any colour (default #${"%06X".format(s.default and 0xFFFFFF)})"
        is EffectSetting.Choice -> "${s.label}: ${s.options.joinToString(", ")} (default ${s.options[s.default]})"
        is EffectSetting.Point -> "${s.label}: a place on the picture (default ${place(s.defaultX, s.defaultY)})"
    }

    /** Every setting of [def], one phrase each, joined with " · ". */
    fun settingsLine(def: EffectDef): String = def.settings.joinToString(" · ") { describe(it) }

    private fun place(x: Double, y: Double): String =
        if (abs(x - 0.5) < 1e-9 && abs(y - 0.5) < 1e-9) "the centre" else "${(x * 100).roundToInt()}% across, ${(y * 100).roundToInt()}% down"

    private fun num(v: Double): String = if (abs(v - Math.rint(v)) < 1e-9) "${Math.rint(v).toLong()}" else "%.1f".format(java.util.Locale.ROOT, v)
}
