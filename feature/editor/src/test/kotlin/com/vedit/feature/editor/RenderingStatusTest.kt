package com.vedit.feature.editor

import com.vedit.core.model.perf.Heat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** PRV-10 rendering status label and the DEV-06 heat badge. */
class RenderingStatusTest {
    @Test fun labelNamesOnlyWhatDiffersFromNormal() {
        assertEquals("60 fps", RenderingStatus.label(true, 60, 1f, 0, 0))
        assertEquals("Paused", RenderingStatus.label(false, 0, 1f, 0, 0))
        assertEquals("48 fps · 75% size · 2 from proxies · 12 dropped", RenderingStatus.label(true, 48, 0.75f, 2, 12))
        assertEquals("Paused · 1 from proxy", RenderingStatus.label(false, 0, 1f, 1, 5))
        assertEquals("30 fps · 50% size", RenderingStatus.label(true, 30, 0.5f, 0, 0))
    }

    @Test fun heatBadge() {
        assertNull(RenderingStatus.heat(Heat.NORMAL))
        assertEquals("Phone warm · preview lowered", RenderingStatus.heat(Heat.WARM))
        assertEquals("Phone very hot · playback stopped", RenderingStatus.heat(Heat.CRITICAL))
    }
}
