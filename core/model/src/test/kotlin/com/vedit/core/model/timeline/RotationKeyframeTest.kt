package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.visual.ClipVisual
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * M3 Part C2: unbounded rotation in keyframes, and the half-frame rule that caused the owner's rotation loss.
 * The overlay is a photo on "Video 2" at frames 50–175 (25 fps, 40 000 µs a frame), with keyframes at its first
 * frame (scale 0.5) and 75 frames later (scale 0.2), like the owner's 00:00 and 00:03 keyframes.
 */
class RotationKeyframeTest {
    private val fm: FrameMath = fm25

    private fun animated(): Pair<Timeline, String> {
        val t0 = Timeline().add(videoWithSound("v1"), 0)
        val r = ClipPlacement.addOverlay(t0, fm, photo("p1"), f(50)).applied()
        val id = r.selection!!.single()
        var t = KeyframeEdits.add(r.timeline, fm, id, f(50)).ok()
        t = KeyframeEdits.setVisualAt(t, fm, listOf(id), f(125)) { it.copy(scale = 0.2) }.ok()
        return t.valid() to id
    }

    private fun Timeline.kfRotations(id: String) = clip(id)!!.keyframes.map { it.values.rotation }

    @Test fun rotateFourTimesFrom0Gives360() {
        val (t0, id) = animated()
        var t = t0
        repeat(4) { t = KeyframeEdits.setVisualAt(t, fm, listOf(id), f(125)) { it.copy(rotation = ClipVisual.rotatedQuarter(it.rotation)) }.ok() }
        assertEquals(listOf(0.0, 360.0), t.kfRotations(id))
        assertEquals(360.0, t.clip(id)!!.visualAt(f(125)).rotation, 0.0)
        // Halfway between 0 and 360 the overlay is upside down: it really turns once.
        assertEquals(180.0, t.clip(id)!!.visualAt((f(50) + f(125)) / 2).rotation, 1e-9)
        // Without keyframes too (Transform › Rotate on a plain clip).
        var plain = Timeline().add(videoWithSound("v1"), 0)
        val v = plain.allClips().first { it.second.kind == ClipKind.VIDEO }.second.id
        repeat(4) { plain = VisualEdits.rotate90(plain, listOf(v)).ok() }
        assertEquals(360.0, plain.clip(v)!!.visual.rotation, 0.0)
    }

    @Test fun aTwistCommitSavesTheAngleIntoTheKeyframeAtThePlayhead() {
        val (t, id) = animated()
        // The owner's case: a stopped fling left the playhead a little before the 00:03 keyframe's frame start.
        for (playhead in listOf(f(125), f(125) - 15_000, f(125) + 19_000)) {
            val live = KeyframeEdits.lookAt(fm, t.clip(id)!!, playhead).copy(rotation = 450.0) // the twist's look
            val after = KeyframeEdits.setVisualAt(t, fm, listOf(id), playhead) { live }.ok().valid()
            assertEquals("no extra keyframe at $playhead", 2, after.clip(id)!!.keyframes.size)
            assertEquals(listOf(0.0, 450.0), after.kfRotations(id))
            assertEquals("scale kept at $playhead", 0.2, after.clip(id)!!.keyframes.last().values.scale, 0.0)
            // What the editor shows there after the fingers lift: the saved angle, not a value interpolated back to 0.
            assertEquals(450.0, KeyframeEdits.lookAt(fm, after.clip(id)!!, playhead).rotation, 0.0)
            assertEquals(450.0, after.clip(id)!!.visualAt(f(125)).rotation, 0.0)
        }
    }

    @Test fun aNewKeyframeGoesOnTheNearestFrameSoTheValueStays() {
        val (t, id) = animated()
        val playhead = f(100) + 30_000 // three quarters into frame 100: frame 101 is nearer
        val after = KeyframeEdits.setVisualAt(t, fm, listOf(id), playhead) { it.copy(rotation = -720.0) }.ok().valid()
        val kf = after.clip(id)!!.keyframes.single { it.values.rotation == -720.0 }
        assertEquals(f(101) - f(50), kf.offsetUs)
        assertEquals(-720.0, KeyframeEdits.lookAt(fm, after.clip(id)!!, playhead).rotation, 0.0)
        assertNotNull(KeyframeEdits.keyframeNear(fm, after.clip(id)!!, playhead))
    }

    @Test fun theDiamondIsFilledWithinHalfAFrameIncludingTheFirstAndLastFrames() {
        val (t0, id) = animated()
        val clip0 = t0.clip(id)!!
        val last = f(174) // the clip's last frame (it ends at frame 175)
        val t = KeyframeEdits.add(t0, fm, id, last).ok()
        val clip = t.clip(id)!!
        assertEquals(clip0.startUs, f(50))
        // First frame: on it, a bit after, and half a frame before the clip's start.
        for (at in listOf(f(50), f(50) + 19_999, f(50) + 20_000, f(50) - 20_000)) assertNotNull("first frame at $at", KeyframeEdits.keyframeNear(fm, clip, at))
        assertNull(KeyframeEdits.keyframeNear(fm, clip, f(50) + 20_001))
        assertNull(KeyframeEdits.keyframeNear(fm, clip, f(50) - 20_001))
        // Last frame.
        for (at in listOf(last, last + 20_000, last - 20_000)) assertNotNull("last frame at $at", KeyframeEdits.keyframeNear(fm, clip, at))
        // Toggling within half a frame removes that keyframe instead of adding a second one next to it.
        val removed = KeyframeEdits.toggle(t, fm, id, f(50) + 15_000).ok().valid()
        assertEquals(listOf(f(125) - f(50), last - f(50)), removed.clip(id)!!.keyframes.map { it.offsetUs })
    }

    @Test fun existingValuesAreKeptAsStored() {
        // Projects saved before Part C2 have rotations in (-180, 180]; they load and stay exactly as stored.
        val v = ClipVisual(rotation = -170.0)
        assertEquals(-170.0, v.clamped().rotation, 0.0)
        assertEquals(190.0, ClipVisual(rotation = 190.0).clamped().rotation, 0.0)
    }
}
