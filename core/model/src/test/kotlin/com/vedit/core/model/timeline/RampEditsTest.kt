package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** VID-14: speed ramps keep the source a clip shows, its sound in step, and survive the usual edits. */
class RampEditsTest {
    /** A 10 s video with sound, 4 s long (100 frames), with a photo after it on the video track. */
    private fun base(): Pair<Timeline, Clip> {
        var t = Timeline().add(videoWithSound(), 0)
        val v = t.allClips().first { it.second.kind == ClipKind.VIDEO }.second
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(100)).ok()
        t = t.add(photo(), 100).valid()
        return t to t.clip(v.id)!!
    }

    private fun Timeline.sound(): Clip = allClips().map { it.second }.single { it.kind == ClipKind.AUDIO }

    @Test fun aRampKeepsTheSourceAndTheSoundInStep() {
        val (t, v) = base()
        val after = RampEdits.setRamp(t, fm25, v.id, SpeedRamp.MONTAGE).ok().valid()
        val r = after.clip(v.id)!!
        val s = after.sound()
        assertEquals(SpeedRamp.MONTAGE, r.speedCurve!!.ramp)
        assertEquals(100, r.speedPercent)
        assertEquals("the sound gets the same ramp and length", r.speedCurve to r.durationUs, s.speedCurve to s.durationUs)
        // Same source shown, to within a frame of source at the ramp's fastest (200%).
        assertTrue(kotlin.math.abs(r.sourceOffsetAt(r.durationUs) - 4_000_000) <= 2 * 40_000)
        // The photo moved with the change.
        val photo = after.allClips().map { it.second }.single { it.kind == ClipKind.IMAGE }
        assertEquals(r.endUs, photo.startUs)
        // Time runs at 200% at the start.
        assertEquals(r.sourceInUs + 80_000, r.sourceTimeAt(r.startUs + 40_000))
    }

    @Test fun editingAPointKeepsTheSource() {
        val (t, v) = base()
        var after = RampEdits.setRamp(t, fm25, v.id, SpeedRamp.FLASH_IN).ok().valid()
        val before = after.clip(v.id)!!
        after = RampEdits.setPoint(after, fm25, v.id, 0, 25).ok().valid()
        val r = after.clip(v.id)!!
        assertEquals(SpeedRamp.CUSTOM, r.speedCurve!!.ramp)
        assertEquals(25, r.speedCurve!!.startPercent)
        assertTrue("slower start, longer clip", r.durationUs > before.durationUs)
        assertTrue(kotlin.math.abs(r.sourceOffsetAt(r.durationUs) - 4_000_000) <= 2 * 40_000 * 4)
    }

    @Test fun addingAndRemovingPoints() {
        val (t, v) = base()
        var after = RampEdits.setRamp(t, fm25, v.id, SpeedRamp.JUMP_CUT).ok().valid()
        val r0 = after.clip(v.id)!!
        val n = r0.speedCurve!!.points.size
        after = RampEdits.addPoint(after, fm25, v.id, r0.startUs + r0.durationUs / 5).ok().valid()
        val r1 = after.clip(v.id)!!
        assertEquals(n + 1, r1.speedCurve!!.points.size)
        assertTrue("a new point changes nothing it shows", kotlin.math.abs(r1.durationUs - r0.durationUs) <= 40_000)
        assertTrue(RampEdits.removePoint(after, fm25, v.id, 0).refusal().contains("first point"))
        after = RampEdits.removePoint(after, fm25, v.id, 1).ok().valid()
        assertEquals(n, after.clip(v.id)!!.speedCurve!!.points.size)
        assertTrue(RampEdits.addPoint(after, fm25, v.id, f(1000)).refusal().contains("inside the clip"))
    }

    @Test fun backToAConstantSpeed() {
        val (t, v) = base()
        var after = RampEdits.setRamp(t, fm25, v.id, SpeedRamp.HERO).ok().valid()
        val shown = after.clip(v.id)!!.let { it.sourceOffsetAt(it.durationUs) }
        after = SpeedEdits.setSpeed(after, fm25, v.id, 100, true).ok().valid()
        val c = after.clip(v.id)!!
        assertNull(c.speedCurve)
        assertNull(after.sound().speedCurve)
        assertTrue(kotlin.math.abs(c.durationUs - shown) <= 20_000)
    }

    @Test fun splitAndHeadTrimFollowTheRamp() {
        val (t, v) = base()
        val ramped = RampEdits.setRamp(t, fm25, v.id, SpeedRamp.BULLET).ok().valid()
        val r = ramped.clip(v.id)!!
        val cut = fm25.timeOf(fm25.frameOf(r.startUs + r.durationUs / 3))
        val split = ClipEdits.split(ramped, fm25, cut, listOf(v.id)).ok().valid()
        val right = split.track(split.trackOf(v.id)!!.id)!!.clips.first { it.startUs == cut }
        val left = split.clip(v.id)!!
        for (x in listOf(cut, cut + 40_000, cut + 400_000, r.endUs - 40_000)) {
            assertTrue("$x", kotlin.math.abs(right.sourceTimeAt(x) - r.sourceTimeAt(x)) <= 2_000)
        }
        for (x in listOf(r.startUs, r.startUs + 40_000, cut - 40_000)) assertEquals(r.sourceTimeAt(x), left.sourceTimeAt(x))
        // Head trim of 10 frames: what's left still shows the same frames.
        val trimmed = TrimEdits.trim(ramped, fm25, v.id, ClipEdge.HEAD, r.startUs + f(10)).ok().valid().clip(v.id)!!
        for (x in listOf(f(10), f(20), f(50))) assertTrue("$x", kotlin.math.abs(trimmed.sourceTimeAt(x) - r.sourceTimeAt(x)) <= 2_000)
    }

    @Test fun aRampNearTheEndOfTheFileIsShortenedToFit() {
        var t = Timeline().add(videoWithSound(), 0)
        val v = t.allClips().first { it.second.kind == ClipKind.VIDEO }.second
        // The clip shows the last 2 s of the file; a ramp that starts slow can only show what the file has.
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.HEAD, f(200)).ok().valid()
        val after = RampEdits.setRamp(t, fm25, v.id, SpeedRamp.FLASH_OUT).ok().valid()
        val c = after.clip(v.id)!!
        assertTrue(c.sourceInUs + c.sourceNeedFor(c.durationUs) <= 10_000_000)
    }

    @Test fun stillsHaveNoRamp() {
        var t = Timeline().add(photo(), 0)
        val p = t.allClips().single().second
        assertTrue(RampEdits.setRamp(t, fm25, p.id, SpeedRamp.HERO).refusal().contains("photos"))
    }
}
