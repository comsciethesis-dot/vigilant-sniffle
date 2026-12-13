package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI-06: a video clip shows its own cut-out; only its picture changes. */
class CutoutEditsTest {
    private fun trimmedVideo(): Pair<Timeline, Clip> {
        // 10 s video with sound, head trimmed by 2 s (50 frames), 3 s long, at 1.5x.
        var t = Timeline().add(videoWithSound(), 0)
        val v = t.allClips().first { it.second.kind == ClipKind.VIDEO }.second
        t = t.copy(tracks = t.tracks.map { tr -> tr.copy(clips = tr.clips.map { c ->
            if (c.id == v.id) c.copy(sourceInUs = f(50), endUs = f(75), speedPercent = 150) else if (c.linkId == v.linkId) c.copy(sourceInUs = f(50), endUs = f(75), speedPercent = 150) else c
        }) })
        return t to t.clip(v.id)!!
    }

    @Test fun rangeCoversWhatTheClipShows() {
        val (_, v) = trimmedVideo()
        val (from, until) = CutoutEdits.sourceRange(v)
        assertEquals(f(50), from)
        assertEquals(f(50) + Speed.sourceSpanCeil(f(75), 150) + CutoutEdits.MARGIN_US, until)
    }

    @Test fun onlyThePictureChanges() {
        val (t, v) = trimmedVideo()
        val sound = t.allClips().map { it.second }.single { it.kind == ClipKind.AUDIO }
        // The cut-out's frame 0 is the source frame at 1.98 s; it lasts 4.6 s (the clip shows 4.5 s of source at 1.5x).
        val after = CutoutEdits.show(t, fm25, v.id, "cut", 1_980_000, 4_600_000).ok().valid()
        val shown = after.clip(v.id)!!
        assertEquals("cut", shown.mediaId)
        assertEquals(f(50) - 1_980_000, shown.sourceInUs)
        assertEquals(4_600_000L, shown.sourceDurationUs)
        assertEquals(v.copy(mediaId = "cut", sourceInUs = shown.sourceInUs, sourceDurationUs = 4_600_000), shown)
        assertEquals("the sound is untouched", sound, after.clip(sound.id))
        assertEquals(v.sourceTimeAt(f(10)) - 1_980_000, shown.sourceTimeAt(f(10)))
    }

    @Test fun aShortCutoutIsRefused() {
        val (t, v) = trimmedVideo()
        val why = CutoutEdits.show(t, fm25, v.id, "cut", f(50), 1_000_000).refusal()
        assertTrue(why, why.startsWith("The cut-out is too short"))
        assertTrue(CutoutEdits.show(t, fm25, v.id, "cut", f(51), 9_000_000).refusal().startsWith("The cut-out starts after"))
        // A whole frame late is still refused, even with the frame length given.
        assertTrue(CutoutEdits.show(t, fm25, v.id, "cut", f(51), 9_000_000, f(1)).refusal().startsWith("The cut-out starts after"))
    }

    /** The owner's phone clip (2026-12-13): its first frame is stamped just after 0, and Remove background was refused. */
    @Test fun aFirstFrameStampedJustAfterTheStartIsAccepted() {
        val t0 = Timeline().add(videoWithSound(), 0)
        val v = t0.allClips().first { it.second.kind == ClipKind.VIDEO }.second
        assertEquals(0L, v.sourceInUs)
        val refusedBefore = CutoutEdits.show(t0, fm25, v.id, "cut", 3_000, 10_200_000).refusal()
        assertTrue(refusedBefore, refusedBefore.startsWith("The cut-out starts after"))
        val shown = CutoutEdits.show(t0, fm25, v.id, "cut", 3_000, 10_200_000, f(1)).ok().valid().clip(v.id)!!
        assertEquals("cut", shown.mediaId)
        assertEquals(0L, shown.sourceInUs)
        // Same for a trimmed clip whose start falls between two source frames.
        val (t, tv) = trimmedVideo()
        val trimmed = CutoutEdits.show(t, fm25, tv.id, "cut", f(50) + 20_000, 4_600_000, f(1)).ok().valid().clip(tv.id)!!
        assertEquals(0L, trimmed.sourceInUs)
    }

    @Test fun forBodyEffectsTheClipKeepsItsWholePictureAndOnlyGainsTheMatte() {
        val (t, v) = trimmedVideo()
        val body = CutoutEdits.showForBody(t, fm25, v.id, "cut", 1_980_000, 4_600_000).ok().valid().clip(v.id)!!
        val plain = CutoutEdits.show(t, fm25, v.id, "cut", 1_980_000, 4_600_000).ok().valid().clip(v.id)!!
        assertTrue(body.bodyMatte)
        assertEquals(plain.copy(bodyMatte = true), body)
        // Removing the background afterwards shows the cut-out itself again.
        val t2 = CutoutEdits.showForBody(t, fm25, v.id, "cut", 1_980_000, 4_600_000).ok().valid()
        assertEquals(false, CutoutEdits.show(t2, fm25, v.id, "cut2", 0, 4_600_000).ok().valid().clip(v.id)!!.bodyMatte)
        assertTrue(CutoutEdits.showForBody(t, fm25, v.id, "cut", f(50), 1_000_000).refusal().startsWith("The cut-out is too short"))
    }

    /** FX-16: a tracked pose keeps pointing at the same moments when the clip switches to its cut-out. */
    @Test fun aTrackedPoseFollowsTheClipOntoItsCutout() {
        val (t0, v0) = trimmedVideo()
        val t = ClipEdits.mapClips(t0, setOf(v0.id)) { it.copy(pose = PoseRef("file:///p/pose.vpose", 0)) }
        val v = t.clip(v0.id)!!
        val shown = CutoutEdits.showForBody(t, fm25, v.id, "cut", 1_980_000, 4_600_000).ok().valid().clip(v.id)!!
        assertEquals(PoseRef("file:///p/pose.vpose", 1_980_000), shown.pose)
        // The same pose time at the same timeline time.
        assertEquals(v.sourceTimeAt(f(10)), shown.sourceTimeAt(f(10)) + shown.pose!!.offsetUs)
    }
}
