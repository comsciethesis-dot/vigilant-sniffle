package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** TXT-14: lasting text is shown for the whole video and stays so through later edits. */
class LastingTextTest {
    /** One edit as the project session applies it: the pure edit, then [LastingText.settle]. */
    private fun Timeline.edit(op: (Timeline) -> EditResult): Timeline = LastingText.settle(this, op(this).ok(), fm25).valid()

    private fun withText(atFrame: Long): Pair<Timeline, String> {
        val r = TextEdits.addText(sampleTimeline(), fm25, f(atFrame)).applied()
        return r.timeline.valid() to r.selection!!.single()
    }

    @Test fun turningOnStretchesTheTextOverTheWholeVideoAndOffKeepsIt() {
        val (t0, id) = withText(100)
        val end = t0.allClips().filter { it.second.id != id }.maxOf { it.second.endUs }
        val on = t0.edit { LastingText.setLasting(it, fm25, id, true) }
        val clip = on.clip(id)!!
        assertTrue(clip.lasting)
        assertEquals(0L, clip.startUs)
        assertEquals(end, clip.endUs)
        assertEquals("the video is not made longer", t0.durationUs, on.durationUs)
        val off = on.edit { LastingText.setLasting(it, fm25, id, false) }
        assertFalse(off.clip(id)!!.lasting)
        assertEquals(0L, off.clip(id)!!.startUs)
        assertEquals(end, off.clip(id)!!.endUs)
    }

    @Test fun lastingTextFollowsTheVideoWhenItGetsLongerOrShorter() {
        val (t0, id) = withText(0)
        var t = t0.edit { LastingText.setLasting(it, fm25, id, true) }
        // Longer: a photo added after everything else.
        t = t.edit { ClipPlacement.addMedia(it, fm25, photo("p9"), f(900)) }
        assertEquals(t.allClips().filter { it.second.id != id }.maxOf { it.second.endUs }, t.clip(id)!!.endUs)
        // Shorter: the song and the photo deleted.
        val later = t.allClips().filter { it.second.kind == ClipKind.AUDIO && it.second.mediaId == "a1" || it.second.kind == ClipKind.IMAGE }.map { it.second.id }.toList()
        t = t.edit { ClipEdits.delete(it, later) }
        assertEquals(f(500), t.clip(id)!!.endUs)
        assertEquals(0L, t.clip(id)!!.startUs)
        assertEquals(f(500), t.durationUs)
        // A text-only project keeps the last length when everything else is gone.
        val all = t.allClips().map { it.second.id }.toList().filter { it != id }
        t = t.edit { ClipEdits.delete(it, all) }
        assertEquals(f(500), t.clip(id)!!.endUs)
        assertTrue(t.clip(id)!!.lasting)
    }

    @Test fun keyframesAndAnimationStayWhereTheyAreOnTheTimeline() {
        val (t0, id) = withText(100)
        var t = t0.edit { KeyframeEdits.add(it, fm25, id, f(110)) }
        val before = t.clip(id)!!.keyframes.single()
        assertEquals(f(10), before.offsetUs)
        t = t.edit { LastingText.setLasting(it, fm25, id, true) }
        val after = t.clip(id)!!
        assertEquals("the keyframe is still at frame 110 of the video", f(110), after.startUs + after.keyframes.single().offsetUs)
    }

    @Test fun otherTextOnTheSameTrackIsNotCovered() {
        var t = TextEdits.addText(sampleTimeline(), fm25, f(0)).ok()
        t = TextEdits.addText(t, fm25, f(200), "Second").ok().valid()
        val track = t.tracks.first { it.kind == TrackKind.TEXT }
        assertEquals("both texts share one track", 2, track.clips.size)
        val id = track.clips.first().id
        val other = track.clips.last().id
        t = t.edit { LastingText.setLasting(it, fm25, id, true) }
        assertNotEquals("the lasting text has its own track", t.trackOf(id)!!.id, t.trackOf(other)!!.id)
        assertEquals(1, t.trackOf(id)!!.clips.size)
        assertEquals(f(200), t.clip(other)!!.startUs)
        val layers = t.tracks.map { it.id }
        assertEquals("it sits just above its old track", layers.indexOf(t.trackOf(other)!!.id) - 1, layers.indexOf(t.trackOf(id)!!.id))
    }

    @Test fun editingTheLastingClipsOwnTimesTurnsLastingOffAndPastedCopiesAreNormalText() {
        val (t0, id) = withText(100)
        var t = t0.edit { LastingText.setLasting(it, fm25, id, true) }
        // Restyling keeps it lasting.
        t = t.edit { TextEdits.setStyle(it, listOf(id)) { s -> s.copy(bold = true) } }
        assertTrue(t.clip(id)!!.lasting)
        // A trim is the owner's choice of times: lasting turns off and the trim stands.
        val trimmed = t.edit { TrimEdits.trim(it, fm25, id, ClipEdge.TAIL, f(300)) }
        assertFalse(trimmed.clip(id)!!.lasting)
        assertEquals(f(300), trimmed.clip(id)!!.endUs)
        // A split leaves two normal texts.
        val split = t.edit { ClipEdits.split(it, fm25, f(200), listOf(id)) }
        assertTrue(split.trackOf(id)!!.clips.none { it.lasting })
        assertEquals(2, split.trackOf(id)!!.clips.size)
        // A duplicate is a normal text.
        val dup = t.edit { ClipPlacement.duplicate(it, fm25, listOf(id)) }
        assertEquals(1, dup.allClips().count { it.second.lasting })
    }

    @Test fun onlyTextClipsCanLastAndLockedTracksRefuse() {
        val t = sampleTimeline()
        val video = t.tracks.first { it.kind == TrackKind.VIDEO }.clips.first().id
        assertTrue(LastingText.setLasting(t, fm25, video, true).refusal().contains("Only text clips"))
        val (t1, id) = withText(0)
        val locked = TrackEdits.setLocked(t1, t1.trackOf(id)!!.id, true).ok()
        assertTrue(LastingText.setLasting(locked, fm25, id, true).refusal().contains("locked"))
    }

    @Test fun aFrameRateChangeKeepsItFitted() {
        val (t0, id) = withText(100)
        val t = t0.edit { LastingText.setLasting(it, fm25, id, true) }
        val conformed = LastingText.settle(null, Conform.toFrameRate(t, fm25, fmNtsc).ok(), fmNtsc).valid(fmNtsc)
        val clip = conformed.clip(id)!!
        assertTrue(clip.lasting)
        assertEquals(0L, clip.startUs)
        assertEquals(LastingText.videoEndUs(conformed), clip.endUs)
    }
}
