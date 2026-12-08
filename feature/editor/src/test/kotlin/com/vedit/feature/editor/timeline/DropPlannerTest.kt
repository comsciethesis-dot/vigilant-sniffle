package com.vedit.feature.editor.timeline

import com.vedit.core.model.MediaType
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.DropTarget
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.MediaSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a lifted clip drops (M3 Part C) and where a keyframe diamond is hit (KF-06). Rows are 100 px. */
class DropPlannerTest {
    /** "Video 2" (overlay photo 2–7 s), main "Video 1" (video 0–10 s, photo 20–25 s), "Audio 1" (the video's sound). */
    private val t = ClipPlacement.addOverlay(sample(), fm25, MediaSource("o", MediaType.IMAGE, null, false), 2_000_000, 5_000_000).ok()
    private val rows = TrackRows(t, 100f, 100f)
    private val overlay = t.tracks[0].clips.single()
    private val video = t.tracks[1].clips.first()
    private val sound = t.tracks[2].clips.single()

    private fun target(clipId: String, y: Float, centerUs: Long = 5_000_000) = DropPlanner.target(t, rows, clipId, y, centerUs)

    @Test fun rowEdgesAreGapsAndTheMiddleIsTheRow() {
        assertEquals(DropTarget.NewTrack(0), target(video.id, 10f))
        assertEquals(DropTarget.Row(t.tracks[0].id), target(video.id, 50f))
        assertEquals(DropTarget.NewTrack(1), target(video.id, 90f))
        assertEquals(DropTarget.NewTrack(1), target(video.id, 110f))
        assertEquals("above every row: the top gap", DropTarget.NewTrack(0), target(overlay.id, -30f))
    }

    @Test fun theMainTrackIsAnInsertWithNoGapBelowIt() {
        // The video's middle past the photo's (22.5 s): after it.
        assertEquals(DropTarget.MainInsert(1), target(video.id, 150f, 23_000_000))
        assertEquals(DropTarget.MainInsert(0), target(video.id, 150f, 5_000_000))
        assertEquals("no new main track below it", DropTarget.MainInsert(0), target(video.id, 195f))
        assertEquals("over the audio rows a picture clip stays on the main track", DropTarget.MainInsert(0), target(video.id, 250f))
        // An overlay over the main track joins its sequence.
        assertEquals(DropTarget.MainInsert(0), target(overlay.id, 150f, 4_500_000))
    }

    @Test fun soundStaysAmongTheAudioTracks() {
        assertEquals(DropTarget.NewTrack(2), target(sound.id, 50f))
        assertEquals(DropTarget.Row(t.tracks[2].id), target(sound.id, 250f))
        assertEquals(DropTarget.NewTrack(3), target(sound.id, 295f))
        assertEquals(DropTarget.NewTrack(3), target(sound.id, 400f))
    }

    @Test fun droppingWhereTheClipWasCancels() {
        val snap = SnapSettings(false, 0, 0)
        val back = DropPlanner.plan(t, fm25, rows, overlay.id, 50f, overlay.startUs, snap)!!
        assertTrue(DropPlanner.cancels(t, back))
        val later = DropPlanner.plan(t, fm25, rows, overlay.id, 50f, overlay.startUs + 4_000_000, snap)!!
        assertFalse(DropPlanner.cancels(t, later))
        assertEquals(6_000_000L, later.outcome.result.ok().clip(overlay.id)!!.startUs)
        assertEquals("the main video back at its own place", true,
            DropPlanner.cancels(t, DropPlanner.plan(t, fm25, rows, video.id, 150f, video.startUs, snap)))
    }

    @Test fun keyframeDiamondsOfSelectedClipsWinInTheLowerHalfOfTheRow() {
        val k = KeyframeEdits.add(t, fm25, video.id, 4_000_000).ok()
        val axis = TimeAxis(playheadUs = 0, pxPerSecond = 100.0, centerX = 0f)
        val hits = TimelineHitTester(k, axis, TrackRows(k, 100f, 100f), 0f, 0f, 24f, 20f, 14f)
        assertEquals(Hit.OnKeyframe(k.tracks[1].id, video.id, 4_000_000), hits.hit(405f, 180f, setOf(video.id)))
        assertEquals("upper half: the clip", Hit.OnClip(k.tracks[1].id, video.id, ClipZone.BODY), hits.hit(405f, 120f, setOf(video.id)))
        assertEquals("not selected: the clip", Hit.OnClip(k.tracks[1].id, video.id, ClipZone.BODY), hits.hit(405f, 180f, emptySet()))
        assertEquals("too far: the clip", Hit.OnClip(k.tracks[1].id, video.id, ClipZone.BODY), hits.hit(420f, 180f, setOf(video.id)))
    }
}
