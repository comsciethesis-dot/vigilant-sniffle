package com.vedit.core.model.transition

import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.TransitionEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.add
import com.vedit.core.model.timeline.fm25
import com.vedit.core.model.timeline.named
import com.vedit.core.model.timeline.ok
import com.vedit.core.model.timeline.videoWithSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** FX-09: the crossfade of the sound linked to a transition's two clips. */
class TransitionAudioTest {
    /** Two 10 s videos with sound, the first trimmed to its middle 4 s so it has footage on both sides. */
    private fun twoClips(): Timeline {
        var t = Timeline().add(videoWithSound("v1"), 0).add(videoWithSound("v2"), 250)
        return t
    }

    private fun audioOf(t: Timeline, linkOf: String) =
        t.tracks.filter { it.kind == TrackKind.AUDIO }.flatMap { it.clips }.first { it.linkId == t.clip(linkOf)!!.linkId }

    @Test fun noTransitionsLeavesTheTimelineAlone() {
        val t = twoClips()
        assertSame(t, TransitionAudio.apply(t))
    }

    @Test fun theOutgoingSoundRunsOnAndTheIncomingHoldsAtTheCutWhenItHasNoFootageBefore() {
        var t = twoClips()
        val (a, b) = t.named("Video 1").clips
        t = TransitionEdits.set(t, fm25, a.id, "crossfade").ok()
        t = TransitionEdits.setDuration(t, fm25, a.id, 1_000_000).ok()
        val mixed = TransitionAudio.apply(t)
        val aSound = audioOf(mixed, a.id)
        val bSound = audioOf(mixed, b.id)
        // a used 10 s of a 10 s file: nothing after it, so it ends at the cut and fades out over the first half.
        assertEquals(10_000_000, aSound.endUs)
        assertEquals(9_500_000L, aSound.crossfade!!.outStartUs)
        assertEquals(1.0, aSound.gainAt(9_499_000), 1e-9)
        assertEquals(0.0, aSound.gainAt(9_999_999), 1e-3)
        // b starts at its file's start: nothing before it, so it starts at the cut and fades in over the second half.
        assertEquals(10_000_000, bSound.startUs)
        assertEquals(0.0, bSound.gainAt(10_000_000), 1e-9)
        assertEquals(1.0, bSound.gainAt(10_500_000), 1e-9)
    }

    @Test fun withFootageOnBothSidesItIsAnEqualPowerCrossfade() {
        var t = twoClips()
        val (a, b) = t.named("Video 1").clips
        // Trim a's end back by 1 s and b's start forward by 1 s: footage on both sides of the cut.
        t = com.vedit.core.model.timeline.TrimEdits.trim(t, fm25, a.id, com.vedit.core.model.timeline.ClipEdge.TAIL, 9_000_000).ok()
        t = com.vedit.core.model.timeline.TrimEdits.trim(t, fm25, b.id, com.vedit.core.model.timeline.ClipEdge.HEAD, 11_000_000).ok()
        t = ClipEdits.move(t, fm25, listOf(b.id), b.id, 9_000_000).ok()
        t = TransitionEdits.set(t, fm25, a.id, "crossfade").ok()
        t = TransitionEdits.setDuration(t, fm25, a.id, 1_000_000).ok()
        val mixed = TransitionAudio.apply(t)
        val aSound = audioOf(mixed, a.id)
        val bSound = audioOf(mixed, b.id)
        assertEquals(9_500_000, aSound.endUs)
        assertEquals(8_500_000, bSound.startUs)
        assertEquals(500_000, bSound.sourceInUs)
        val mid = 9_000_000L
        assertEquals(1 / sqrt(2.0), aSound.gainAt(mid), 1e-6)
        assertEquals(1 / sqrt(2.0), bSound.gainAt(mid), 1e-6)
        for (us in 8_500_000L until 9_500_000L step 50_000) {
            val power = aSound.gainAt(us).let { it * it } + bSound.gainAt(us).let { it * it }
            assertEquals("even loudness at $us", 1.0, power, 1e-6)
        }
    }

    @Test fun theSoundCrossfadeCanBeTurnedOff() {
        var t = twoClips()
        val a = t.named("Video 1").clips.first()
        t = TransitionEdits.set(t, fm25, a.id, "crossfade").ok()
        t = TransitionEdits.setAudioCrossfade(t, a.id, false).ok()
        assertSame(t, TransitionAudio.apply(t))
        assertNull(audioOf(TransitionAudio.apply(t), a.id).crossfade)
        assertTrue(t.named("Video 1").transitions.single().let { !it.audioCrossfade })
    }
}
