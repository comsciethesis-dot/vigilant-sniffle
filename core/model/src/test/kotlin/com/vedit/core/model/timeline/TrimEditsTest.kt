package com.vedit.core.model.timeline

import com.vedit.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TrimEditsTest {
    /** A 10 s video with sound at frames 100–350, trimmed in to source 2 s–6 s, then a photo at 500. */
    private fun trimmed(): Timeline {
        var t = Timeline().add(videoWithSound("v1", 10), 0)
        val v = t.clipsOn("Video 1").single()
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.HEAD, f(50)).ok()
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(150)).ok()
        t = ClipEdits.move(t, fm25, listOf(v.id), v.id, f(100)).ok()
        return t.add(photo("p"), 500).valid()
    }

    @Test fun headAndTailTrimMoveSourceAndLinkedSound() {
        val t = trimmed()
        val v = t.clipsOn("Video 1").first()
        assertEquals(f(100) to f(200), v.startUs to v.endUs)
        assertEquals(f(50), v.sourceInUs)
        val a = t.clipsOn("Audio 1").single()
        assertEquals(v.startUs to v.endUs, a.startUs to a.endUs)
        assertEquals(v.sourceInUs, a.sourceInUs)
    }

    @Test fun trimmingHeadPastSourceStartIsClampedToTheSource() {
        var t = trimmed()
        val v = t.clipsOn("Video 1").first()
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.HEAD, f(0)).ok().valid() // asks for 100 frames back; only 50 exist
        val c = t.clip(v.id)!!
        assertEquals(f(50), c.startUs)
        assertEquals(0L, c.sourceInUs)
    }

    @Test fun trimmingTailPastSourceEndIsClampedToTheSource() {
        var t = trimmed()
        val v = t.clipsOn("Video 1").first()
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(480)).ok().valid() // source ends 200 frames after sourceIn
        val c = t.clip(v.id)!!
        assertEquals(f(300), c.endUs) // source 2 s + 8 s = 10 s
        assertEquals(c.endUs, t.clipsOn("Audio 1").single().endUs)
    }

    @Test fun trimNeverGoesBelowOneFrame() {
        var t = trimmed()
        val v = t.clipsOn("Video 1").first()
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(-40)).ok().valid()
        assertEquals(f(101), t.clip(v.id)!!.endUs)
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.HEAD, f(900)).ok().valid()
        assertEquals(f(100), t.clip(v.id)!!.startUs) // already one frame long
    }

    @Test fun trimStopsAtNeighboursOutsideRippleMode() {
        var t = trimmed()
        val photoClip = t.clipsOn("Video 1").last()
        t = TrimEdits.trim(t, fm25, photoClip.id, ClipEdge.HEAD, f(0)).ok().valid() // photo: no source limit; stops at the video
        assertEquals(f(200), t.clip(photoClip.id)!!.startUs)
        val v = t.clipsOn("Video 1").first()
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(260)).ok().valid() // stops at the photo
        assertEquals(f(200), t.clip(v.id)!!.endUs)
    }

    @Test fun rippleTailTrimMovesLaterClipsOnTheSameTracksOnly() {
        var t = trimmed().add(song("s", 30), 600) // goes to Audio 1 after the video's sound
        val v = t.clipsOn("Video 1").first()
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(150), ripple = true).ok().valid()
        assertSpans(t, "Video 1", 100L to 150L, 450L to 575L) // the photo keeps its 300-frame gap
        assertSpans(t, "Audio 1", 100L to 150L, 550L to 1300L)
        // Extending in ripple mode pushes later clips instead of stopping at them.
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(250), ripple = true).ok().valid()
        assertSpans(t, "Video 1", 100L to 250L, 550L to 675L)
    }

    @Test fun rippleHeadTrimKeepsPositionAndPullsLaterClips() {
        var t = trimmed()
        val v = t.clipsOn("Video 1").first()
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.HEAD, f(120), ripple = true).ok().valid()
        val c = t.clip(v.id)!!
        assertEquals(f(100) to f(180), c.startUs to c.endUs)
        assertEquals(f(70), c.sourceInUs)
        assertSpans(t, "Video 1", 100L to 180L, 480L to 605L)
    }

    @Test fun photosCanBeLengthenedFreely() {
        var t = Timeline().add(photo("p"), 0)
        val p = t.clipsOn("Video 1").single()
        t = TrimEdits.trim(t, fm25, p.id, ClipEdge.TAIL, f(10_000)).ok().valid()
        assertEquals(f(10_000), t.clip(p.id)!!.endUs)
        t = TrimEdits.setImageDuration(t, fm25, p.id, 2_000_000).ok().valid()
        assertEquals(f(50), t.clip(p.id)!!.endUs)
    }

    @Test fun setDurationIsOnlyForPhotos() {
        val t = sampleTimeline()
        val v = t.clipsOn("Video 1").first()
        assertTrue(TrimEdits.setImageDuration(t, fm25, v.id, 1_000_000).refusal().contains("Only photo and colour clips"))
    }

    @Test fun lockedLinkedTrackRefusesTrim() {
        var t = trimmed()
        t = TrackEdits.setLocked(t, t.named("Audio 1").id, true).ok()
        val v = t.clipsOn("Video 1").first()
        assertTrue(TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(120)).refusal().contains("\"Audio 1\" is locked"))
    }

    @Test fun trimToSameFrameIsANoOp() {
        val t = trimmed()
        val v = t.clipsOn("Video 1").first()
        assertSame(t, TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, v.endUs + 1000).ok())
    }

    @Test fun ntscTrimsKeepSourceBoundEverywhere() {
        val source = MediaSource("v", MediaType.VIDEO, 7_777_777, hasAudio = true)
        var t = ClipPlacement.addMedia(Timeline(), fmNtsc, source, fmNtsc.timeOf(3)).ok().valid(fmNtsc)
        val v = t.tracks.first().clips.single()
        for (target in listOf(0L, 5_000_000L, 1L, 9_000_000L, 2_345_678L)) {
            t = TrimEdits.trim(t, fmNtsc, v.id, ClipEdge.HEAD, target).ok().valid(fmNtsc)
            t = TrimEdits.trim(t, fmNtsc, v.id, ClipEdge.TAIL, target + 4_000_000).ok().valid(fmNtsc)
            for (shift in listOf(1L, 7L, 13L)) {
                val c = t.clip(v.id)!!
                t = ClipEdits.move(t, fmNtsc, listOf(v.id), v.id, fmNtsc.timeOf(fmNtsc.frameOf(c.startUs) + shift)).ok().valid(fmNtsc)
            }
        }
    }

    /** Found by the random-edit test: linked clips on the same track must not trim into each other. */
    @Test fun linkedClipsOnOneTrackStopAtEachOther() {
        var t = Timeline().add(photo("a"), 0).add(photo("b"), 200)
        val (a, b) = t.clipsOn("Video 1")
        t = ClipEdits.link(t, listOf(a.id, b.id)).ok()
        t = TrimEdits.trim(t, fm25, a.id, ClipEdge.TAIL, f(300)).ok().valid()
        assertSpans(t, "Video 1", 0L to 200L, 200L to 400L)
        assertTrue(TrimEdits.trim(t, fm25, a.id, ClipEdge.TAIL, f(300), ripple = true).refusal().contains("separate tracks"))
    }
}
