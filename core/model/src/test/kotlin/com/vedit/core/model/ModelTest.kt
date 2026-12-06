package com.vedit.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameRateTest {
    @Test fun labelsForNtscRates() {
        assertEquals("29.97", FrameRate.FPS_29_97.label)
        assertEquals("23.98", FrameRate.FPS_23_976.label)
        assertEquals("59.94", FrameRate.FPS_59_94.label)
        assertEquals("30", FrameRate.FPS_30.label)
    }

    @Test fun equivalenceIsRational() {
        assertTrue(FrameRate(60, 2).isEquivalentTo(FrameRate.FPS_30))
        assertFalse(FrameRate.FPS_29_97.isEquivalentTo(FrameRate.FPS_30))
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroDenominatorRejected() {
        FrameRate(30, 0)
    }
}

class ResolutionTest {
    @Test fun presetsProduceStandardSizes() {
        assertEquals(Resolution(1920, 1080), Resolution.forAspect(AspectRatio.LANDSCAPE_16_9, 1080))
        assertEquals(Resolution(1080, 1920), Resolution.forAspect(AspectRatio.PORTRAIT_9_16, 1080))
        assertEquals(Resolution(3840, 2160), Resolution.forAspect(AspectRatio.LANDSCAPE_16_9, 2160))
        assertEquals(Resolution(1280, 720), Resolution.forAspect(AspectRatio.LANDSCAPE_16_9, 720))
        assertEquals(Resolution(1080, 1350), Resolution.forAspect(AspectRatio.PORTRAIT_4_5, 1080))
        assertEquals(Resolution(1440, 1080), Resolution.forAspect(AspectRatio.STANDARD_4_3, 1080))
        assertEquals(Resolution(2520, 1080), Resolution.forAspect(AspectRatio.CINEMA_21_9, 1080))
        assertEquals(Resolution(1080, 1080), Resolution.forAspect(AspectRatio.SQUARE_1_1, 1080))
    }

    @Test fun allPresetCombinationsAreEven() {
        for (a in AspectRatio.PRESETS) for (s in Resolution.SHORT_SIDE_PRESETS) {
            val r = Resolution.forAspect(a, s)
            assertEquals(0, r.width % 2)
            assertEquals(0, r.height % 2)
            assertEquals(s, r.shortSide)
        }
    }
}

class FingerprintTest {
    private val base = Fingerprint(100, 5_000_000, "aa", "bb")

    @Test fun identicalMatches() = assertTrue(base.matches(base.copy()))

    @Test fun reportsEachDifference() {
        val other = Fingerprint(101, 6_000_000, "aa", "cc")
        val m = base.mismatches(other)
        assertEquals(3, m.size)
        assertTrue(m.contains(FingerprintMismatch.Size(100, 101)))
        assertTrue(m.contains(FingerprintMismatch.Duration(5_000_000, 6_000_000)))
        assertTrue(m.contains(FingerprintMismatch.Content))
    }
}

class FormattingTest {
    @Test fun durations() {
        assertEquals("0:05.0", Formatting.durationUs(5_000_000))
        assertEquals("2:03.4", Formatting.durationUs(123_456_789))
        assertEquals("1:02:03", Formatting.durationUs(3_723_000_000))
    }

    @Test fun bytes() {
        assertEquals("512 B", Formatting.bytes(512))
        assertEquals("1.5 MB", Formatting.bytes(1_572_864))
    }
}
