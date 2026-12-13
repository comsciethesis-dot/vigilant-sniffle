package com.vedit.engine.render.plan

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackEdits
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.TrimEdits
import com.vedit.core.model.timeline.ClipEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which clips are active at a time, in which order, and what hidden tracks and covering layers do (PRV-01). */
class FramePlanTest {
    private val fm = FrameMath(FrameRate.FPS_30)
    private val hd = Resolution(1920, 1080)
    private val vertical = Resolution(1080, 1920)

    private fun item(id: String, type: MediaType, w: Int?, h: Int?, container: String = "MP4", durationUs: Long? = 10_000_000, fps: Double? = 30.0, rotation: Int = 0) =
        MediaItem(
            id, "content://test/$id", "$id.${container.lowercase()}", type,
            MediaMetadata(container = container, durationUs = durationUs, width = w, height = h, frameRate = fps, rotationDegrees = rotation, sizeBytes = 1),
            Fingerprint(1, durationUs, id, id), 0,
        )

    private val base = item("base", MediaType.VIDEO, 1920, 1080)
    private val top = item("top", MediaType.VIDEO, 1920, 1080, durationUs = 5_000_000)
    private val logo = item("logo", MediaType.IMAGE, 400, 400, container = "PNG", durationUs = null, fps = null)
    private val music = item("music", MediaType.AUDIO, null, null, container = "MP3")
    private val media = listOf(base, top, logo, music).associateBy { it.id }

    private fun EditResult.ok(): Timeline = (this as EditResult.Applied).timeline
    private fun source(i: MediaItem) = MediaSource(i.id, i.type, i.metadata.durationUs, i.type != MediaType.IMAGE && i.type != MediaType.VIDEO)

    /** "base" 0–10 s on the lower track, "top" 2–7 s on a track above it, music 0–10 s. */
    private fun twoTracks(): Timeline {
        var t = ClipPlacement.addMedia(Timeline(), fm, source(base), 0).ok()
        t = ClipPlacement.addMedia(t, fm, source(top), 2_000_000).ok()
        t = ClipPlacement.addMedia(t, fm, source(music), 0).ok()
        return t
    }

    /** PRJ-23: a colour clip is an opaque, canvas-sized picture with no project media, drawn from its colour. */
    @Test fun aColourClipIsAnOpaqueCanvasSizedLayerThatHidesWhatIsBelow() {
        val orange = com.vedit.core.model.CanvasColor.rgb(255, 85, 0)
        var t = ClipPlacement.addMedia(Timeline(), fm, source(base), 0).ok()
        t = com.vedit.core.model.timeline.ColorClips.add(t, fm, orange, 0).ok()
        val colour = t.tracksOf(TrackKind.VIDEO).first().clips.single()
        val plan = FramePlanner.plan(t, media, vertical, 1_000_000)
        assertEquals("the colour covers the video below it, which is not decoded", listOf(colour.id), plan.layers.map { it.clipId })
        assertEquals(emptyList<LayerProblem>(), plan.problems)
        val layer = plan.layers.single()
        assertEquals(orange, layer.color)
        assertTrue(layer.opaque)
        assertEquals(1080 to 1920, layer.media.metadata.width to layer.media.metadata.height)
        assertTrue(layer.hidesBelow(vertical.width, vertical.height))
        // Made smaller, it no longer hides the video.
        val small = t.copy(tracks = t.tracks.map { tr -> tr.copy(clips = tr.clips.map { if (it.id == colour.id) it.copy(visual = it.visual.copy(scale = 0.5)) else it }) })
        assertEquals(2, FramePlanner.plan(small, media, vertical, 1_000_000).layers.size)
    }

    @Test fun activeClipsAndTrackOrder() {
        val t = twoTracks()
        assertEquals(listOf("Video 2", "Video 1"), t.tracksOf(TrackKind.VIDEO).map { it.name })
        val baseClip = t.tracks.single { it.name == "Video 1" }.clips.single()
        val topClip = t.tracks.single { it.name == "Video 2" }.clips.single()

        // Before "top" starts only the base shows; audio tracks never draw.
        assertEquals(listOf(baseClip.id), FramePlanner.plan(t, media, vertical, 1_000_000).layers.map { it.clipId })
        // While both are there, they are listed bottom to top: the upper track is drawn last, over the lower.
        val both = FramePlanner.plan(t, media, vertical, 3_000_000)
        assertEquals(listOf(baseClip.id, topClip.id), both.layers.map { it.clipId })
        assertEquals(listOf(1_000_000L, 3_000_000L), both.layers.map { it.sourceUs }.reversed())
        // A clip's end is exclusive: at 7 s exactly, "top" is gone.
        assertEquals(listOf(baseClip.id), FramePlanner.plan(t, media, vertical, 7_000_000).layers.map { it.clipId })
        assertEquals(listOf(topClip.id), FramePlanner.plan(t, media, vertical, 6_999_999).layers.map { it.clipId }.drop(1))
        // After everything: nothing, so the canvas is black.
        assertTrue(FramePlanner.plan(t, media, vertical, 10_000_000).layers.isEmpty())
    }

    @Test fun aFullCanvasOpaqueLayerHidesWhatIsBelowIt() {
        val t = twoTracks()
        // 16:9 video on a 16:9 canvas covers it, so the base is not decoded at all.
        val wide = FramePlanner.plan(t, media, hd, 3_000_000)
        assertEquals(listOf("top"), wide.layers.map { it.media.id })
        assertEquals(1, wide.coveredClipIds.size)
        // On a 9:16 canvas the same video is letterboxed, so the base shows around it.
        assertEquals(listOf("base", "top"), FramePlanner.plan(t, media, vertical, 3_000_000).layers.map { it.media.id })
    }

    @Test fun hiddenTracksAreSkipped() {
        var t = twoTracks()
        val upper = t.tracks.single { it.name == "Video 2" }
        t = TrackEdits.setHidden(t, upper.id, true).ok()
        assertEquals(listOf("base"), FramePlanner.plan(t, media, hd, 3_000_000).layers.map { it.media.id })
        val lower = t.tracks.single { it.name == "Video 1" }
        t = TrackEdits.setHidden(t, lower.id, true).ok()
        assertTrue(FramePlanner.plan(t, media, hd, 3_000_000).layers.isEmpty())
    }

    @Test fun transparentPhotosDoNotHideWhatIsBelow() {
        var t = ClipPlacement.addMedia(Timeline(), fm, source(base), 0).ok()
        t = ClipPlacement.addMedia(t, fm, source(logo), 0).ok()
        val plan = FramePlanner.plan(t, media, Resolution(1080, 1080), 1_000_000)
        assertEquals(listOf("base", "logo"), plan.layers.map { it.media.id })
        assertEquals(0L, plan.layers.last().sourceUs)
        assertFalse(plan.layers.last().opaque)
        // A square photo in a square canvas fills it.
        assertTrue(plan.layers.last().placement!!.coversCanvas(1080, 1080))
    }

    @Test fun missingAndUnplayableMediaAreReportedAndTheLayerBelowStillShows() {
        val t = twoTracks()
        val plan = FramePlanner.plan(t, media, hd, 3_000_000, unavailable = mapOf("top" to "No decoder for HEVC 8192×4320 on this device."))
        assertEquals(listOf("base"), plan.layers.map { it.media.id })
        assertEquals("No decoder for HEVC 8192×4320 on this device.", plan.problems.single().reason)
        val unknown = FramePlanner.plan(t, media - "top", hd, 3_000_000)
        assertEquals("Unknown media", unknown.problems.single().mediaName)
    }

    @Test fun rotatedVideoAndTrimmedSourceTime() {
        val phone = item("phone", MediaType.VIDEO, 1920, 1080, rotation = 90)
        var t = ClipPlacement.addMedia(Timeline(), fm, source(phone), 0).ok()
        val clip = t.allClips().single().second
        t = TrimEdits.trim(t, fm, clip.id, ClipEdge.HEAD, 1_000_000, false).ok()
        val layer = FramePlanner.plan(t, mapOf("phone" to phone), vertical, 2_000_000).layers.single()
        assertEquals(2_000_000L, layer.sourceUs) // trimmed 1 s off the head and moved nothing: source = timeline time
        assertEquals(90, layer.placement!!.rotationDegrees)
        assertTrue(layer.placement!!.coversCanvas(1080, 1920))
    }

    @Test fun upcomingClipsAreFoundForPreparingDecoders() {
        val t = twoTracks()
        val soon = FramePlanner.upcoming(t, media, hd, 1_500_000, 2_100_000)
        assertEquals(listOf("top"), soon.map { it.media.id })
        assertEquals(0L, soon.single().sourceUs)
        assertTrue(FramePlanner.upcoming(t, media, hd, 2_000_000, 3_000_000).isEmpty())
    }

    @Test fun decodeLoadAgainstTheMeasuredBudget() {
        val budget = DecodeBudget(3840L * 2160 * 60, 4)
        val uhd60 = item("uhd", MediaType.VIDEO, 3840, 2160, fps = 60.0)
        val hd30 = item("hd", MediaType.VIDEO, 1920, 1080, fps = 30.0)
        var t = ClipPlacement.addMedia(Timeline(), fm, source(uhd60), 0).ok()
        val one = FramePlanner.plan(t, mapOf("uhd" to uhd60, "hd" to hd30), vertical, 0).layers
        assertFalse(DecodeLoads.of(one).exceeds(budget))
        t = ClipPlacement.addMedia(t, fm, source(hd30), 0).ok()
        val two = FramePlanner.plan(t, mapOf("uhd" to uhd60, "hd" to hd30), vertical, 0).layers
        assertEquals(2, two.size)
        assertTrue(DecodeLoads.of(two).exceeds(budget))
        // Photos cost nothing once uploaded; a file with no frame rate counts as 30 fps.
        assertEquals(0L, DecodeLoads.of(FramePlanner.plan(ClipPlacement.addMedia(Timeline(), fm, source(logo), 0).ok(), media, hd, 0).layers).pixelsPerSecond)
    }
}
