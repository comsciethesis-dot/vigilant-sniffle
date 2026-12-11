package com.vedit.feature.editor.timeline

import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.TransitionEdits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** FX-08: a tappable transition button sits on each cut between touching pictures. */
class CutButtonTest {
    private val axis = TimeAxis(10_000_000, 50.0, 500f) // 0 s at x=0, 10 s at 500

    /** The sample video split at 4 s: a cut at x=200 on the main track. */
    private fun splitSample() = sample().let { t ->
        val video = t.tracksOf(TrackKind.VIDEO).first().clips.first()
        ClipEdits.split(t, fm25, 4_000_000, listOf(video.id)).ok()
    }

    @Test fun aTapOnTheCutHitsItsButtonUnlessANeighbourIsSelected() {
        val t = splitSample()
        val track = t.tracksOf(TrackKind.VIDEO).first()
        val (a, b) = track.clips
        val rows = TrackRows(t, 60f, 50f)
        val tester = TimelineHitTester(t, axis, rows, 30f, 0f, handleWidth = 24f, markerSlop = 20f, cutSlop = 14f)
        assertEquals(Hit.OnCut(track.id, a.id), tester.hit(205f, 60f, emptySet()))
        assertEquals("away from the cut it's the clip", Hit.OnClip(track.id, a.id, ClipZone.BODY), tester.hit(180f, 60f, emptySet()))
        // A selected neighbour keeps its trim handle there.
        assertEquals(Hit.OnClip(track.id, a.id, ClipZone.TAIL), tester.hit(205f, 60f, setOf(a.id)))
        assertEquals(Hit.OnClip(track.id, b.id, ClipZone.HEAD), tester.hit(205f, 60f, setOf(b.id)))
        // The photo at 20 s touches nothing, and the audio track has no buttons.
        assertEquals(listOf(a.id), CutButtons.of(track, emptySet()).map { it.fromClipId })
        assertTrue(CutButtons.of(t.tracksOf(TrackKind.AUDIO).first(), emptySet()).isEmpty())
    }

    @Test fun aCutWithATransitionIsMarkedSo() {
        var t = splitSample()
        val a = t.tracksOf(TrackKind.VIDEO).first().clips.first()
        assertFalse(CutButtons.of(t.tracksOf(TrackKind.VIDEO).first(), emptySet()).single().hasTransition)
        t = TransitionEdits.set(t, fm25, a.id, "wipe").ok()
        assertTrue(CutButtons.of(t.tracksOf(TrackKind.VIDEO).first(), emptySet()).single().hasTransition)
    }
}
