package com.vedit.core.model.timeline

import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.ChannelEasing
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.KeyChannel
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.keyframe.Keyframe
import com.vedit.core.model.keyframe.Keyframes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** KF-11: each property keyed at its own times with its own easing (Alight Motion-style), through the edits. */
class PerPropertyKeyframesTest {

    private fun overlay(): Pair<Timeline, String> {
        val t = Timeline().add(videoWithSound("v1"), 0)
        val r = ClipPlacement.addOverlay(t, fm25, silentVideo("v2"), 0).applied()
        return r.timeline.valid() to r.selection!!.single()
    }

    @Test fun eachPropertyMovesBetweenItsOwnKeyframes() {
        val k = listOf(
            Keyframe(0, KeyValues(x = 0.0, rotation = 0.0), only = setOf(KeyChannel.POSITION)),
            Keyframe(1_000_000, KeyValues(rotation = 90.0), only = setOf(KeyChannel.ROTATION)),
            Keyframe(2_000_000, KeyValues(x = 0.4, rotation = 999.0), only = setOf(KeyChannel.POSITION)),
            Keyframe(3_000_000, KeyValues(rotation = 0.0, opacity = 0.5), only = setOf(KeyChannel.ROTATION)),
        )
        val base = KeyValues(opacity = 0.8, scale = 1.2)
        fun at(us: Long) = Keyframes.valuesAt(k, us, base)!!
        // Position: 0 → 0.4 over 0..2 s, ignoring the rotation keyframes between.
        assertEquals(0.2, at(1_000_000).x, 1e-12)
        assertEquals(0.4, at(2_500_000).x, 1e-12)
        // Rotation: held at 90 before its first key, 90 → 0 over 1..3 s (the 999 on a position keyframe is ignored).
        assertEquals(90.0, at(500_000).rotation, 1e-12)
        assertEquals(45.0, at(2_000_000).rotation, 1e-12)
        // Opacity and scale have no keyframes: the clip's own values.
        assertEquals(0.8, at(1_500_000).opacity, 0.0)
        assertEquals(1.2, at(1_500_000).scale, 0.0)
    }

    @Test fun aPropertyCanHaveItsOwnEasingOnASharedKeyframe() {
        val k = listOf(
            Keyframe(0, KeyValues(x = 0.0, rotation = 0.0), Easing.LINEAR, channelEasing = mapOf(KeyChannel.ROTATION to ChannelEasing(Easing.EASE_IN))),
            Keyframe(1_000_000, KeyValues(x = 1.0, rotation = 100.0)),
        )
        val v = Keyframes.valuesAt(k, 500_000)!!
        assertEquals(0.5, v.x, 1e-12)
        assertEquals(100.0 * BezierCurve.EASE_IN.progress(0.5), v.rotation, 1e-9)
    }

    @Test fun changingAnUnanimatedPropertyIsStaticAndAnAnimatedOneKeysItselfOnly() {
        val (t0, id) = overlay()
        // Position animated through its own diamond: two position keys.
        var t = KeyframeEdits.toggleChannel(t0, fm25, id, f(10), KeyChannel.POSITION).ok()
        t = KeyframeEdits.setVisualAt(t, fm25, listOf(id), f(60)) { it.copy(x = 0.4) }.ok()
        val keys = t.clip(id)!!.keyframes
        assertEquals(listOf(f(10), f(60)), keys.map { it.offsetUs })
        assertTrue(keys.all { it.only == setOf(KeyChannel.POSITION) })
        // Opacity has no keyframes: changing it at frame 30 sets the clip's opacity, no keyframe.
        t = KeyframeEdits.setVisualAt(t, fm25, listOf(id), f(30)) { it.copy(opacity = 0.3) }.ok()
        assertEquals(2, t.clip(id)!!.keyframes.size)
        assertEquals(0.3, t.clip(id)!!.visualAt(f(5)).opacity, 0.0)
        assertEquals(0.3, t.clip(id)!!.visualAt(f(70)).opacity, 0.0)
        // Moving at frame 35 (no keyframe there): a new position key, the motion around it unchanged elsewhere.
        val beforeX = t.clip(id)!!.visualAt(f(35)).x
        t = KeyframeEdits.setVisualAt(t, fm25, listOf(id), f(35)) { it.copy(x = beforeX + 0.3) }.ok()
        val mid = t.clip(id)!!.keyframes.single { it.offsetUs == f(35) }
        assertEquals(setOf(KeyChannel.POSITION), mid.only)
        assertEquals(beforeX + 0.3, t.clip(id)!!.visualAt(f(35)).x, 1e-12)
        // A rotation key on the frame of a position key joins it; both stay.
        t = KeyframeEdits.toggleChannel(t, fm25, id, f(60), KeyChannel.ROTATION).ok()
        assertEquals(setOf(KeyChannel.POSITION, KeyChannel.ROTATION), t.clip(id)!!.keyframes.single { it.offsetUs == f(60) }.only)
        t.valid()
    }

    @Test fun removingAPropertysLastKeyKeepsTheValueItHadThere() {
        val (t0, id) = overlay()
        var t = KeyframeEdits.toggleChannel(t0, fm25, id, f(10), KeyChannel.ROTATION).ok()
        t = KeyframeEdits.setVisualAt(t, fm25, listOf(id), f(60)) { it.copy(rotation = 80.0) }.ok()
        t = KeyframeEdits.toggleChannel(t, fm25, id, f(60), KeyChannel.POSITION).ok()
        // Rotation keys at 10 and 60; take rotation out of 60 (position stays there), then out of 10.
        t = KeyframeEdits.removeChannelAtOffset(t, id, f(60), KeyChannel.ROTATION).ok()
        assertEquals(setOf(KeyChannel.POSITION), t.clip(id)!!.keyframes.single { it.offsetUs == f(60) }.only)
        t = KeyframeEdits.toggleChannel(t, fm25, id, f(10), KeyChannel.ROTATION).ok()
        val clip = t.clip(id)!!
        assertEquals(listOf(f(60)), clip.keyframes.map { it.offsetUs })
        assertTrue(!KeyframeEdits.animated(clip, KeyChannel.ROTATION))
        assertEquals("rotation keeps its value at the removed key", 0.0, clip.visual.rotation, 0.0)
        assertEquals("rotation refused on a keyframe without it", true,
            KeyframeEdits.removeChannelAtOffset(t, id, f(60), KeyChannel.ROTATION) is EditResult.Rejected)
    }

    @Test fun aPropertysEasingIsSetOnItsOwn() {
        val (t0, id) = overlay()
        var t = KeyframeEdits.add(t0, fm25, id, f(10)).ok()
        t = KeyframeEdits.setVisualAt(t, fm25, listOf(id), f(60)) { it.copy(x = 0.4, rotation = 40.0) }.ok()
        t = KeyframeEdits.setEasing(t, id, f(10), Easing.OVERSHOOT, channel = KeyChannel.ROTATION).ok()
        val kf = t.clip(id)!!.keyframes.first()
        assertEquals(Easing.LINEAR, kf.easing)
        assertEquals(Easing.OVERSHOOT, kf.easingFor(KeyChannel.ROTATION).easing)
        val v = t.clip(id)!!.visualAt(f(35))
        assertEquals(0.2, v.x, 1e-9)
        assertTrue("rotation overshoots its halfway point", v.rotation > 25.0)
        // Setting every property's easing drops the own one.
        t = KeyframeEdits.setEasing(t, id, f(10), Easing.EASE_IN).ok()
        assertTrue(t.clip(id)!!.keyframes.first().channelEasing.isEmpty())
    }

    @Test fun splittingKeepsEveryPropertysMotionExactly() {
        val rnd = Random(11)
        val curves = listOf(BezierCurve.OVERSHOOT, BezierCurve.EASE_IN, BezierCurve(0.3, -0.6, 0.6, 1.3))
        val k = listOf(
            Keyframe(0, KeyValues(x = -0.3, rotation = 0.0, opacity = 0.2), only = setOf(KeyChannel.POSITION, KeyChannel.OPACITY),
                channelEasing = mapOf(KeyChannel.POSITION to ChannelEasing(Easing.CUSTOM, curves[0]))),
            Keyframe(400_000, KeyValues(rotation = 10.0, volume = 0.5), Easing.CUSTOM, curves[2], only = setOf(KeyChannel.ROTATION, KeyChannel.VOLUME)),
            Keyframe(1_200_000, KeyValues(x = 0.5, opacity = 1.0), Easing.EASE_IN, only = setOf(KeyChannel.POSITION, KeyChannel.OPACITY)),
            Keyframe(2_000_000, KeyValues(rotation = 200.0, volume = 2.0), only = setOf(KeyChannel.ROTATION, KeyChannel.VOLUME)),
        )
        for (cut in listOf(200_000L, 400_000L, 700_000L, 1_200_000L, 1_500_000L, 2_500_000L)) {
            val (left, right) = Keyframes.cut(k, cut)
            assertEquals(cut, left.last().offsetUs)
            assertEquals(0L, right.first().offsetUs)
            repeat(80) {
                val t = rnd.nextLong(-100_000, 2_600_000)
                val e = Keyframes.valuesAt(k, t)!!
                val g = if (t < cut) Keyframes.valuesAt(left, t)!! else Keyframes.valuesAt(right, t - cut)!!
                val d = listOf(e.x - g.x, e.rotation - g.rotation, e.opacity - g.opacity, e.volume - g.volume).maxOf { abs(it) }
                assertTrue("cut $cut at $t: $e vs $g", d < 1e-6)
                // The mixer's path agrees with the full evaluation.
                assertEquals(e.volume, Keyframes.volumeAt(k, t), 1e-12)
            }
            // The cut keys only the channels the keyframes key; the clip's own values stay in charge of the rest.
            assertEquals(setOf(KeyChannel.POSITION, KeyChannel.OPACITY, KeyChannel.ROTATION, KeyChannel.VOLUME), right.first().channels)
        }
    }

    @Test fun oldKeyframesKeyEverythingAsBefore() {
        val kf = Keyframe(0, KeyValues(x = 0.1))
        assertNull(kf.only)
        assertTrue(KeyChannel.entries.all { kf.keys(it) })
        assertEquals(kf, kf.normalized())
        val all = kf.withChannels(setOf(KeyChannel.POSITION), KeyValues(x = 0.3))
        assertNull("still keys everything", all.only)
        assertEquals(0.3, all.values.x, 0.0)
    }
}
