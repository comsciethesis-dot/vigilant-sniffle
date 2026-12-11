package com.vedit.engine.render.plan

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.TransitionEdits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FX-08: a split of one video plays each side's own frames, and preview playback holds one side of a transition
 * still when the device can't decode both (two 4K 60 fps videos against a one-stream budget, as on the GT 50 Pro).
 */
class TransitionHoldTest {
    private val fm = FrameMath(FrameRate.FPS_30)
    private val canvas = Resolution(2160, 3840)
    private val budget = DecodeBudget(3840L * 2160 * 60, 4)

    private fun item(id: String, w: Int, h: Int, fps: Double) = MediaItem(
        id, "content://test/$id", "$id.mp4", MediaType.VIDEO,
        MediaMetadata(container = "MP4", durationUs = 10_000_000, width = w, height = h, frameRate = fps, sizeBytes = 1),
        Fingerprint(1, 10_000_000, id, id), 0,
    )

    private fun EditResult.ok(): Timeline = (this as EditResult.Applied).timeline

    /** One 10 s video split at 5 s, with a 2 s clock wipe on the cut. */
    private fun split(media: String): Timeline {
        var t = ClipPlacement.addMedia(Timeline(), fm, MediaSource(media, MediaType.VIDEO, 10_000_000, false), 0).ok()
        val clip = t.tracksOf(TrackKind.VIDEO).single().clips.single()
        t = ClipEdits.split(t, fm, 5_000_000, listOf(clip.id)).ok()
        val a = t.tracksOf(TrackKind.VIDEO).single().clips.first()
        t = TransitionEdits.set(t, fm, a.id, "clock_wipe").ok()
        return TransitionEdits.setDuration(t, fm, a.id, 2_000_000).ok()
    }

    @Test fun aSplitShowsTwoDifferentFramesAndItsIncomingDecoderOpensOnItsOwnFirstFrame() {
        val media = mapOf("v" to item("v", 1920, 1080, 30.0))
        val t = split("v")
        val mid = FramePlanner.plan(t, media, canvas, 4_500_000)
        val (a, b) = mid.layers
        assertEquals(4_250_000, a.sourceUs)
        assertEquals(5_250_000, b.sourceUs)
        val next = FramePlanner.upcoming(t, media, canvas, 3_500_000, 4_200_000).single()
        assertEquals("opens on the second half's first frame", 5_000_000, next.sourceUs)
    }

    @Test fun twoUhd60VideosHoldOneSideAtATimeAndNeverSeek() {
        val media = mapOf("v" to item("v", 2160, 3840, 60.0))
        val t = split("v")
        val before = FramePlanner.plan(t, media, canvas, 4_500_000).layers
        assertTrue("both sides playing need two 4K60 decodes", DecodeLoads.of(before).exceeds(budget))
        val held = TransitionHold.apply(before, 4_500_000)
        val (a, b) = held.layers
        assertEquals("the outgoing side plays on normally", 4_500_000, a.sourceUs)
        assertEquals("the incoming side holds its first frame", 5_000_000, b.sourceUs)
        assertEquals(setOf(b.clipId), held.heldClipIds)
        assertFalse(TransitionHold.load(held.layers, held.heldClipIds).exceeds(budget))

        val after = TransitionHold.apply(FramePlanner.plan(t, media, canvas, 5_500_000).layers, 5_500_000)
        assertEquals("the outgoing side holds its last frame", 4_999_999, after.layers[0].sourceUs)
        assertEquals("the incoming side plays on normally", 5_500_000, after.layers[1].sourceUs)
        assertEquals(setOf(after.layers[0].clipId), after.heldClipIds)

        val next = FramePlanner.upcoming(t, media, canvas, 3_500_000, 4_200_000).single()
        assertEquals(5_000_000, TransitionHold.prepareAt(t, next, media, budget).sourceUs)
    }

    @Test fun smallerVideosAreNeverHeldBecauseTheyFit() {
        val media = mapOf("v" to item("v", 1920, 1080, 30.0))
        val t = split("v")
        val layers = FramePlanner.plan(t, media, canvas, 4_500_000).layers
        assertFalse(DecodeLoads.of(layers).exceeds(budget))
        val next = FramePlanner.upcoming(t, media, canvas, 3_500_000, 4_200_000).single()
        assertEquals(next, TransitionHold.prepareAt(t, next, media, budget))
    }
}
