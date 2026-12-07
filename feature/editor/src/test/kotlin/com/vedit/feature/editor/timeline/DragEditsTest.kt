package com.vedit.feature.editor.timeline

import com.vedit.core.model.timeline.ClipEdge
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.PlayheadLimit
import com.vedit.core.model.timeline.Snapping
import com.vedit.core.model.timeline.TrackEdits
import com.vedit.core.model.timeline.TrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DragEditsTest {
    private val snapOn = SnapSettings(enabled = true, thresholdUs = 300_000, playheadUs = 12_000_000)
    private val snapOff = snapOn.copy(enabled = false)

    @Test fun moveCarriesLinkedSoundAndSnapsToThePlayhead() {
        val t = sample()
        val v = t.tracks[0].clips.first()
        // Dragged 1.91 s right: the clip's end (11.91 s) is within 0.3 s of the playhead at 12 s.
        val out = DragEdits.move(t, fm25, setOf(v.id), v.id, 1_910_000, null, snapOn)
        val moved = out.result.ok()
        assertEquals(Snapping.Target.Kind.PLAYHEAD, out.snappedTo?.kind)
        assertEquals(2_000_000L to 12_000_000L, moved.clip(v.id)!!.let { it.startUs to it.endUs })
        val a = moved.tracks[1].clips.single()
        assertEquals(2_000_000L, a.startUs)
        // Without snapping it stays where it was dropped (on a frame).
        val free = DragEdits.move(t, fm25, setOf(v.id), v.id, 1_910_000, null, snapOff)
        assertNull(free.snappedTo)
        assertEquals(1_920_000L, free.result.ok().clip(v.id)!!.startUs)
    }

    @Test fun moveOntoAnOccupiedSpotIsRefusedWhileDragging() {
        val t = sample()
        val v = t.tracks[0].clips.first()
        val out = DragEdits.move(t, fm25, setOf(v.id), v.id, 15_000_000, null, snapOff)
        assertTrue((out.result as EditResult.Rejected).reason.contains("overlap"))
    }

    @Test fun moveToATrackOfTheOtherKindKeepsTheTrack() {
        var t = sample()
        t = TrackEdits.add(t, TrackKind.VIDEO).ok() // new top video track
        val photo = t.tracks[1].clips.last()
        val audioTrack = t.tracksOf(TrackKind.AUDIO).single()
        val kept = DragEdits.move(t, fm25, setOf(photo.id), photo.id, 0, audioTrack.id, snapOff)
        assertEquals(t, kept.result.ok()) // no change: the drop target is ignored
        val up = DragEdits.move(t, fm25, setOf(photo.id), photo.id, 0, t.tracks[0].id, snapOff).result.ok()
        assertEquals(photo.id, up.tracks[0].clips.single().id)
    }

    @Test fun trimSnapsTheMovingEdgeAndRespectsRipple() {
        val t = sample()
        val v = t.tracks[0].clips.first()
        val snapped = DragEdits.trim(t, fm25, v.id, ClipEdge.TAIL, -2_100_000, ripple = false, snapOn.copy(playheadUs = 8_000_000))
        assertEquals(Snapping.Target.Kind.PLAYHEAD, snapped.snappedTo?.kind)
        assertEquals(8_000_000L, snapped.result.ok().clip(v.id)!!.endUs)
        // Ripple: the photo after it follows on the same track.
        val ripple = DragEdits.trim(t, fm25, v.id, ClipEdge.TAIL, -4_000_000, ripple = true, snapOff).result.ok()
        assertEquals(16_000_000L, ripple.tracks[0].clips.last().startUs)
    }

    /** Timeline end: dragging the last clip past the end extends the timeline, and the playhead may follow. */
    @Test fun draggingPastTheEndExtendsTheTimeline() {
        val t = sample()
        val end = t.durationUs
        assertEquals(end, PlayheadLimit.clamp(end + 5_000_000, t))
        val last = t.allClips().map { it.second }.filter { it.endUs == end }.first()
        val moved = DragEdits.move(t, fm25, setOf(last.id), last.id, 4_000_000, null, snapOff).result.ok()
        assertEquals(end + 4_000_000, moved.durationUs)
        assertEquals(end + 4_000_000, PlayheadLimit.clamp(Long.MAX_VALUE / 2, moved))
        assertEquals(0L, PlayheadLimit.clamp(-1, moved))
    }

    @Test fun lockedTrackRefusalReachesTheDrag() {
        var t = sample()
        t = TrackEdits.setLocked(t, t.tracks[1].id, true).ok()
        val v = t.tracks[0].clips.first()
        val out = DragEdits.trim(t, fm25, v.id, ClipEdge.HEAD, 1_000_000, ripple = false, snapOff)
        assertTrue((out.result as EditResult.Rejected).reason.contains("locked"))
    }
}
