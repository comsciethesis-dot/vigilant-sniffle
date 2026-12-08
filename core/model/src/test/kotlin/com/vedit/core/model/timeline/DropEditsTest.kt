package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Timeline drag-and-drop (owner request, M3 Part C): gaps make layers, rows take clips, the main track is magnetic. */
class DropEditsTest {

    /**
     * Main track "Video 1": A = v1 (0–250, linked sound on "Audio 1"), B = v2 (250–500). Overlays: a photo on
     * "Video 2" (50–175) and another photo on "Video 3" (60–185), so "Video 3" is the front layer.
     */
    private fun layered(): Timeline {
        var t = Timeline().add(videoWithSound("v1"), 0).add(silentVideo("v2"), 250)
        t = ClipPlacement.addOverlay(t, fm25, photo("p1"), f(50)).ok()
        t = ClipPlacement.addOverlay(t, fm25, photo("p2"), f(60)).ok()
        return t.valid()
    }

    private fun Timeline.layerNames(): List<String> = tracks.filter { it.kind.isVisual }.map { it.name }
    private fun Timeline.onTrack(name: String) = named(name).clips.map { it.mediaId }

    @Test fun droppingIntoAGapCreatesALayerThereAndShiftsTheOthers() {
        val t = layered()
        assertEquals(listOf("Video 3", "Video 2", "Video 1"), t.layerNames())
        // A main-track clip dropped between Video 3 and Video 2: a new track at place 1, holding just it.
        val a = t.clipsOn("Video 1").first()
        val r = DropEdits.drop(t, fm25, a.id, DropTarget.NewTrack(1), a.startUs + f(300)).applied()
        val n = r.timeline.valid()
        assertEquals(setOf(a.id), r.selection)
        val layers = n.tracks.filter { it.kind.isVisual }
        assertEquals(4, layers.size)
        assertEquals(listOf(a.id), layers[1].clips.map { it.id })
        assertEquals(f(300), layers[1].clips.single().startUs)
        assertEquals(listOf("Video 3", "Video 2", "Video 1"), listOf(layers[0], layers[2], layers[3]).map { it.name })
        // Its linked sound moved by the same time and stayed on its track.
        val sound = n.clipsOn("Audio 1").single()
        assertEquals(a.linkId, sound.linkId)
        assertEquals(f(300), sound.startUs)
    }

    @Test fun aClipAloneOnItsTrackTakesTheTrackAlongAndLeavesNoEmptyTrack() {
        val t = layered()
        val top = t.clipsOn("Video 3").single()
        // Into the gap below Video 2 (place 2, just above the main track).
        val n = DropEdits.drop(t, fm25, top.id, DropTarget.NewTrack(2), top.startUs).ok().valid()
        assertEquals(listOf("Video 2", "Video 3", "Video 1"), n.layerNames())
        assertEquals(t.tracks.size, n.tracks.size)
        // Back into the gap it came from: nothing changes, which cancels the drop.
        assertSame(t, DropEdits.drop(t, fm25, top.id, DropTarget.NewTrack(0), top.startUs).applied().timeline)
        assertSame(t, DropEdits.drop(t, fm25, top.id, DropTarget.NewTrack(1), top.startUs).applied().timeline)
    }

    @Test fun droppingOntoARowWithSpaceMovesTheClipThereAndATakenSpotIsRefused() {
        val t = layered()
        val top = t.clipsOn("Video 3").single()
        // Video 2 is free from 175 on.
        val n = DropEdits.drop(t, fm25, top.id, DropTarget.Row(t.named("Video 2").id), f(200)).ok().valid()
        assertEquals(listOf("p1", "p2"), n.onTrack("Video 2"))
        assertTrue(n.clipsOn("Video 3").isEmpty())
        assertTrue(DropEdits.drop(t, fm25, top.id, DropTarget.Row(t.named("Video 2").id), f(60)).refusal().contains("overlap"))
        // A video clip can't go on an audio track.
        assertTrue(DropEdits.drop(t, fm25, top.id, DropTarget.Row(t.named("Audio 1").id), f(60)).refusal().contains("video tracks"))
    }

    @Test fun theMainTrackIsMagneticNoOverlapsNoHolesAndSoundFollows() {
        var t = layered()
        // A third main clip after a hole: C = photo at 600–675.
        t = ClipPlacement.addMedia(t, fm25, photo("p3"), f(600)).ok().valid()
        val (a, b, c) = t.clipsOn("Video 1")
        assertEquals(listOf("v1", "v2", "p3"), t.onTrack("Video 1"))
        // A dragged past B and C, inserted last.
        val n = DropEdits.drop(t, fm25, a.id, DropTarget.MainInsert(2), 0).ok().valid()
        assertEquals(listOf("v2", "p3", "v1"), n.onTrack("Video 1"))
        val spans = n.spans("Video 1")
        assertEquals(0L, spans.first().first)
        assertTrue("no holes or overlaps: $spans", spans.zipWithNext().all { (p, q) -> p.second == q.first })
        assertEquals(listOf(0L to 250L, 250L to (250L + fm25.frames(c)), (250L + fm25.frames(c)) to (500L + fm25.frames(c))), spans)
        // A's sound went with it.
        val sound = n.clipsOn("Audio 1").single()
        assertEquals(n.clip(a.id)!!.startUs, sound.startUs)
        assertEquals(n.clip(a.id)!!.endUs, sound.endUs)
        // Overlays don't move.
        assertEquals(t.named("Video 2"), n.named("Video 2"))
        // Dropping B back at its own place cancels.
        assertSame(t, DropEdits.drop(t, fm25, b.id, DropTarget.MainInsert(1), 0).applied().timeline)
    }

    @Test fun anOverlayCanBeInsertedIntoTheMainSequence() {
        val t = layered()
        val photoClip = t.clipsOn("Video 2").single()
        val n = DropEdits.drop(t, fm25, photoClip.id, DropTarget.MainInsert(1), 0).ok().valid()
        assertEquals(listOf("v1", "p1", "v2"), n.onTrack("Video 1"))
        assertEquals(listOf(0L to 250L, 250L to 375L, 375L to 625L), n.spans("Video 1"))
        assertTrue(n.clipsOn("Video 2").isEmpty())
    }

    @Test fun lockedTracksRefuseDrops() {
        val t = layered()
        val locked = TrackEdits.setLocked(t, t.named("Video 1").id, true).ok()
        val a = locked.clipsOn("Video 1").first()
        assertTrue(DropEdits.drop(locked, fm25, a.id, DropTarget.MainInsert(1), 0).refusal().contains("locked"))
        assertTrue(DropEdits.drop(locked, fm25, a.id, DropTarget.NewTrack(0), 0).refusal().contains("locked"))
    }
}
