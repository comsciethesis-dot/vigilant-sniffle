package com.vedit.core.model.audio

import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.keyframe.Keyframe
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AUD-03, AUD-04, KF-04: volume in decibels, the fade curve and volume keyframes. */
class AudioGainTest {

    @Test fun fiftyPercentIsMinus6Point02DbAndZeroIsDigitalSilence() {
        assertEquals(-6.0206, AudioGain.toDb(0.5), 1e-4)
        assertEquals(Double.NEGATIVE_INFINITY, AudioGain.toDb(0.0), 0.0)
        assertEquals(0.0, AudioGain.fromDb(Double.NEGATIVE_INFINITY), 0.0)
        assertEquals(20.0, AudioGain.toDb(10.0), 1e-9)
        val clip = audio().copy(volume = 0.0)
        // Every moment of a 0% clip is exactly 0: the mixer multiplies by 0.0, which is true silence.
        for (t in 0L..2_000_000L step 1000) assertEquals(0.0, clip.gainAt(t), 0.0)
        assertEquals(0.5, audio().copy(volume = 0.5).gainAt(1_000_000), 0.0)
    }

    @Test fun volumeIsKeptIn0To1000Percent() {
        assertEquals(10.0, AudioGain.clampVolume(12.0), 0.0)
        assertEquals(0.0, AudioGain.clampVolume(-1.0), 0.0)
        assertEquals("1000%", AudioGain.percentLabel(10.0))
        assertEquals("50%", AudioGain.percentLabel(0.5))
    }

    @Test fun fadeInGainAtStartMidpointAndEndFollowsTheSquareCurve() {
        // A 1 s fade in on a 2 s clip at 100%.
        val c = audio().copy(fadeInUs = 1_000_000)
        assertEquals(0.0, c.gainAt(0), 0.0)
        assertEquals(0.25, c.gainAt(500_000), 1e-12)
        assertEquals(-12.0412, AudioGain.toDb(c.gainAt(500_000)), 1e-3)
        assertEquals(1.0, c.gainAt(1_000_000), 0.0)
        assertEquals(1.0, c.gainAt(1_500_000), 0.0)
        // It rises without ever going back.
        var last = -1.0
        for (t in 0L..1_000_000L step 10_000) { val g = c.gainAt(t); assertTrue(g >= last); last = g }
    }

    @Test fun fadeOutMirrorsFadeInAndBothScaleWithVolume() {
        val c = audio().copy(fadeOutUs = 1_000_000, volume = 0.5)
        assertEquals(0.5, c.gainAt(1_000_000), 0.0)
        assertEquals(0.5 * 0.25, c.gainAt(1_500_000), 1e-12)
        assertEquals(0.0, c.gainAt(2_000_000), 0.0)
    }

    @Test fun fadesLongerThanHalfTheClipActOnHalf() {
        // 3 s fades on a 2 s clip (for example after a trim): each acts on 1 s, so they never overlap.
        val c = audio().copy(fadeInUs = 3_000_000, fadeOutUs = 3_000_000)
        assertEquals(1_000_000, c.fadeInHeardUs)
        assertEquals(1.0, c.gainAt(1_000_000), 0.0)
        assertEquals(0.25, c.gainAt(500_000), 1e-12)
        assertEquals(0.25, c.gainAt(1_500_000), 1e-12)
    }

    @Test fun aKeyframeRampFrom100To0PercentMovesInDecibelsAndIsSilentAtTheSecondKeyframe() {
        val c = audio().copy(keyframes = listOf(Keyframe(0, KeyValues(volume = 1.0)), Keyframe(1_000_000, KeyValues(volume = 0.0))))
        assertEquals(1.0, c.gainAt(0), 0.0)
        assertEquals(0.0, c.gainAt(1_000_000), 0.0)
        assertEquals(0.0, c.gainAt(1_500_000), 0.0)
        // Even in dB: halfway is -30 dB (the -60 dB floor), less the 0.05% correction that lands it on silence.
        val mid = c.gainAt(500_000)
        assertEquals(AudioGain.fromDb(-30.0) - 0.0005, mid, 1e-9)
        // A quarter of the way: -15 dB (within 0.02 dB), where a linear ramp would be at 75% (-2.5 dB).
        assertEquals(-15.0, AudioGain.toDb(c.gainAt(250_000)), 0.02)
        // Falls all the way, never rising.
        var last = 2.0
        for (t in 0L..1_000_000L step 5_000) { val g = c.gainAt(t); assertTrue("at $t", g <= last); assertTrue(g >= 0.0); last = g }
    }

    @Test fun keyframeEasingShapesTheDecibelRamp() {
        val c = audio().copy(keyframes = listOf(Keyframe(0, KeyValues(volume = 1.0), Easing.EASE_IN), Keyframe(1_000_000, KeyValues(volume = 0.25))))
        // 0 dB to -12.04 dB; ease in is slower at first than the linear dB line (-6.02 dB at the midpoint).
        assertTrue(AudioGain.toDb(c.gainAt(500_000)) > -6.02)
        assertEquals(0.25, c.gainAt(1_000_000), 1e-12)
        // 100% to 200% halfway in dB is +3.01 dB.
        assertEquals(3.0103, AudioGain.toDb(AudioGain.lerpDb(1.0, 2.0, 0.5)), 1e-3)
    }

    @Test fun channelModes() {
        val got = ArrayList<Pair<Float, Float>>()
        for (m in ChannelMode.entries) m.map(0.8f, 0.2f) { l, r -> got += l to r }
        assertEquals(listOf(0.8f to 0.2f, 0.5f to 0.5f, 0.8f to 0.8f, 0.2f to 0.2f), got)
    }

    private fun audio() = Clip("c1", "m1", ClipKind.AUDIO, 0, 2_000_000, 0, 10_000_000)
}
