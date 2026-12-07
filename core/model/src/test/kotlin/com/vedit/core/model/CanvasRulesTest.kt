package com.vedit.core.model

import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.UndoHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PRJ-01 / UI-05: the Original aspect ratio and the Aspect ratio tool. */
class CanvasRulesTest {
    private val fm = FrameMath(FrameRate.FPS_30)
    private val original = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_30, original = true)

    private fun item(id: String, type: MediaType, w: Int?, h: Int?, rotation: Int = 0) = MediaItem(
        id, "content://x/$id", "$id", type,
        MediaMetadata(container = "MP4", durationUs = if (type == MediaType.IMAGE) null else 10_000_000, width = w, height = h, rotationDegrees = rotation, sizeBytes = 1),
        Fingerprint(1, null, "a", "b"), 0,
    )

    private fun Timeline.add(item: MediaItem, atUs: Long): Timeline {
        val r = ClipPlacement.addMedia(this, fm, MediaSource(item.id, item.type, item.metadata.durationUs, false), atUs)
        return (r as EditResult.Applied).timeline
    }

    @Test fun rotatedPortraitPhoneVideoGivesNineBySixteen() {
        val phone = item("v", MediaType.VIDEO, 1920, 1080, rotation = 90)
        assertEquals(AspectRatio.PORTRAIT_9_16, CanvasRules.aspectOf(phone))
        assertEquals(AspectRatio.LANDSCAPE_16_9, CanvasRules.aspectOf(item("w", MediaType.VIDEO, 1920, 1080)))
        assertEquals(AspectRatio.LANDSCAPE_16_9, CanvasRules.aspectOf(item("odd", MediaType.VIDEO, 1920, 1088)))
        assertEquals(AspectRatio(3, 4), CanvasRules.aspectOf(item("p", MediaType.IMAGE, 4000, 3000, rotation = 270)))
        assertNull(CanvasRules.aspectOf(item("a", MediaType.AUDIO, null, null)))
    }

    @Test fun originalProjectTakesTheFirstPictureAddedAndKeepsItsResolutionClass() {
        val phone = item("v", MediaType.VIDEO, 1920, 1080, rotation = 90)
        val wide = item("w", MediaType.VIDEO, 3840, 2160)
        val song = item("s", MediaType.AUDIO, null, null)
        val media = listOf(phone, wide, song).associateBy { it.id }
        val empty = Timeline()

        // Sound alone doesn't decide the shape.
        val withSong = empty.add(song, 0)
        assertEquals(original, CanvasRules.afterEdit(original, empty, withSong, media))

        val first = withSong.add(phone, 0)
        val s1 = CanvasRules.afterEdit(original, withSong, first, media)
        assertEquals(AspectRatio.PORTRAIT_9_16, s1.aspectRatio)
        assertEquals(Resolution(1080, 1920), s1.resolution)
        assertTrue(s1.originalAspect)
        assertEquals(FrameRate.FPS_30, s1.frameRate)

        // A second, landscape video later doesn't change it.
        val second = first.add(wide, 20_000_000)
        assertEquals(s1, CanvasRules.afterEdit(s1, first, second, media))
    }

    @Test fun aChosenRatioWinsOverOriginal() {
        val fixed = ProjectSettings.of(AspectRatio.SQUARE_1_1, 1080, FrameRate.FPS_30)
        val phone = item("v", MediaType.VIDEO, 1920, 1080, rotation = 90)
        val t = Timeline().add(phone, 0)
        assertEquals(fixed, CanvasRules.afterEdit(fixed, Timeline(), t, mapOf("v" to phone)))
    }

    @Test fun aspectToolKeepsTheResolutionClassAndUndoes() {
        val phone = item("v", MediaType.VIDEO, 1920, 1080, rotation = 90)
        val media = mapOf("v" to phone)
        val t = Timeline().add(phone, 0)
        val start = ProjectSettings.DEFAULT
        val nine = CanvasRules.choose(start, AspectRatio.PORTRAIT_9_16, t, media)
        assertEquals(Resolution(1080, 1920), nine.resolution)
        assertFalse(nine.originalAspect)
        assertEquals(Resolution(1080, 1080), CanvasRules.choose(start, AspectRatio.SQUARE_1_1, t, media).resolution)
        assertEquals(Resolution(1080, 1350), CanvasRules.choose(start, AspectRatio.PORTRAIT_4_5, t, media).resolution)
        assertEquals(Resolution(2520, 1080), CanvasRules.choose(start, AspectRatio.CINEMA_21_9, t, media).resolution)
        val orig = CanvasRules.choose(nine.withAspect(AspectRatio.LANDSCAPE_16_9), null, t, media)
        assertEquals(AspectRatio.PORTRAIT_9_16, orig.aspectRatio)
        assertTrue(orig.originalAspect)

        // One undo step brings back the previous canvas with the same timeline.
        val h = UndoHistory(ProjectState(t, start)).record(ProjectState(t, nine))
        assertEquals(start, h.undo().present.settings)
        assertEquals(nine, h.undo().redo().present.settings)
    }
}
