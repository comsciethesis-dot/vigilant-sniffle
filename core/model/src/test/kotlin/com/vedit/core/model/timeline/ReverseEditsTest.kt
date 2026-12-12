package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** VID-15: a clip and its sound switch to a reversed copy showing the same footage back to front, and back again. */
class ReverseEditsTest {
    /** 10 s video with sound, head trimmed 2 s (50 frames), 3 s long. */
    private fun base(): Pair<Timeline, Clip> {
        var t = Timeline().add(videoWithSound(), 0)
        val v = t.allClips().first { it.second.kind == ClipKind.VIDEO }.second
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.HEAD, f(50)).ok()
        val c = t.clip(v.id)!!
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, c.startUs + f(75)).ok().valid()
        return t to t.clip(v.id)!!
    }

    @Test fun rangeCoversWhatTheClipShowsWithMargins() {
        val (_, v) = base()
        assertEquals(f(50) - ReverseEdits.MARGIN_US to f(50) + f(75) + ReverseEdits.MARGIN_US, ReverseEdits.sourceRange(v))
    }

    @Test fun theClipShowsTheSameFootageBackToFrontAndComesBack() {
        val (t, v) = base()
        val (from, until) = ReverseEdits.sourceRange(v)
        val rev = ReverseEdits.swap(t, fm25, v.id, "rev", from, until, until - from).ok().valid()
        val r = rev.clip(v.id)!!
        val sound = rev.allClips().map { it.second }.single { it.kind == ClipKind.AUDIO }
        assertEquals("rev", r.mediaId)
        assertEquals("the sound is reversed with it", "rev", sound.mediaId)
        assertEquals(r.sourceInUs, sound.sourceInUs)
        // Copy time x shows the original's until − x: the first frame is the original's last, and so on.
        for (k in listOf(0L, 10L, 40L, 74L)) {
            val shownOriginal = until - r.sourceTimeAt(r.startUs + f(k))
            val expected = v.sourceTimeAt(v.endUs - f(k)) // the instant just after frame (75 − k)'s start, seen backwards
            assertTrue("frame $k: $shownOriginal vs $expected", kotlin.math.abs(shownOriginal - expected) <= 1)
        }
        assertEquals(v.startUs to v.endUs, r.startUs to r.endUs)
        val back = ReverseEdits.swap(rev, fm25, v.id, v.mediaId, from, until, v.sourceDurationUs, toOriginal = true).ok().valid()
        assertEquals(v, back.clip(v.id))
    }

    @Test fun aRampIsMirrored() {
        val (t0, v0) = base()
        val t = RampEdits.setRamp(t0, fm25, v0.id, SpeedRamp.FLASH_IN).ok().valid()
        val v = t.clip(v0.id)!!
        val (from, until) = ReverseEdits.sourceRange(v)
        val r = ReverseEdits.swap(t, fm25, v.id, "rev", from, until, until - from).ok().valid().clip(v.id)!!
        assertEquals(v.endPercent, r.startPercent)
        assertEquals(v.startPercent, r.endPercent)
        val d = v.durationUs
        for (x in listOf(0L, d / 4, d / 2, d - 1)) {
            val a = until - r.sourceTimeAt(r.startUs + x)
            val b = v.sourceInUs + v.sourceNeedFor(d - x)
            assertTrue("$x: $a vs $b", kotlin.math.abs(a - b) <= 2)
        }
    }

    @Test fun aCopyThatDoesNotCoverTheClipIsRefused() {
        val (t, v) = base()
        assertTrue(ReverseEdits.swap(t, fm25, v.id, "rev", f(60), f(200), f(140)).refusal().contains("covers"))
        val p = Timeline().add(photo(), 0)
        assertTrue(ReverseEdits.swap(p, fm25, p.allClips().single().second.id, "rev", 0, 1, 1).refusal().contains("reversed"))
    }
}
