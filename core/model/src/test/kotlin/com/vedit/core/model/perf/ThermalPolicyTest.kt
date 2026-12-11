package com.vedit.core.model.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** DEV-06: heat levels from PowerManager's values and what each one changes. */
class ThermalPolicyTest {
    @Test fun statusAndForecastGiveTheHeat() {
        assertEquals(Heat.NORMAL, ThermalPolicy.heat(0, null))
        assertEquals(Heat.NORMAL, ThermalPolicy.heat(1, 0.5f))
        assertEquals("a forecast near throttling counts as warm", Heat.WARM, ThermalPolicy.heat(1, 0.96f))
        assertEquals("NaN forecast is ignored", Heat.NORMAL, ThermalPolicy.heat(0, Float.NaN))
        assertEquals(Heat.WARM, ThermalPolicy.heat(2, null))
        assertEquals(Heat.HOT, ThermalPolicy.heat(3, 0.1f))
        for (s in 4..6) assertEquals(Heat.CRITICAL, ThermalPolicy.heat(s, null))
    }

    @Test fun previewIsCappedAndJobsSlowOrPause() {
        assertEquals(1f, ThermalPolicy.previewScaleCap(Heat.NORMAL))
        assertEquals(0.75f, ThermalPolicy.previewScaleCap(Heat.WARM))
        assertEquals(0.5f, ThermalPolicy.previewScaleCap(Heat.HOT))
        assertEquals(0L, ThermalPolicy.restNanos(Heat.NORMAL, 40_000_000))
        assertEquals(10_000_000L, ThermalPolicy.restNanos(Heat.WARM, 40_000_000))
        assertEquals("hot: export pauses instead (ThermalGate)", 0L, ThermalPolicy.restNanos(Heat.HOT, 40_000_000))
        assertTrue(ThermalPolicy.stopsPlayback(Heat.CRITICAL))
        assertFalse(ThermalPolicy.stopsPlayback(Heat.HOT))
        assertNull(ThermalPolicy.message(Heat.NORMAL))
        Heat.entries.filter { it != Heat.NORMAL }.forEach { assertNotNull(ThermalPolicy.message(it)) }
    }

    @Test fun codecPreferenceNamesTheSettingOnlyWhenOff() {
        CodecPreference.hardware = true
        assertEquals("", CodecPreference.prefix())
        CodecPreference.hardware = false
        try {
            assertTrue(CodecPreference.prefix().contains("Hardware acceleration is off"))
        } finally {
            CodecPreference.hardware = true
        }
    }
}
