package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackEditsTest {
    @Test fun addRenameReorderDelete() {
        var t = Timeline()
        t = TrackEdits.add(t, TrackKind.AUDIO).ok()
        t = TrackEdits.add(t, TrackKind.VIDEO).ok()
        t = TrackEdits.add(t, TrackKind.VIDEO).ok()
        t = TrackEdits.add(t, TrackKind.AUDIO).ok().valid()
        assertEquals(listOf("Video 2", "Video 1", "Audio 1", "Audio 2"), t.tracks.map { it.name })
        t = TrackEdits.rename(t, t.named("Video 2").id, "  Titles   overlay ").ok()
        assertEquals("Titles overlay", t.tracks[0].name)
        assertTrue(TrackEdits.rename(t, t.tracks[0].id, "   ").refusal().contains("Enter a track name"))
        t = TrackEdits.move(t, t.named("Video 1").id, up = true).ok().valid()
        assertEquals(listOf("Video 1", "Titles overlay", "Audio 1", "Audio 2"), t.tracks.map { it.name })
        assertTrue(TrackEdits.move(t, t.named("Video 1").id, up = true).refusal().contains("already the top layer"))
        assertTrue(TrackEdits.move(t, t.named("Titles overlay").id, up = false).refusal().contains("already the bottom layer"))
        assertTrue(TrackEdits.move(t, t.named("Audio 1").id, up = true).refusal().contains("top audio track"))
        t = TrackEdits.delete(t, t.named("Audio 1").id).ok().valid()
        assertEquals(listOf("Video 1", "Titles overlay", "Audio 2"), t.tracks.map { it.name })
        t = TrackEdits.add(t, TrackKind.AUDIO).ok()
        assertEquals("Audio 3", t.tracks.last().name) // names are never reused while the old one exists
    }

    @Test fun lockHideMute() {
        var t = sampleTimeline()
        val v = t.named("Video 1").id
        val a = t.named("Audio 1").id
        t = TrackEdits.setLocked(t, v, true).ok()
        t = TrackEdits.setHidden(t, v, true).ok()
        t = TrackEdits.setMuted(t, a, true).ok()
        assertTrue(t.named("Video 1").locked && t.named("Video 1").hidden && t.named("Audio 1").muted)
        assertTrue(TrackEdits.setHidden(t, a, true).refusal().contains("Only video, text and subtitle tracks"))
        // M4: a video track's mute silences its clips' sound (the main track's speaker); text has no sound.
        assertTrue(TrackEdits.setMuted(t, v, true).ok().named("Video 1").muted)
        val text = TrackEdits.add(t, TrackKind.TEXT).ok()
        assertTrue(TrackEdits.setMuted(text, text.tracks.first().id, true).refusal().contains("no sound"))
        assertTrue(TrackEdits.delete(t, v).refusal().contains("locked"))
        // Renaming and unlocking a locked track is allowed.
        t = TrackEdits.rename(t, v, "Main").ok()
        t = TrackEdits.setLocked(t, v, false).ok()
        assertTrue(!t.named("Main").locked)
    }

    @Test fun previewUsesTopmostVisibleVisualClip() {
        var t = Timeline().add(silentVideo("base", 10), 0).add(photo("over"), 50)
        assertEquals("over", t.topVisualClipAt(f(60))!!.mediaId)
        assertEquals("base", t.topVisualClipAt(f(10))!!.mediaId)
        t = TrackEdits.setHidden(t, t.named("Video 2").id, true).ok()
        assertEquals("base", t.topVisualClipAt(f(60))!!.mediaId)
        assertNull(t.topVisualClipAt(f(300)))
        assertEquals(f(250), t.durationUs)
    }
}

class MarkerEditsTest {
    @Test fun markersSnapAndStaySorted() {
        var t = Timeline()
        t = MarkerEdits.addMarker(t, fm25, 1_010_000, "Beat").ok()
        t = MarkerEdits.addMarker(t, fm25, f(3)).ok().valid()
        assertEquals(listOf(f(3), f(25)), t.markers.map { it.timeUs })
        assertTrue(MarkerEdits.addMarker(t, fm25, f(25)).refusal().contains("already a marker"))
        val beat = t.markers.last()
        t = MarkerEdits.renameMarker(t, beat.id, "Drop").ok()
        assertEquals("Drop", t.markers.last().label)
        t = MarkerEdits.removeMarker(t, beat.id).ok().valid()
        assertEquals(1, t.markers.size)
    }

    @Test fun inAndOutPoints() {
        var t = Timeline()
        t = MarkerEdits.setIn(t, fm25, f(10)).ok()
        assertTrue(MarkerEdits.setOut(t, fm25, f(10)).refusal().contains("after the in point"))
        t = MarkerEdits.setOut(t, fm25, f(50)).ok().valid()
        assertTrue(MarkerEdits.setIn(t, fm25, f(60)).refusal().contains("before the out point"))
        t = MarkerEdits.clearInOut(t).ok()
        assertNull(t.inUs)
        assertNull(t.outUs)
        assertTrue(MarkerEdits.clearInOut(t).refusal().contains("No in or out point"))
    }
}

class ConformTest {
    @Test fun changingFrameRateRealignsEverything() {
        var t = sampleTimeline()
        t = MarkerEdits.addMarker(t, fm25, f(33)).ok()
        val v1 = t.clipsOn("Video 1").first()
        t = ClipEdits.split(t, fm25, f(77), listOf(v1.id)).ok()
        val to = FrameMath(FrameRate.FPS_29_97)
        val conformed = Conform.toFrameRate(t, fm25, to).ok().valid(to)
        assertEquals(t.clipCount, conformed.clipCount)
        // Clips never overlap. A clip that used its source to the end may lose up to one frame to stay inside it.
        val main = conformed.clipsOn("Video 1")
        assertEquals(main[0].endUs, main[1].startUs)
        main.zipWithNext().forEach { (a, b) -> assertTrue(b.startUs >= a.endUs && to.frameOf(b.startUs) - to.frameOf(a.endUs) <= 1) }
        assertTrue(conformed.markers.all { to.isBoundary(it.timeUs) })
    }

    @Test fun clipShorterThanANewFrameRefusesTheChange() {
        val fm60 = FrameMath(FrameRate.FPS_60)
        var t = ClipPlacement.addMedia(Timeline(), fm60, photo(), 0).ok()
        val p = t.tracks.single().clips.single()
        t = TrimEdits.trim(t, fm60, p.id, ClipEdge.TAIL, fm60.timeOf(1)).ok()
        assertTrue(Conform.toFrameRate(t, fm60, fm25).refusal().contains("shorter than one frame"))
    }
}

class SnappingTest {
    private val t = sampleTimeline().let { MarkerEdits.addMarker(it, fm25, f(700)).ok() }

    @Test fun snapsToClipEdgesPlayheadAndMarkersWithinDistance() {
        val targets = Snapping.targets(t, playheadUs = f(400))
        val near = f(2) // 80 ms
        assertEquals(f(250), Snapping.snapPoint(f(251), targets, near, true).timeUs) // clip edge
        assertEquals(Snapping.Target.Kind.CLIP_EDGE, Snapping.snapPoint(f(251), targets, near, true).target!!.kind)
        assertEquals(f(400), Snapping.snapPoint(f(398), targets, near, true).timeUs) // playhead
        assertEquals(Snapping.Target.Kind.PLAYHEAD, Snapping.snapPoint(f(398), targets, near, true).target!!.kind)
        assertEquals(f(700), Snapping.snapPoint(f(701), targets, near, true).timeUs) // marker
        assertEquals(Snapping.Target.Kind.MARKER, Snapping.snapPoint(f(701), targets, near, true).target!!.kind)
    }

    @Test fun nothingSnapsOutsideTheDistance() {
        val targets = Snapping.targets(t, playheadUs = f(400))
        val r = Snapping.snapPoint(f(410), targets, f(2), true)
        assertEquals(f(410), r.timeUs)
        assertNull(r.target)
    }

    @Test fun nothingSnapsWithMagneticSnappingOff() {
        val targets = Snapping.targets(t, playheadUs = f(400))
        assertEquals(f(251), Snapping.snapPoint(f(251), targets, f(2), enabled = false).timeUs)
        assertEquals(f(399), Snapping.snapRange(f(399), f(100), targets, f(2), enabled = false).timeUs)
    }

    @Test fun movingRangeSnapsByWhicheverEdgeIsCloser() {
        val v2 = t.clipsOn("Video 1").last()
        val targets = Snapping.targets(t, playheadUs = f(400), excludeClipIds = setOf(v2.id))
        // Start 1 frame from the playhead, end 3 frames from the end of the song (850): start wins.
        assertEquals(f(400), Snapping.snapRange(f(401), f(452), targets, f(4), true).timeUs)
        // End 1 frame before the marker at 700: the range moves so its end lands on it.
        assertEquals(f(450), Snapping.snapRange(f(449), f(250), targets, f(4), true).timeUs)
        // The moving clip's own edges are not targets.
        assertTrue(targets.none { it.timeUs == f(500) })
    }
}
