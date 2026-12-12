package com.vedit.engine.audio.mix

import com.vedit.core.model.timeline.SpeedCurve
import com.vedit.core.model.timeline.SpeedCurves
import com.vedit.core.model.timeline.SpeedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** VID-14: sound follows a speed ramp, read at the ramp's integral (varispeed) or stretched at the same pitch. */
class SpeedRampSoundTest {
    private val rate = 48_000

    /** 48 kHz stereo in, the same out. */
    private class PassThrough : StereoResampler {
        private var buf = FloatArray(0)
        private var pos = 0
        override fun push(input: FloatArray, count: Int) {
            buf = buf.copyOfRange(pos * 2, buf.size) + FloatArray(count * 2) { input[it / 2] }
            pos = 0
        }
        override fun pull(out: FloatArray, outFrame: Int, max: Int): Int {
            val n = minOf(max, buf.size / 2 - pos)
            System.arraycopy(buf, pos * 2, out, outFrame * 2, n * 2)
            pos += n
            return n
        }
    }

    private fun process(input: FloatArray, speed: SoundSpeed, keepPitch: Boolean, outFrames: Int): FloatArray {
        val stage = SpeedStage(PassThrough(), speed, keepPitch)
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

    private val ramp = SpeedCurve(listOf(SpeedPoint(0, 50), SpeedPoint(1_000_000, 200), SpeedPoint(2_000_000, 200)))

    @Test fun varispeedReadsTheRampsIntegral() {
        // The input is its own position: sample i holds i / 100 000.
        val input = FloatArray(rate * 4) { it / 100_000f }
        for (offset in listOf(0L, 400_000L)) {
            val out = process(input, SoundSpeed.Ramp(ramp, offset), keepPitch = false, outFrames = rate)
            val origin = SpeedCurves.sourceExact(ramp, offset.toDouble())
            for (n in listOf(0, 1_000, 12_345, 24_000, 47_000)) {
                val expected = (SpeedCurves.sourceExact(ramp, offset + n * 1e6 / rate) - origin) * rate / 1e6
                assertEquals("offset $offset, frame $n", expected, out[n] * 100_000.0, 0.05)
            }
        }
    }

    @Test fun aOnePointRampSoundsLikeTheConstantSpeed() {
        val input = FloatArray(rate * 3) { (0.5 * sin(2 * PI * 330 * it / rate)).toFloat() }
        for (keep in listOf(false, true)) {
            val a = process(input, SoundSpeed.Ramp(SpeedCurve(listOf(SpeedPoint(0, 150))), 0), keep, rate)
            val b = process(input, SoundSpeed.Constant(150), keep, rate)
            var maxDiff = 0f
            for (i in a.indices) maxDiff = maxOf(maxDiff, abs(a[i] - b[i]))
            assertTrue("keepPitch $keep: $maxDiff", maxDiff < 1e-3f)
        }
    }

    @Test fun keepPitchKeepsThePitchThroughTheRamp() {
        val input = FloatArray(rate * 6) { (0.5 * sin(2 * PI * 440 * it / rate)).toFloat() }
        val out = process(input, SoundSpeed.Ramp(ramp, 0), keepPitch = true, outFrames = rate * 2)
        for (w in listOf(4_800 until 14_400, 28_800 until 38_400, 60_000 until 80_000)) {
            var first = -1; var last = -1; var count = 0
            for (i in w.first + 1 until w.last) if (out[i - 1] < 0 && out[i] >= 0) { if (first < 0) first = i else count++; last = i }
            val hz = count * rate.toDouble() / (last - first)
            assertEquals("window $w", 440.0, hz, 440 * 0.03)
        }
    }

    @Test fun aRampAlwaysGetsAStage() {
        val inner = PassThrough()
        assertTrue(SpeedStage.wrap(inner, SoundSpeed.Constant(100), true) === inner)
        assertTrue(SpeedStage.wrap(inner, SoundSpeed.Ramp(SpeedCurve(listOf(SpeedPoint(0, 100))), 0), true) !== inner)
    }
}
