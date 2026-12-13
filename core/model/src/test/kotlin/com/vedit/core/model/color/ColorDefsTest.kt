package com.vedit.core.model.color

import com.vedit.core.model.effect.EffectRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The colour tools as effects (COL-01..COL-07, VID-11) and the built-in filters. */
class ColorDefsTest {
    @Test fun colourToolsAreKnownButNotInTheEffectsLibrary() {
        assertNotNull(EffectRegistry.byId(ColorDefs.ADJUST_ID))
        assertNotNull(EffectRegistry.byId(ColorDefs.CHROMA_ID))
        assertEquals(103, EffectRegistry.ALL.size)
        assertTrue(EffectRegistry.ALL.none { ColorDefs.isColorTool(it.id) })
        assertTrue(EffectRegistry.search("adjust").none { ColorDefs.isColorTool(it.id) })
    }

    @Test fun everyColourSettingHasAKeyAndDefaults() {
        val d = ColorDefs.ADJUST.defaults
        // 10 sliders, 24 HSL, 9 wheels, 4 curves × 8, LUT intensity, filter and its strength.
        assertEquals(10 + 24 + 9 + 32 + 1 + 1 + 1, d.size)
        assertEquals(0.0, d.getValue(ColorKeys.EXPOSURE), 0.0)
        assertEquals(50.0, d.getValue(ColorKeys.curveY(CurveChannel.BLUE, 2)), 0.0)
        assertTrue(ColorGrade.isNeutral(d))
    }

    @Test fun builtInFiltersSetOnlyRealSettingsAndChangeTheLook() {
        val d = ColorDefs.ADJUST.defaults
        assertTrue(ColorPresets.BUILT_IN.size >= 12)
        assertEquals(ColorPresets.BUILT_IN.size, ColorPresets.BUILT_IN.map { it.name }.toSet().size)
        for ((i, p) in ColorPresets.BUILT_IN.withIndex()) {
            for (k in p.values.keys) assertTrue("${p.name}: $k", k in d)
            val on = d + (ColorKeys.PRESET_KEY to (i + 1).toDouble())
            val g = ColorGrade.of(on)
            val c = ColorMath.apply(doubleArrayOf(0.7, 0.45, 0.3), g, g.curves.map { ToneCurve.table(it) })
            assertTrue("${p.name} changes a skin tone", c.zip(doubleArrayOf(0.7, 0.45, 0.3).toList()).any { (a, b) -> kotlin.math.abs(a - b) > 0.01 })
        }
    }

    @Test fun aFilterAddsOnTopOfTheSlidersScaledByItsStrength() {
        val vivid = ColorPresets.BUILT_IN.indexOfFirst { it.name == "Vivid" } + 1
        val v = ColorDefs.ADJUST.defaults + mapOf(ColorKeys.PRESET_KEY to vivid.toDouble(), ColorKeys.PRESET_AMOUNT to 50.0, ColorKeys.SATURATION to 10.0)
        assertEquals(10.0 + 35.0 * 0.5, ColorGrade.effective(v).getValue(ColorKeys.SATURATION), 1e-9)
        val full = v + (ColorKeys.PRESET_AMOUNT to 100.0) + (ColorKeys.SATURATION to 90.0)
        assertEquals("kept in range", 100.0, ColorGrade.effective(full).getValue(ColorKeys.SATURATION), 1e-9)
    }
}
