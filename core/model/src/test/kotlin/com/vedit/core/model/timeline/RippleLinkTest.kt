package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ripple edits keep linked clips together (TL-12, TL-20, TL-25), or refuse with the reason. */
class RippleLinkTest {
    /** Video 1: a photo at 0–125, then a 4 s video at 125–225; Audio 1: that video's sound at 125–225. */
    private fun photoThenVideo(): Timeline = Timeline().add(photo("p"), 0).add(videoWithSound("v", 4), 125)

    private fun Timeline.photoId() = clipsOn("Video 1").first().id

    @Test fun rippleDeleteMovesTheLinkedSoundOnATrackThatLostNothing() {
        val t = ClipEdits.rippleDelete(photoThenVideo(), fm25, listOf(photoThenVideo().photoId())).ok().valid()
        assertSpans(t, "Video 1", 0L to 100L)
        assertSpans(t, "Audio 1", 0L to 100L)
        assertEquals(t.clipsOn("Video 1").single().linkId, t.clipsOn("Audio 1").single().linkId)
    }

    @Test fun rippleTrimMovesTheLinkedSoundOfLaterClips() {
        var t = photoThenVideo()
        t = TrimEdits.trim(t, fm25, t.photoId(), ClipEdge.TAIL, f(150), ripple = true).ok().valid()
        assertSpans(t, "Video 1", 0L to 150L, 150L to 250L)
        assertSpans(t, "Audio 1", 150L to 250L)
        // Ripple head trim keeps the photo in place and pulls the video and its sound back.
        t = TrimEdits.trim(t, fm25, t.photoId(), ClipEdge.HEAD, f(50), ripple = true).ok().valid()
        assertSpans(t, "Video 1", 0L to 100L, 100L to 200L)
        assertSpans(t, "Audio 1", 100L to 200L)
    }

    @Test fun refusedWhenTheLinkedSoundWouldOverlapAClipThatStays() {
        val t = photoThenVideo().add(song("s", 3), 0) // a 75-frame song at the start of Audio 1
        assertSpans(t, "Audio 1", 0L to 75L, 125L to 225L)
        val reason = ClipEdits.rippleDelete(t, fm25, listOf(t.photoId())).refusal()
        assertTrue(reason, reason.contains("overlap other clips on \"Audio 1\""))
        val trim = TrimEdits.trim(t, fm25, t.photoId(), ClipEdge.TAIL, f(50), ripple = true).refusal()
        assertTrue(trim, trim.contains("overlap"))
        // Without ripple, the same edits are fine.
        ClipEdits.delete(t, listOf(t.photoId())).ok().valid()
    }

    @Test fun refusedWhenTheLinkedSoundIsOnALockedTrack() {
        var t = photoThenVideo()
        t = TrackEdits.setLocked(t, t.named("Audio 1").id, true).ok()
        assertTrue(ClipEdits.rippleDelete(t, fm25, listOf(t.photoId())).refusal().contains("\"Audio 1\" is locked"))
        assertTrue(TrimEdits.trim(t, fm25, t.photoId(), ClipEdge.TAIL, f(150), ripple = true).refusal().contains("\"Audio 1\" is locked"))
    }

    @Test fun refusedWhenLinkedClipsWouldMoveByDifferentAmounts() {
        // Video 1: photo 0–125, silent video 200–450. Audio 1: 2 s song 0–50, 3 s song 200–275. The two later clips are linked.
        var t = Timeline().add(photo("p"), 0).add(silentVideo("sv"), 200).add(song("s", 2), 0).add(song("t", 3), 200)
        val later = listOf(t.clipsOn("Video 1").last().id, t.clipsOn("Audio 1").last().id)
        t = ClipEdits.link(t, later).ok().valid()
        val first = listOf(t.photoId(), t.clipsOn("Audio 1").first().id)
        assertTrue(ClipEdits.rippleDelete(t, fm25, first).refusal().contains("different amounts"))
    }
}
