package com.vedit.engine.audio.mix

import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** VID-09 sound at a constant speed: time-stretch length, pitch and timing, varispeed, mix plan (criterion 3). */
class SpeedStageTest {
    private val rate = 48_000

    /** Runs [input] (mono, played as stereo) through a [SpeedStage] and returns [outFrames] left-channel samples. */
    private fun process(input: FloatArray, percent: Int, keepPitch: Boolean, outFrames: Int): FloatArray {
        val stage = SpeedStage(SincResampler(rate, 1), percent, keepPitch)
        var fed = 0
        val out = FloatArray(outFrames * 2)
        var done = 0
        while (done < outFrames) {
            val got = stage.pull(out, done, minOf(1_000, outFrames - done))
            done += got
            if (got == 0) {
                if (fed < input.size) {
                    val n = minOf(4_800, input.size - fed)
                    stage.push(input.copyOfRange(fed, fed + n), n)
                    fed += n
                } else {
                    stage.endOfInput()
                }
            }
        }
        return FloatArray(outFrames) { out[it * 2] }
    }

    private fun sine(hz: Double, seconds: Double) = FloatArray((rate * seconds).toInt()) { (0.5 * sin(2 * PI * hz * it / rate)).toFloat() }

    /** Frequency from rising zero crossings over [from, to). */
    private fun frequency(x: FloatArray, from: Int, to: Int): Double {
        var first = -1
        var last = -1
        var count = 0
        for (i in from + 1 until to) if (x[i - 1] < 0 && x[i] >= 0) {
            if (first < 0) first = i else count++
            last = i
        }
        return count * rate.toDouble() / (last - first)
    }

    /** Index of the last sample louder than [level]. */
    private fun lastLoud(x: FloatArray, level: Float = 0.05f) = x.indexOfLast { abs(it) > level }

    @Test fun keepPitchStretchesToTheRightLengthAtTheSamePitch() {
        val input = sine(440.0, 4.0)
        for (percent in listOf(25, 50, 200, 400)) {
            val expected = input.size * 100 / percent
            val out = process(input, percent, keepPitch = true, outFrames = expected + rate)
            val end = lastLoud(out)
            assertTrue("$percent%: sound ends at $end, expected about $expected", abs(end - expected) <= SpeedStage.N)
            val f = frequency(out, expected / 4, expected * 3 / 4)
            assertEquals("$percent%: pitch", 440.0, f, 440.0 * 0.01)
        }
    }

    @Test fun withoutKeepPitchThePitchFollowsTheSpeed() {
        val input = sine(440.0, 4.0)
        for (percent in listOf(25, 50, 200, 400)) {
            val expected = input.size * 100 / percent
            val out = process(input, percent, keepPitch = false, outFrames = expected + rate)
            // Within one output period near a zero crossing of the sine (quiet samples) at most.
            assertTrue("$percent%: length ${lastLoud(out)} vs $expected", abs(lastLoud(out) - expected) <= 48_000 / (440 * percent / 100) / 4 + 4)
            assertEquals("$percent%: pitch", 440.0 * percent / 100, frequency(out, expected / 4, expected * 3 / 4), 440.0 * percent / 100 * 0.01)
        }
    }

    @Test fun aClickStaysInSyncWithThePicture() {
        // Silence with a 5 ms burst at 2.0 s of source; at 2x it must sound at 1.0 s of timeline (± the 10 ms search).
        val input = FloatArray(rate * 4)
        for (i in 0 until 240) input[rate * 2 + i] = if (i % 2 == 0) 0.9f else -0.9f
        for ((percent, keep) in listOf(200 to true, 50 to true, 200 to false)) {
            val out = process(input, percent, keep, rate * 9)
            val at = out.indexOfFirst { abs(it) > 0.2f }
            val expected = rate * 2 * 100 / percent
            assertTrue("$percent% keep=$keep: click at $at, picture at $expected", abs(at - expected) <= SpeedStage.TOLERANCE + 240)
        }
    }

    @Test fun normalSpeedIsNotWrapped() {
        val inner = SincResampler(rate, 2)
        assertTrue(SpeedStage.wrap(inner, 100, true) === inner)
    }

    @Test fun mixPlanReadsTheSourceAtTheClipSpeed() {
        val clip = Clip("c1", "m1", ClipKind.AUDIO, 1_000_000, 3_000_000, 500_000, 10_000_000, speedPercent = 200, keepPitch = false)
        val t = Timeline(listOf(Track("t1", TrackKind.AUDIO, "Audio 1", listOf(clip))))
        // A block starting 0.5 s into the clip reads source 0.5 + 2 × 0.5 = 1.5 s.
        val seg = AudioMixPlan.segments(t, AudioTime.sampleAt(1_500_000), 1_024).single()
        assertEquals(1_500_000L, seg.sourceUs)
        assertEquals(200, seg.speedPercent)
        assertEquals(false, seg.keepPitch)
        // The clip sounds for exactly its timeline length: 2 s = 96 000 samples.
        val all = AudioMixPlan.segments(t, 0, rate * 4)
        assertEquals(96_000, all.single().frames)
    }
}
