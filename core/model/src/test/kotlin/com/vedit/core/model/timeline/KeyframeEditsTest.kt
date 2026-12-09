package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.visual.ClipVisual
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** KF-03, KF-06, TXT-05: keyframes through the editing operations, and auto-keyframing at the playhead. */
class KeyframeEditsTest {

    /** "Video 1" with v1 (frames 0–250, linked sound) and an overlay of v2 on "Video 2" at frames 50–300. */
    private fun base(fm: FrameMath = fm25): Pair<Timeline, String> {
        val t = Timeline().add(videoWithSound("v1"), 0, fm)
        val r = ClipPlacement.addOverlay(t, fm, silentVideo("v2"), fm.timeOf(50)).applied()
        return r.timeline.valid(fm) to r.selection!!.single()
    }

    /** The overlay animated: a keyframe at clip frame 10 (x 0, opacity 1) and one at frame 60 (x 0.4, opacity 0.2, rotation 30). */
    private fun animated(fm: FrameMath = fm25, easing: Easing = Easing.LINEAR): Pair<Timeline, String> {
        val (t0, id) = base(fm)
        val start = t0.clip(id)!!.startUs
        val f0 = fm.frameOf(start)
        var t = KeyframeEdits.add(t0, fm, id, fm.timeOf(f0 + 10)).ok()
        assertEquals(1, t.clip(id)!!.keyframes.size)
        t = KeyframeEdits.setVisualAt(t, fm, listOf(id), fm.timeOf(f0 + 60)) { it.copy(x = 0.4, opacity = 0.2, rotation = 30.0) }.ok()
        t = KeyframeEdits.setEasing(t, id, t.clip(id)!!.keyframes.first().offsetUs, easing).ok()
        return t.valid(fm) to id
    }

    private fun Timeline.lookAt(id: String, us: Long): ClipVisual = clip(id)!!.visualAt(us)

    private fun assertSameLook(what: String, e: ClipVisual, g: ClipVisual, tolerance: Double = 1e-9) {
        val d = listOf(e.x - g.x, e.y - g.y, e.scale - g.scale, e.rotation - g.rotation, e.opacity - g.opacity).maxOf { abs(it) }
        assertTrue("$what: $e vs $g", d < tolerance)
    }

    @Test fun addingAndAutoKeyframingAtThePlayhead() {
        val (t, id) = animated()
        val clip = t.clip(id)!!
        assertEquals(listOf(fm25.timeOf(10), fm25.timeOf(60)), clip.keyframes.map { it.offsetUs })
        // Exact values on the keyframes, linear between, held outside.
        assertEquals(0.0, t.lookAt(id, f(60)).x, 0.0)
        assertEquals(0.4, t.lookAt(id, f(110)).x, 0.0)
        assertEquals(0.2, t.lookAt(id, f(85)).x, 1e-12)
        assertEquals(0.6, t.lookAt(id, f(85)).opacity, 1e-12)
        assertEquals(0.5, t.lookAt(id, f(85)).scale, 0.0) // the overlay's scale, kept in both keyframes
        assertEquals(0.4, t.lookAt(id, f(299)).x, 0.0)
        // A change at a keyframe's frame updates it; a change elsewhere adds one.
        val updated = KeyframeEdits.setVisualAt(t, fm25, listOf(id), f(110)) { it.copy(y = -0.1) }.ok().valid()
        assertEquals(2, updated.clip(id)!!.keyframes.size)
        assertEquals(-0.1, updated.lookAt(id, f(110)).y, 0.0)
        assertEquals(0.4, updated.lookAt(id, f(110)).x, 0.0)
        val added = KeyframeEdits.setVisualAt(updated, fm25, listOf(id), f(200)) { it.copy(scale = 1.0, scaleX = 1.5) }.ok().valid()
        assertEquals(3, added.clip(id)!!.keyframes.size)
        assertEquals(1.5, added.lookAt(id, f(200)).scaleX, 0.0)
        // Changing what isn't animated adds no keyframe; it applies to the whole clip.
        val flipped = KeyframeEdits.setVisualAt(added, fm25, listOf(id), f(150)) { it.copy(flipH = true) }.ok()
        assertEquals(3, flipped.clip(id)!!.keyframes.size)
        assertTrue(flipped.lookAt(id, f(60)).flipH && flipped.lookAt(id, f(299)).flipH)
        // Outside an animated clip an animated value can't change; without keyframes it just changes.
        assertTrue(KeyframeEdits.setVisualAt(added, fm25, listOf(id), f(10)) { it.copy(x = 0.1) }.refusal().contains("playhead"))
        val (plain, pid) = base()
        val moved = KeyframeEdits.setVisualAt(plain, fm25, listOf(pid), f(10)) { it.copy(x = 0.1) }.ok()
        assertTrue(moved.clip(pid)!!.keyframes.isEmpty())
        assertEquals(0.1, moved.clip(pid)!!.visual.x, 0.0)
    }

    @Test fun theDiamondTogglesAndKeyframesMoveAndTakeEasing() {
        val (t, id) = animated()
        assertNotNull(KeyframeEdits.keyframeAt(fm25, t.clip(id)!!, f(110)))
        assertNull(KeyframeEdits.keyframeAt(fm25, t.clip(id)!!, f(111)))
        val removed = KeyframeEdits.toggle(t, fm25, id, f(110)).ok().valid()
        assertEquals(1, removed.clip(id)!!.keyframes.size)
        val back = KeyframeEdits.toggle(removed, fm25, id, f(110)).ok().valid()
        assertEquals(2, back.clip(id)!!.keyframes.size)
        // Moving a keyframe snaps to a frame and stays inside the clip; it can't land on another one.
        val firstOffset = t.clip(id)!!.keyframes.first().offsetUs
        val moved = KeyframeEdits.move(t, fm25, id, firstOffset, f(80) + 7_000).ok().valid()
        assertEquals(fm25.timeOf(30), moved.clip(id)!!.keyframes.first().offsetUs)
        assertEquals(fm25.timeOf(249), KeyframeEdits.move(t, fm25, id, firstOffset, f(5000)).ok().clip(id)!!.keyframes.last().offsetUs)
        assertTrue(KeyframeEdits.move(t, fm25, id, firstOffset, f(110)).refusal().contains("already a keyframe"))
        val eased = KeyframeEdits.setEasing(t, id, firstOffset, Easing.EASE_IN).ok()
        assertTrue(eased.lookAt(id, f(85)).x < 0.2)
        // Removing the last keyframe leaves the clip with the look it had there.
        val one = KeyframeEdits.toggle(t, fm25, id, f(60)).ok()
        val none = KeyframeEdits.toggle(one, fm25, id, f(110)).ok().valid()
        assertTrue(none.clip(id)!!.keyframes.isEmpty())
        assertEquals(0.4, none.clip(id)!!.visual.x, 0.0)
        // M4: audio clips are animated too; their keyframes hold the volume (KF-04).
        val audio = t.allClips().first { it.second.kind == ClipKind.AUDIO }.second
        assertEquals(1.0, KeyframeEdits.add(t, fm25, audio.id, audio.startUs).ok().clip(audio.id)!!.keyframes.single().values.volume, 0.0)
    }

    @Test fun movingTheClipKeepsItsAnimationOnEveryFrameRate() {
        for (fm in listOf(fm25, fmNtsc, FrameMath(com.vedit.core.model.FrameRate(24000, 1001)))) {
            val (t, id) = animated(fm, Easing.EASE_IN_OUT)
            val clip = t.clip(id)!!
            val moved = ClipEdits.move(t, fm, listOf(id), id, clip.startUs + fm.timeOf(137)).ok().valid(fm)
            val m = moved.clip(id)!!
            assertEquals(fm.frameOf(clip.startUs) + 137, fm.frameOf(m.startUs))
            for (k in 0 until fm.frames(clip)) {
                // Between keyframes a frame's time since the clip's start can differ by 1 µs after a move at rates such
                // as 30000/1001, so values agree to within 1e-4 (under 0.4 px across a 4K frame; 0.0001°); on keyframes exactly.
                assertSameLook("frame $k at ${fm.rate}", clip.visualAt(fm.timeOf(fm.frameOf(clip.startUs) + k)), m.visualAt(fm.timeOf(fm.frameOf(m.startUs) + k)), 1e-4)
            }
            // Keyframes still land exactly on the frames they were on.
            assertEquals(0.4, m.visualAt(fm.timeOf(fm.frameOf(m.startUs) + 60)).x, 0.0)
        }
    }

    @Test fun trimmingKeepsKeyframesOutsideTheVisibleRange() {
        val (t, id) = animated()
        val before = t.clip(id)!!
        // Head trim by 20 frames: the picture at each moment is unchanged; the first keyframe is now before the start.
        val head = TrimEdits.trim(t, fm25, id, ClipEdge.HEAD, before.startUs + f(20)).ok().valid()
        val h = head.clip(id)!!
        assertEquals(f(70), h.startUs)
        assertEquals(2, h.keyframes.size)
        assertTrue(h.keyframes.first().offsetUs < 0)
        for (frame in 70L until 300L) assertSameLook("head trim at $frame", before.visualAt(f(frame)), h.visualAt(f(frame)))
        // Tail trim to before the second keyframe: it is kept and still shapes the motion.
        val tail = TrimEdits.trim(t, fm25, id, ClipEdge.TAIL, f(90)).ok().valid()
        assertEquals(2, tail.clip(id)!!.keyframes.size)
        for (frame in 50L until 90L) assertSameLook("tail trim at $frame", before.visualAt(f(frame)), tail.clip(id)!!.visualAt(f(frame)))
        // Ripple head trim: the clip stays put and its content (and animation) starts 20 frames later.
        val ripple = TrimEdits.trim(t, fm25, id, ClipEdge.HEAD, before.startUs + f(20), ripple = true).ok().valid()
        val r = ripple.clip(id)!!
        assertEquals(before.startUs, r.startUs)
        for (frame in 50L until 280L) assertSameLook("ripple trim at $frame", before.visualAt(f(frame + 20)), r.visualAt(f(frame)))
    }

    @Test fun splittingKeepsTheMotionContinuousWithABoundaryKeyframe() {
        for (easing in listOf(Easing.LINEAR, Easing.EASE_IN, Easing.EASE_IN_OUT)) {
            val (t, id) = animated(easing = easing)
            val before = t.clip(id)!!
            val split = ClipEdits.split(t, fm25, f(85), listOf(id)).ok().valid()
            val left = split.clip(id)!!
            val right = split.trackOf(id)!!.clips.first { it.startUs == f(85) }
            assertEquals(listOf(f(10), f(35)), left.keyframes.map { it.offsetUs })
            assertEquals(listOf(0L, f(25)), right.keyframes.map { it.offsetUs })
            for (frame in 50L until 300L) {
                val part = if (frame < 85) left else right
                assertSameLook("$easing at $frame", before.visualAt(f(frame)), part.visualAt(f(frame)))
            }
        }
        // Splitting where there is no motion yet: each part holds the value.
        val (t, id) = animated()
        val early = ClipEdits.split(t, fm25, f(55), listOf(id)).ok().valid()
        assertEquals(0.0, early.clip(id)!!.visualAt(f(54)).x, 0.0)
        assertEquals(0.4, early.trackOf(id)!!.clips.last().visualAt(f(299)).x, 0.0)
    }

    @Test fun aSpeedChangeScalesKeyframeTimes() {
        val (t, id) = animated()
        val before = t.clip(id)!!
        val fast = SpeedEdits.setSpeed(t, fm25, id, 200, keepPitch = true).ok().valid()
        val c = fast.clip(id)!!
        assertEquals(listOf(f(5), f(30)), c.keyframes.map { it.offsetUs })
        assertEquals(0.4, c.visualAt(c.startUs + f(30)).x, 0.0)
        val slow = SpeedEdits.setSpeed(fast, fm25, id, 50, keepPitch = true).ok().valid()
        assertEquals(listOf(f(20), f(120)), slow.clip(id)!!.keyframes.map { it.offsetUs })
        // Back to normal: the original times.
        val normal = SpeedEdits.setSpeed(fast, fm25, id, 100, keepPitch = true).ok().valid()
        assertEquals(before.keyframes, normal.clip(id)!!.keyframes)
    }

    @Test fun keyframesSurviveUndoAndRedoAndAFreezeFrameHoldsTheLook() {
        val (t0, id) = base()
        var h = UndoHistory(t0)
        val clip = t0.clip(id)!!
        h = h.record(KeyframeEdits.add(h.present, fm25, id, clip.startUs).ok())
        h = h.record(KeyframeEdits.setVisualAt(h.present, fm25, listOf(id), clip.startUs + f(40)) { it.copy(x = 0.3) }.ok())
        h = h.record(ClipEdits.move(h.present, fm25, listOf(id), id, clip.startUs + f(10)).ok())
        val done = h.present
        h = h.undo().undo()
        assertEquals(1, h.present.clip(id)!!.keyframes.size)
        h = h.redo().redo()
        assertEquals(done, h.present)
        assertEquals(0.3, done.clip(id)!!.visualAt(clip.startUs + f(50)).x, 0.0)
        // Freeze in the middle of the motion: the still has no keyframes and shows the look of that frame.
        val (a, aid) = animated()
        val frozen = SpeedEdits.freeze(a, fm25, aid, f(85)).applied()
        val still = frozen.timeline.clip(frozen.selection!!.single())!!
        assertTrue(still.keyframes.isEmpty())
        assertEquals(0.2, still.visual.x, 1e-12)
        frozen.timeline.valid()
    }

    @Test fun keyframesCopyAndPasteOntoAnotherClip() {
        val (t, id) = animated()
        val target = t.allClips().first { it.second.kind == ClipKind.VIDEO && it.second.id != id }.second
        val pasted = KeyframeEdits.paste(t, fm25, target.id, t.clip(id)!!.keyframes).ok().valid()
        val p = pasted.clip(target.id)!!
        assertEquals(t.clip(id)!!.keyframes.map { it.offsetUs to it.values }, p.keyframes.map { it.offsetUs to it.values })
        assertEquals(0.4, p.visualAt(f(60)).x, 0.0)
        assertTrue(KeyframeEdits.paste(t, fm25, target.id, emptyList()).refusal().contains("Copy"))
    }

    @Test fun textClipsAnimateLikePictures() {
        val r = TextEdits.addText(Timeline(), fm25, 0, "Hello").applied()
        val id = r.selection!!.single()
        var t = KeyframeEdits.add(r.timeline, fm25, id, 0).ok()
        t = KeyframeEdits.setVisualAt(t, fm25, listOf(id), f(50)) { it.copy(opacity = 0.0, scale = 2.0) }.ok().valid()
        assertEquals(KeyValues(opacity = 0.5, scale = 1.5), t.clip(id)!!.valuesAt(f(25)))
    }
}
