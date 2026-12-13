package com.vedit.core.model.animation

import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.keyframe.Keyframes
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.CropRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random
import com.vedit.core.model.keyframe.Keyframe as StoredKeyframe

/** KF-09: property tracks and their helpers, the track evaluator and LayerAnimator. */
class TrackEvaluatorTest {

    private val track = PropertyTrack(
        PropertyType.TRANSLATION_X,
        listOf(Keyframe("a", 1_000, 0.0), Keyframe("b", 3_000, 10.0, CubicBezier.EASE_IN), Keyframe("c", 4_000, -10.0)),
    )

    @Test fun exactAtKeyframesHeldOutsideAndBlendedBetween() {
        assertNull(TrackEvaluator.valueAt(PropertyTrack(PropertyType.ALPHA), 0))
        assertEquals(0.0, TrackEvaluator.valueAt(track, -5_000)!!, 0.0)
        assertEquals(0.0, TrackEvaluator.valueAt(track, 1_000)!!, 0.0)
        assertEquals(10.0, TrackEvaluator.valueAt(track, 3_000)!!, 0.0)
        assertEquals(-10.0, TrackEvaluator.valueAt(track, 4_000)!!, 0.0)
        assertEquals(-10.0, TrackEvaluator.valueAt(track, 99_000)!!, 0.0)
        // Linear (a's easing) halfway; then b's ease in.
        assertEquals(5.0, TrackEvaluator.valueAt(track, 2_000)!!, 1e-12)
        assertEquals(10.0 - 20.0 * CubicBezier.EASE_IN.progress(0.5), TrackEvaluator.valueAt(track, 3_500)!!, 1e-12)
    }

    @Test fun binarySearchAgreesWithALinearScanOnLongTracks() {
        val rnd = Random(3)
        val keys = (0 until 300).map { Keyframe("k$it", it * 1_000L + rnd.nextLong(0, 500), rnd.nextDouble(-5.0, 5.0)) }
        val t = PropertyTrack(PropertyType.ROTATION, keys)
        repeat(2_000) {
            val at = rnd.nextLong(-1_000, 301_000)
            val i = keys.indexOfLast { it.timeUs <= at }
            val expected = when {
                i < 0 -> keys.first().value
                i == keys.lastIndex -> keys.last().value
                else -> keys[i].value + (keys[i + 1].value - keys[i].value) * (at - keys[i].timeUs).toDouble() / (keys[i + 1].timeUs - keys[i].timeUs)
            }
            assertEquals(expected, TrackEvaluator.valueAt(t, at)!!, 1e-9)
        }
    }

    @Test fun helpersAddUpdateMoveAndDelete() {
        val added = track.add(Keyframe("d", 2_000, 7.0))
        assertEquals(listOf("a", "d", "b", "c"), added.keyframes.map { it.id })
        assertEquals("adding at a taken time replaces", listOf("a", "e", "c"), track.add(Keyframe("e", 3_000, 1.0)).keyframes.map { it.id })
        val updated = track.update("b") { it.copy(value = 4.0, easing = CubicBezier.OVERSHOOT) }
        assertEquals(4.0, updated.byId("b")!!.value, 0.0)
        assertEquals(CubicBezier.OVERSHOOT, updated.byId("b")!!.easing)
        assertEquals("unknown ids change nothing", track, track.update("zz") { it.copy(value = 1.0) })
        val moved = track.move("a", 3_500)
        assertEquals(listOf("b", "a", "c"), moved.keyframes.map { it.id })
        assertEquals("moving onto a keyframe replaces it", listOf("a", "c"), track.move("a", 3_000).keyframes.map { it.id })
        assertEquals(listOf("a", "c"), track.delete("b").keyframes.map { it.id })
        // The original is untouched.
        assertEquals(listOf("a", "b", "c"), track.keyframes.map { it.id })
    }

    @Test fun layerAnimatorKeepsAlphaAndScaleValidUnderOvershoot() {
        val tracks = mapOf(
            PropertyType.ALPHA to PropertyTrack(PropertyType.ALPHA, listOf(Keyframe("0", 0, 0.0, CubicBezier.OVERSHOOT), Keyframe("1", 1_000_000, 1.0))),
            PropertyType.SCALE to PropertyTrack(PropertyType.SCALE, listOf(Keyframe("0", 0, 1.0, CubicBezier(0.3, -1.0, 0.6, 1.0)), Keyframe("1", 1_000_000, 0.1))),
            PropertyType.TRANSLATION_X to PropertyTrack(PropertyType.TRANSLATION_X, listOf(Keyframe("0", 0, 0.0, CubicBezier.OVERSHOOT), Keyframe("1", 1_000_000, 0.5))),
        )
        var passed = false
        for (us in 0L..1_000_000L step 10_000) {
            val s = LayerAnimator.stateAt(tracks, us)
            assertTrue(s.alpha in 0.0..1.0)
            assertTrue(s.scale >= ClipVisual.MIN_SCALE)
            if (s.translationX > 0.5) passed = true
            // Properties without a track keep the base.
            assertEquals(1.0, s.scaleX, 0.0)
            assertEquals(0.0, s.rotation, 0.0)
        }
        assertTrue("position overshoots freely", passed)
        val raw = LayerAnimator.stateAt(tracks, 800_000, clampToLimits = false)
        assertTrue("raw alpha passes 1 (${raw.alpha})", raw.alpha > 1.0)
        assertEquals(0.5 * 2.0, TransformState(scale = 0.5, scaleX = 2.0).effectiveScaleX, 0.0)
    }

    /** The clip's stored keyframes evaluated through the engine match the per-property tracks exactly. */
    @Test fun storedKeyframesEvaluateThroughTheTracks() {
        val a = KeyValues(x = -0.2, scale = 0.5, rotation = 10.0, opacity = 0.0, crop = CropRect(0.0, 0.0, 1.0, 1.0), volume = 0.5)
        val b = KeyValues(x = 0.3, scale = 1.5, rotation = 370.0, opacity = 1.0, crop = CropRect(0.2, 0.1, 0.8, 0.9), volume = 1.0)
        val stored = listOf(StoredKeyframe(0, a, Easing.OVERSHOOT), StoredKeyframe(1_000_000, b))
        val lt = LayerTracks.of(stored)
        assertEquals(PropertyType.entries.toSet(), lt.tracks.keys)
        for (us in 0L..1_000_000L step 50_000) {
            val v = Keyframes.valuesAt(stored, us)!!
            val s = LayerAnimator.stateAt(lt.tracks, us)
            assertEquals(s.translationX, v.x, 0.0)
            assertEquals(s.rotation, v.rotation, 0.0)
            assertEquals(s.alpha, v.opacity, 0.0)
            assertTrue(v.crop.left in 0.0..1.0 && v.crop.right in 0.0..1.0 && v.crop.right > v.crop.left)
            assertTrue(v.volume in 0.0..10.0)
            // The mixer's allocation-free path agrees with the full one.
            assertEquals(v.volume, Keyframes.volumeAt(stored, us), 1e-12)
        }
        // Overshoot: x passes 0.3 somewhere.
        assertTrue((0L..1_000_000L step 10_000).any { Keyframes.valuesAt(stored, it)!!.x > 0.3 })
    }
}
