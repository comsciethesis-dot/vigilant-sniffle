package com.vedit.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Automatic resolution class and frame rate of a new project (PRJ-01, Part D). */
class AutoFormatTest {
    private val original = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_30, original = true)

    @Test fun landscape1080p30() {
        val c = AutoFormat.forNewProject(original, listOf(video("v", 1920, 1080, 30.0)))
        assertEquals(Resolution(1920, 1080), c.settings.resolution)
        assertEquals(FrameRate.FPS_30, c.settings.frameRate)
        assertEquals(AspectRatio.LANDSCAPE_16_9, c.settings.aspectRatio)
        assertTrue(c.settings.originalAspect)
        assertEquals("v", c.fromMediaId)
    }

    @Test fun portraitPhoneVideoStoredPortrait() {
        val c = AutoFormat.forNewProject(original, listOf(video("v", 1080, 1920, 30.0)))
        assertEquals(Resolution(1080, 1920), c.settings.resolution)
        assertEquals(AspectRatio.PORTRAIT_9_16, c.settings.aspectRatio)
    }

    @Test fun rotatedVideoKeepsItsShortSideAndTurnsTheCanvas() {
        // Stored 1920×1080 with 90° rotation: shown portrait; the short side is still 1080.
        val c = AutoFormat.forNewProject(original, listOf(video("v", 1920, 1080, 29.97, rotation = 90)))
        assertEquals(Resolution(1080, 1920), c.settings.resolution)
        assertEquals(FrameRate.FPS_29_97, c.settings.frameRate)
    }

    @Test fun source720pGives720p() {
        val c = AutoFormat.forNewProject(original, listOf(video("v", 1280, 720, 25.0)))
        assertEquals(Resolution(1280, 720), c.settings.resolution)
        assertEquals(FrameRate.FPS_25, c.settings.frameRate)
    }

    @Test fun source4KGives2160p() {
        val c = AutoFormat.forNewProject(original, listOf(video("v", 3840, 2160, 60.0)))
        assertEquals(Resolution(3840, 2160), c.settings.resolution)
        assertEquals(FrameRate.FPS_60, c.settings.frameRate)
    }

    @Test fun ntscRatesSnapToTheirOwnPresets() {
        assertEquals(FrameRate.FPS_29_97, AutoFormat.nearestRate(29.97))
        assertEquals(FrameRate.FPS_29_97, AutoFormat.nearestRate(29.88)) // variable-rate phone clip average
        assertEquals(FrameRate.FPS_30, AutoFormat.nearestRate(30.02))
        assertEquals(FrameRate.FPS_59_94, AutoFormat.nearestRate(59.94))
        assertEquals(FrameRate.FPS_60, AutoFormat.nearestRate(60.0))
        assertEquals(FrameRate.FPS_60, AutoFormat.nearestRate(120.0)) // high-speed capture: the nearest preset
        assertEquals(FrameRate.FPS_23_976, AutoFormat.nearestRate(23.976))
        assertEquals(FrameRate.FPS_24, AutoFormat.nearestRate(24.0))
        assertNull(AutoFormat.nearestRate(null))
        assertNull(AutoFormat.nearestRate(0.0))
    }

    @Test fun shortSidesSnapToTheNearestClassTiesGoUp() {
        assertEquals(720, AutoFormat.shortSideClass(854, 480))
        assertEquals(1080, AutoFormat.shortSideClass(1920, 1088))
        assertEquals(1080, AutoFormat.shortSideClass(900, 1600)) // 900 is as far from 720 as from 1080
        assertEquals(1440, AutoFormat.shortSideClass(2560, 1440))
        assertEquals(1440, AutoFormat.shortSideClass(1600, 2000))
        assertEquals(2160, AutoFormat.shortSideClass(4096, 2160))
        assertEquals(2160, AutoFormat.shortSideClass(7680, 4320))
    }

    @Test fun photosOnlyGive1080p30() {
        val c = AutoFormat.forNewProject(original, listOf(photo("p", 4000, 3000), photo("q", 3000, 4000)))
        assertEquals(FrameRate.FPS_30, c.settings.frameRate)
        assertEquals(AspectRatio.STANDARD_4_3, c.settings.aspectRatio)
        assertEquals(Resolution(1440, 1080), c.settings.resolution)
        assertNull(c.fromMediaId)
    }

    @Test fun theFirstVideoDecidesEvenAfterAPhoto() {
        // Canvas shape from the first picture (the photo), size class and rate from the first video.
        val c = AutoFormat.forNewProject(original, listOf(photo("p", 1080, 1920), video("v", 3840, 2160, 24.0), video("w", 1280, 720, 60.0)))
        assertEquals(AspectRatio.PORTRAIT_9_16, c.settings.aspectRatio)
        assertEquals(Resolution(2160, 3840), c.settings.resolution)
        assertEquals(FrameRate.FPS_24, c.settings.frameRate)
        assertEquals("v", c.fromMediaId)
    }

    @Test fun unreportedRateFallsBackTo30() {
        val c = AutoFormat.forNewProject(original, listOf(video("v", 1920, 1080, null)))
        assertEquals(FrameRate.FPS_30, c.settings.frameRate)
        assertFalse(c.rateReported)
    }

    @Test fun aFixedDefaultAspectIsKept() {
        val square = ProjectSettings.of(AspectRatio.SQUARE_1_1, 1080, FrameRate.FPS_30)
        val c = AutoFormat.forNewProject(square, listOf(video("v", 1280, 720, 50.0)))
        assertEquals(Resolution(720, 720), c.settings.resolution)
        assertEquals(FrameRate.FPS_50, c.settings.frameRate)
        assertFalse(c.settings.originalAspect)
    }

    private fun video(id: String, w: Int, h: Int, fps: Double?, rotation: Int = 0) =
        item(id, MediaType.VIDEO, MediaMetadata(container = "MP4", durationUs = 5_000_000, width = w, height = h, frameRate = fps, rotationDegrees = rotation, sizeBytes = 1))

    private fun photo(id: String, w: Int, h: Int) =
        item(id, MediaType.IMAGE, MediaMetadata(container = "JPEG", width = w, height = h, sizeBytes = 1))

    private fun item(id: String, type: MediaType, m: MediaMetadata) =
        MediaItem(id, "content://x/$id", id, type, m, Fingerprint(1, m.durationUs, "a", "b"), 0)
}
