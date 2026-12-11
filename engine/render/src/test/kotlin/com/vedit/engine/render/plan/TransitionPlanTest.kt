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
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.TransitionEdits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FX-08: during a transition both clips of the track are drawn, outgoing first, and nothing below is skipped. */
class TransitionPlanTest {
    private val fm = FrameMath(FrameRate.FPS_30)
    private val hd = Resolution(1920, 1080)

    private fun item(id: String) = MediaItem(
        id, "content://test/$id", "$id.mp4", MediaType.VIDEO,
        MediaMetadata(container = "MP4", durationUs = 4_000_000, width = 1920, height = 1080, frameRate = 30.0, sizeBytes = 1),
        Fingerprint(1, 4_000_000, id, id), 0,
    )

    private val media = listOf(item("a"), item("b"), item("under")).associateBy { it.id }

    private fun EditResult.ok(): Timeline = (this as EditResult.Applied).timeline

    /** "a" 0–4 s then "b" 4–8 s on the main track, with a 1 s crossfade. */
    private fun timeline(): Timeline {
        var t = ClipPlacement.addMedia(Timeline(), fm, MediaSource("a", MediaType.VIDEO, 4_000_000, false), 0).ok()
        t = ClipPlacement.addMedia(t, fm, MediaSource("b", MediaType.VIDEO, 4_000_000, false), 4_000_000).ok()
        val a = t.tracksOf(TrackKind.VIDEO).single().clips.first()
        t = TransitionEdits.set(t, fm, a.id, "crossfade").ok()
        return TransitionEdits.setDuration(t, fm, a.id, 1_000_000).ok()
    }

    @Test fun bothClipsAreLayersDuringTheTransition() {
        val t = timeline()
        val (a, b) = t.tracksOf(TrackKind.VIDEO).single().clips
        val before = FramePlanner.plan(t, media, hd, 3_400_000)
        assertEquals(listOf(a.id), before.layers.map { it.clipId })
        assertNull(before.layers.single().transition)

        val mid = FramePlanner.plan(t, media, hd, 3_600_000)
        assertEquals("outgoing first", listOf(a.id, b.id), mid.layers.map { it.clipId })
        assertEquals(listOf(false, true), mid.layers.map { it.transition!!.incoming })
        assertEquals(0.1, mid.layers[0].transition!!.active.linear, 1e-9)
        assertEquals("a plays on", 3_600_000, mid.layers[0].sourceUs)
        assertEquals("b has no footage before its start: its first frame holds", 0, mid.layers[1].sourceUs)

        val after = FramePlanner.plan(t, media, hd, 4_200_000)
        assertEquals(listOf(a.id, b.id), after.layers.map { it.clipId })
        assertEquals("a has no footage after its end: its last frame holds", 3_999_999, after.layers[0].sourceUs)
        assertEquals(200_000, after.layers[1].sourceUs)
        assertEquals(listOf(b.id), FramePlanner.plan(t, media, hd, 4_500_000).layers.map { it.clipId })
    }

    @Test fun aTransitionNeverHidesTheLayersBelowItsTrack() {
        var t = timeline()
        // Put a video track under the main one.
        t = ClipPlacement.addMedia(t, fm, MediaSource("under", MediaType.VIDEO, 4_000_000, false), 2_000_000).ok()
        val under = t.allClips().first { it.second.mediaId == "under" }.second
        val main = t.tracks.first { tr -> tr.transitions.isNotEmpty() }
        val upper = t.tracks.indexOf(main) < t.tracks.indexOfFirst { tr -> tr.clips.any { it.id == under.id } }
        val plan = FramePlanner.plan(t, media, hd, 4_000_000)
        if (upper) assertTrue("the lower clip is drawn under the transition", plan.layers.any { it.clipId == under.id })
        assertFalse(plan.layers.filter { it.transition != null }.any { it.hidesBelow(1920, 1080) })
    }

    @Test fun theIncomingClipIsPreparedWhenTheTransitionStarts() {
        val t = timeline()
        val b = t.tracksOf(TrackKind.VIDEO).single().clips[1]
        val soon = FramePlanner.upcoming(t, media, hd, 3_000_000, 3_600_000)
        assertEquals(listOf(b.id), soon.map { it.clipId })
    }
}
