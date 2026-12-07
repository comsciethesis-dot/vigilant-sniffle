package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveTest {
    @Test fun moveWithinTrackSnapsToFrameAndMovesLinkedSound() {
        var t = Timeline().add(videoWithSound("v1", 4), 0)
        val v = t.clipsOn("Video 1").single()
        t = ClipEdits.move(t, fm25, listOf(v.id), v.id, 1_010_000).ok().valid() // 25.25 frames → 25
        assertSpans(t, "Video 1", 25L to 125L)
        assertSpans(t, "Audio 1", 25L to 125L)
    }

    @Test fun moveBetweenTracksKeepsLinkedSoundOnItsTrack() {
        var t = Timeline().add(videoWithSound("v1", 4), 0)
        t = TrackEdits.add(t, TrackKind.VIDEO).ok()
        val v = t.clipsOn("Video 1").single()
        t = ClipEdits.move(t, fm25, listOf(v.id), v.id, f(50), t.named("Video 2").id).ok().valid()
        assertTrue(t.clipsOn("Video 1").isEmpty())
        assertSpans(t, "Video 2", 50L to 150L)
        assertSpans(t, "Audio 1", 50L to 150L)
    }

    @Test fun movingOntoAnOccupiedSpotIsRefusedAndChangesNothing() {
        val t = sampleTimeline()
        val v2 = t.clipsOn("Video 1").last()
        val reason = ClipEdits.move(t, fm25, listOf(v2.id), v2.id, f(200)).refusal()
        assertTrue(reason, reason.contains("overlap"))
        // The linked sound of v1 would also collide if v1 moved onto v2's spot.
        val v1 = t.clipsOn("Video 1").first()
        assertTrue(ClipEdits.move(t, fm25, listOf(v1.id), v1.id, f(300)).refusal().contains("overlap"))
    }

    @Test fun movingRightUpToANeighbourIsAllowed() {
        var t = Timeline().add(photo("p1"), 0).add(photo("p2"), 300)
        val p1 = t.clipsOn("Video 1").first()
        t = ClipEdits.move(t, fm25, listOf(p1.id), p1.id, f(175)).ok().valid()
        assertSpans(t, "Video 1", 175L to 300L, 300L to 425L)
    }

    @Test fun cannotMoveBeforeZero() {
        var t = Timeline().add(photo("p1"), 10).add(photo("p2"), 200)
        val ids = t.clipsOn("Video 1").map { it.id }
        t = ClipEdits.move(t, fm25, ids, ids[1], f(50)).ok().valid() // asks for −150 frames; clamped to −10
        assertSpans(t, "Video 1", 0L to 125L, 190L to 315L)
    }

    @Test fun unlinkedClipMovesAlone() {
        var t = Timeline().add(videoWithSound("v1", 4), 0)
        val v = t.clipsOn("Video 1").single()
        t = ClipEdits.unlink(t, listOf(v.id)).ok().valid()
        assertNull(t.clip(v.id)!!.linkId)
        t = ClipEdits.move(t, fm25, listOf(v.id), v.id, f(10)).ok().valid()
        assertSpans(t, "Video 1", 10L to 110L)
        assertSpans(t, "Audio 1", 0L to 100L)
    }

    @Test fun lockedSourceOrTargetTrackRefusesTheMove() {
        var t = Timeline().add(videoWithSound("v1", 4), 0)
        val v = t.clipsOn("Video 1").single()
        val locked = TrackEdits.setLocked(t, t.named("Audio 1").id, true).ok()
        assertTrue(ClipEdits.move(locked, fm25, listOf(v.id), v.id, f(10)).refusal().contains("\"Audio 1\" is locked"))
        t = TrackEdits.add(t, TrackKind.VIDEO).ok()
        t = TrackEdits.setLocked(t, t.named("Video 2").id, true).ok()
        assertTrue(ClipEdits.move(t, fm25, listOf(v.id), v.id, 0, t.named("Video 2").id).refusal().contains("\"Video 2\" is locked"))
    }

    @Test fun videoCannotGoOnAudioTrack() {
        val t = sampleTimeline()
        val v = t.clipsOn("Video 1").first()
        assertTrue(ClipEdits.move(t, fm25, listOf(v.id), v.id, 0, t.named("Audio 2").id).refusal().contains("video tracks"))
    }

    @Test fun moveWithoutChangeReturnsSameTimeline() {
        val t = sampleTimeline()
        val v = t.clipsOn("Video 1").first()
        assertSame(t, ClipEdits.move(t, fm25, listOf(v.id), v.id, 10_000).ok())
    }

    @Test fun multiSelectionMovesTogetherAcrossTracks() {
        var t = sampleTimeline()
        val v2 = t.clipsOn("Video 1").last()
        val songClip = t.clipsOn("Audio 2").single()
        t = ClipEdits.move(t, fm25, listOf(v2.id, songClip.id), v2.id, f(300)).ok().valid()
        assertSpans(t, "Video 1", 0L to 250L, 300L to 550L)
        assertSpans(t, "Audio 2", 150L to 900L)
    }
}

class SplitTest {
    @Test fun splitsSelectedClipAndItsLinkedSoundKeepingThemLinked() {
        var t = Timeline().add(videoWithSound("v1", 4), 0)
        val v = t.clipsOn("Video 1").single()
        t = ClipEdits.split(t, fm25, f(40), listOf(v.id)).ok().valid()
        assertSpans(t, "Video 1", 0L to 40L, 40L to 100L)
        assertSpans(t, "Audio 1", 0L to 40L, 40L to 100L)
        val (vl, vr) = t.clipsOn("Video 1")
        val (al, ar) = t.clipsOn("Audio 1")
        assertEquals(vl.linkId, al.linkId)
        assertEquals(vr.linkId, ar.linkId)
        assertNotEquals(vl.linkId, vr.linkId)
        assertEquals(f(40), vr.sourceInUs)
        assertEquals(v.id, vl.id)
    }

    @Test fun splittingExactlyAtAClipBoundaryIsRefused() {
        val t = sampleTimeline()
        val v1 = t.clipsOn("Video 1").first()
        assertTrue(ClipEdits.split(t, fm25, f(250), listOf(v1.id)).refusal().contains("exactly on a clip edge"))
        assertTrue(ClipEdits.split(t, fm25, f(0), listOf(v1.id)).refusal().contains("exactly on a clip edge"))
    }

    @Test fun withNothingSelectedSplitsEveryUnlockedClipUnderThePlayhead() {
        var t = sampleTimeline()
        t = TrackEdits.setLocked(t, t.named("Audio 2").id, true).ok()
        t = ClipEdits.split(t, fm25, f(200), emptyList()).ok().valid()
        assertSpans(t, "Video 1", 0L to 200L, 200L to 250L, 250L to 500L)
        assertSpans(t, "Audio 1", 0L to 200L, 200L to 250L)
        assertSpans(t, "Audio 2", 100L to 850L)
    }

    @Test fun splitOnLockedSelectionOrEmptySpotIsRefused() {
        var t = sampleTimeline()
        val v1 = t.clipsOn("Video 1").first()
        assertTrue(ClipEdits.split(t, fm25, f(900), emptyList()).refusal().contains("no clip under the playhead"))
        assertTrue(ClipEdits.split(t, fm25, f(400), listOf(v1.id)).refusal().contains("not over the selected clip"))
        t = TrackEdits.setLocked(t, t.named("Audio 1").id, true).ok()
        assertTrue(ClipEdits.split(t, fm25, f(100), listOf(v1.id)).refusal().contains("locked"))
    }

    @Test fun splitPointSnapsToAFrameAndSourceStaysInBounds() {
        var t = ClipPlacement.addMedia(Timeline(), fmNtsc, silentVideo("v", 3), 0).ok()
        val id = t.tracks.single().clips.single().id
        for (cut in listOf(1_234_567L, 2_000_001L, 2_500_000L, 2_900_000L)) {
            val target = t.allClips().first { (_, c) -> c.startUs < fmNtsc.snap(cut) && fmNtsc.snap(cut) < c.endUs }.second
            t = ClipEdits.split(t, fmNtsc, cut, listOf(target.id)).ok().valid(fmNtsc)
        }
        assertEquals(5, t.clipCount)
        // Pieces still cover the original clip without gaps.
        val pieces = t.tracks.single().clips
        pieces.zipWithNext().forEach { (a, b) -> assertEquals(a.endUs, b.startUs) }
        assertEquals(id, pieces.first().id)
    }

    @Test fun splitPhotoKeepsZeroSourceOffset() {
        var t = Timeline().add(photo(), 0)
        t = ClipEdits.split(t, fm25, f(60), emptyList()).ok().valid()
        assertTrue(t.clipsOn("Video 1").all { it.sourceInUs == 0L })
    }
}

class DeleteTest {
    @Test fun deleteRemovesLinkedSoundAndLeavesGap() {
        var t = sampleTimeline()
        val v1 = t.clipsOn("Video 1").first()
        t = ClipEdits.delete(t, listOf(v1.id)).ok().valid()
        assertSpans(t, "Video 1", 250L to 500L)
        assertTrue(t.clipsOn("Audio 1").isEmpty())
        assertSpans(t, "Audio 2", 100L to 850L)
    }

    @Test fun rippleDeleteClosesGapOnlyOnAffectedTracks() {
        var t = sampleTimeline()
        val v1 = t.clipsOn("Video 1").first()
        t = ClipEdits.rippleDelete(t, fm25, listOf(v1.id)).ok().valid()
        assertSpans(t, "Video 1", 0L to 250L) // v2 moved from 250 to 0
        assertTrue(t.clipsOn("Audio 1").isEmpty())
        assertSpans(t, "Audio 2", 100L to 850L) // clips on other tracks do not move
    }

    @Test fun rippleDeleteOfSeveralClipsOnOneTrack() {
        var t = Timeline().add(photo("a"), 0).add(photo("b"), 125).add(photo("c"), 300).add(photo("d"), 500)
        val ids = t.clipsOn("Video 1").map { it.id }
        t = ClipEdits.rippleDelete(t, fm25, listOf(ids[0], ids[2])).ok().valid()
        // b moves back by a (125); d moves back by a + c (250); the gaps between them stay.
        assertSpans(t, "Video 1", 0L to 125L, 250L to 375L)
    }

    @Test fun deleteOnLockedTrackIsRefusedIncludingLinkedSound() {
        var t = sampleTimeline()
        val v1 = t.clipsOn("Video 1").first()
        t = TrackEdits.setLocked(t, t.named("Audio 1").id, true).ok()
        assertTrue(ClipEdits.delete(t, listOf(v1.id)).refusal().contains("\"Audio 1\" is locked"))
        assertTrue(ClipEdits.rippleDelete(t, fm25, listOf(v1.id)).refusal().contains("locked"))
        assertTrue(ClipEdits.delete(t, emptyList()).refusal().contains("Select"))
    }
}

class LinkTest {
    @Test fun linkAndUnlink() {
        var t = Timeline().add(silentVideo("v", 2), 0).add(song("s", 2), 0)
        val v = t.clipsOn("Video 1").single()
        val s = t.clipsOn("Audio 1").single()
        assertTrue(ClipEdits.unlink(t, listOf(v.id)).refusal().contains("not linked"))
        assertTrue(ClipEdits.link(t, listOf(v.id)).refusal().contains("at least two"))
        t = ClipEdits.link(t, listOf(v.id, s.id)).ok().valid()
        assertEquals(t.clip(v.id)!!.linkId, t.clip(s.id)!!.linkId)
        assertEquals(setOf(v.id, s.id), t.withLinked(listOf(s.id)))
        t = ClipEdits.unlink(t, listOf(s.id)).ok().valid()
        assertNull(t.clip(v.id)!!.linkId)
        assertNull(t.clip(s.id)!!.linkId)
    }

    @Test fun deletingATrackUnlinksPartnersOnOtherTracks() {
        var t = Timeline().add(videoWithSound("v1", 2), 0)
        t = TrackEdits.delete(t, t.named("Audio 1").id).ok().valid()
        assertNull(t.clipsOn("Video 1").single().linkId)
    }
}
