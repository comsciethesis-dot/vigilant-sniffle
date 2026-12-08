package com.vedit.core.model.timeline

import com.vedit.core.model.visual.ClipVisual
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** VID-07 overlays, TL-14 replace clip, VID-02..08 visual edits. */
class OverlayReplaceVisualTest {
    @Test fun overlayGoesOnTheNearestFreeTrackAboveTheMainTrackAtHalfScale() {
        var t = Timeline().add(videoWithSound("v1", 8), 0)
        t = ClipPlacement.addOverlay(t, fm25, photo("p1"), f(50)).ok().valid()
        assertEquals(listOf("Video 2", "Video 1"), t.tracksOf(TrackKind.VIDEO).map { it.name })
        val overlay = t.clipsOn("Video 2").single()
        assertEquals(f(50), overlay.startUs)
        assertEquals(ClipVisual(scale = 0.5), overlay.visual)
        // A second overlay at the same time goes on a new track; one later reuses Video 2.
        t = ClipPlacement.addOverlay(t, fm25, videoWithSound("v2", 2), f(60)).ok().valid()
        assertEquals(listOf("Video 3", "Video 2", "Video 1"), t.tracksOf(TrackKind.VIDEO).map { it.name })
        assertEquals(1, t.clipsOn("Video 3").size)
        assertEquals(2, t.tracksOf(TrackKind.AUDIO).sumOf { it.clips.size }) // its sound is linked, on an audio track
        t = ClipPlacement.addOverlay(t, fm25, photo("p2"), f(400)).ok().valid()
        assertEquals(2, t.clipsOn("Video 2").size)
    }

    @Test fun overlayOnAnEmptyTimelineKeepsAnEmptyMainTrackBelow() {
        val t = ClipPlacement.addOverlay(Timeline(), fm25, photo(), 0).ok().valid()
        assertEquals(listOf("Video 2", "Video 1"), t.tracksOf(TrackKind.VIDEO).map { it.name })
        assertTrue(t.clipsOn("Video 1").isEmpty())
    }

    @Test fun visualEditsChangeOnlyPictureClipsAndRespectLocks() {
        var t = Timeline().add(videoWithSound("v1", 4), 0)
        val ids = t.allClips().map { it.second.id }.toList()
        t = VisualEdits.setVisual(t, ids) { it.copy(opacity = 0.6, flipH = true) }.ok()
        assertEquals(0.6, t.clipsOn("Video 1").single().visual.opacity, 0.0)
        assertEquals(ClipVisual.DEFAULT, t.clipsOn("Audio 1").single().visual)
        t = VisualEdits.rotate90(t, ids).ok()
        assertEquals(90.0, t.clipsOn("Video 1").single().visual.rotation, 0.0)
        t = VisualEdits.rotate90(VisualEdits.rotate90(t, ids).ok(), ids).ok()
        assertEquals("unbounded, never wrapped (M3 Part C2)", 270.0, t.clipsOn("Video 1").single().visual.rotation, 0.0)
        t = VisualEdits.resetTransform(t, ids).ok()
        assertEquals(0.0, t.clipsOn("Video 1").single().visual.rotation, 0.0)
        assertTrue(t.clipsOn("Video 1").single().visual.flipH) // reset keeps the flip
        val locked = TrackEdits.setLocked(t, t.named("Video 1").id, true).ok()
        assertTrue(VisualEdits.setVisual(locked, ids) { it.copy(opacity = 0.1) }.refusal().contains("locked"))
        assertTrue(VisualEdits.setVisual(t, listOf(t.clipsOn("Audio 1").single().id)) { it }.refusal().contains("video, photo or text"))
    }

    @Test fun replaceKeepsPlaceLengthAndLookAndRefusesShortFiles() {
        var t = Timeline().add(videoWithSound("v1", 8), 0)
        val v = t.clipsOn("Video 1").single()
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(100)).ok()
        t = VisualEdits.setVisual(t, listOf(v.id)) { it.copy(scale = 0.4) }.ok()
        val r = ReplaceEdits.replace(t, fm25, v.id, videoWithSound("v9", 6)).ok().valid()
        val nv = r.clip(v.id)!!
        assertEquals("v9", nv.mediaId)
        assertEquals(0.4, nv.visual.scale, 0.0)
        assertSpans(r, "Video 1", 0L to 100L)
        assertEquals("v9", r.clipsOn("Audio 1").single().mediaId)
        // A silent replacement drops the old sound; a photo becomes a photo clip of the same length.
        assertTrue(ReplaceEdits.replace(t, fm25, v.id, silentVideo("v8", 6)).ok().valid().clipsOn("Audio 1").isEmpty())
        assertEquals(ClipKind.IMAGE, ReplaceEdits.replace(t, fm25, v.id, photo("p3")).ok().valid().clip(v.id)!!.kind)
        assertTrue(ReplaceEdits.replace(t, fm25, v.id, silentVideo("v7", 2)).refusal().contains("too short"))
    }
}
