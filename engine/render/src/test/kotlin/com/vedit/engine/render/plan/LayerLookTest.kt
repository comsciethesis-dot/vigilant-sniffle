package com.vedit.engine.render.plan

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.visual.BackgroundKind
import com.vedit.core.model.visual.BlendMode
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.FitMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The frame plan honours each clip's look (VID-02..VID-08) when deciding what lower layers can be skipped. */
class LayerLookTest {
    private val canvas = Resolution(1920, 1080)
    private fun video(id: String, w: Int, h: Int, rotation: Int = 0) = MediaItem(
        id, "content://x/$id", "$id.mp4", MediaType.VIDEO,
        MediaMetadata(container = "MP4", durationUs = 10_000_000, width = w, height = h, rotationDegrees = rotation, sizeBytes = 1),
        Fingerprint(1, 10_000_000, "a", "b"), 0,
    )

    private val media = listOf(video("main", 1920, 1080), video("top", 1920, 1080), video("phone", 1920, 1080, rotation = 90)).associateBy { it.id }

    private fun plan(topVisual: ClipVisual, topMedia: String = "top"): FramePlan {
        val t = Timeline(listOf(
            Track("t2", TrackKind.VIDEO, "Video 2", listOf(Clip("c2", topMedia, ClipKind.VIDEO, 0, 1_000_000, 0, 10_000_000, visual = topVisual))),
            Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("c1", "main", ClipKind.VIDEO, 0, 1_000_000, 0, 10_000_000))),
        ))
        return FramePlanner.plan(t, media, canvas, 500_000)
    }

    @Test fun aFullOpaqueLayerHidesTheOneBelowButAnOverlayDoesNot() {
        assertEquals(listOf("c1"), plan(ClipVisual()).coveredClipIds)
        assertEquals(listOf("c1", "c2"), plan(ClipVisual(scale = 0.5)).layers.map { it.clipId })
        assertEquals(2, plan(ClipVisual(opacity = 0.6)).layers.size)
        assertEquals(2, plan(ClipVisual(blend = BlendMode.SCREEN)).layers.size)
        assertEquals(2, plan(ClipVisual(rotation = 10.0)).layers.size)
    }

    @Test fun aBackgroundOrAFillingPortraitHidesTheMainTrack() {
        // A portrait phone video fitted in 16:9 leaves bars; filled, or with a background, it covers everything.
        assertEquals(2, plan(ClipVisual(), "phone").layers.size)
        assertEquals(listOf("c1"), plan(ClipVisual(fit = FitMode.FILL), "phone").coveredClipIds)
        assertEquals(listOf("c1"), plan(ClipVisual(background = BackgroundKind.BLUR, scale = 0.3), "phone").coveredClipIds)
        val layer = plan(ClipVisual(scale = 0.5, x = 0.25), "phone").layers.last()
        val g = layer.geometry!!
        assertEquals(1440.0, g.centerX, 1e-9)
        assertTrue(g.height < 1080.0)
    }
}
