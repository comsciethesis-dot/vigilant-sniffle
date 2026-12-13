package com.vedit.core.model.effect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Effects Studio's descriptions (UI-07): every effect has a one-line description and each setting a phrase. */
class EffectDocsTest {
    @Test fun everySettingIsDescribedWithItsRangeAndDefault() {
        assertEquals("Strength: 0 to 100% (default 50%)", EffectDocs.describe(EffectSetting.Number("s", "Strength", 0.0, 100.0, 50.0)))
        assertEquals("Slant: -40 to 40° (default 10°)", EffectDocs.describe(EffectSetting.Number("a", "Slant", -40.0, 40.0, 10.0, unit = "°")))
        assertEquals("Angle: 0 to 360° (default 45°)", EffectDocs.describe(EffectSetting.Angle("a", "Angle", 45.0)))
        assertEquals("Colour: any colour (default #FF8000)", EffectDocs.describe(EffectSetting.Colour("c", "Colour", 0xFF8000)))
        assertEquals("Type: Mono, Colour (default Mono)", EffectDocs.describe(EffectSetting.Choice("t", "Type", listOf("Mono", "Colour"), 0)))
        assertEquals("Focus: a place on the picture (default the centre)", EffectDocs.describe(EffectSetting.Point("f", "Focus", 0.5, 0.5)))
        assertEquals("Light: a place on the picture (default 25% across, 30% down)", EffectDocs.describe(EffectSetting.Point("f", "Light", 0.25, 0.3)))
    }

    @Test fun every52EffectHasAOneLineDescriptionAndSettingsLine() {
        assertEquals(103, EffectRegistry.ALL.size)
        for (d in EffectRegistry.ALL) {
            assertTrue(d.id, d.description.isNotBlank() && '\n' !in d.description && d.description.endsWith("."))
            assertEquals(d.id, d.settings.size, EffectDocs.settingsLine(d).split(" · ").size)
        }
    }
}
