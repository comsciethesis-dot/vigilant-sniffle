package com.vedit.engine.audio.mix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** The export resampler (AUD-01, EXP-01): accuracy, anti-aliasing, alignment and the exact 48 kHz path. */
class SincResamplerTest {
    /** Resamples [seconds] of a [freq] Hz sine at [rate] Hz, fed in uneven chunks, and returns the 48 kHz left channel. */
    private fun run(rate: Int, freq: Double, seconds: Double, channels: Int = 2): FloatArray {
        val r = SincResampler(rate, channels)
        val total = (rate * seconds).toInt()
        val out = FloatArray((AudioTime.SAMPLE_RATE * seconds).toInt() * 2 + 4096)
        var produced = 0
        var fed = 0
        var chunk = 333
        while (fed < total) {
            val n = minOf(chunk, total - fed)
            val input = FloatArray(n * channels) { i -> (0.5 * sin(2 * PI * freq * (fed + i / channels) / rate)).toFloat() }
            r.push(input, n)
            fed += n
            chunk = if (chunk == 333) 1024 else 333
            produced += r.pull(out, produced, out.size / 2 - produced)
        }
        r.endOfInput()
        produced += r.pull(out, produced, out.size / 2 - produced)
        return FloatArray(produced) { out[it * 2] }
    }

    private fun db(x: Double) = 20 * log10(x)

    @Test fun aToneFrom44kHzMatchesTheIdealSignal() {
        val out = run(44_100, 1_000.0, 1.0)
        assertEquals(48_000.0, out.size.toDouble(), 2.0)
        // Ignore the edges (the filter sees silence before the start and after the end).
        var err = 0.0
        var sig = 0.0
        for (n in 2_000 until 46_000) {
            val ideal = 0.5 * sin(2 * PI * 1_000.0 * n / 48_000.0)
            err += (out[n] - ideal) * (out[n] - ideal)
            sig += ideal * ideal
        }
        val snr = 10 * log10(sig / err)
        assertTrue("SNR $snr dB", snr > 80)
    }

    @Test fun aToneAbove24kHzIn96kHzSourceIsRemoved() {
        val out = run(96_000, 30_000.0, 0.5)
        val rms = sqrt((2_000 until out.size - 2_000).sumOf { out[it].toDouble() * out[it] } / (out.size - 4_000))
        assertTrue("alias at ${db(rms / (0.5 / sqrt(2.0)))} dB", db(rms / (0.5 / sqrt(2.0))) < -60)
        // A 10 kHz tone in the same source passes unchanged in level.
        val pass = run(96_000, 10_000.0, 0.5)
        val prms = sqrt((2_000 until pass.size - 2_000).sumOf { pass[it].toDouble() * pass[it] } / (pass.size - 4_000))
        assertEquals(0.5 / sqrt(2.0), prms, 0.005)
    }

    @Test fun anImpulseLandsAtTheSameTimeAfterResampling() {
        // One click at 0.5 s in a 44.1 kHz source comes out at 0.5 s (sample 24 000) at 48 kHz.
        val r = SincResampler(44_100, 1)
        val input = FloatArray(44_100).also { it[22_050] = 1f }
        r.push(input, input.size)
        r.endOfInput()
        val out = FloatArray(2 * 50_000)
        val n = r.pull(out, 0, 50_000)
        val peak = (0 until n).maxBy { kotlin.math.abs(out[it * 2]) }
        assertEquals(24_000, peak)
    }

    @Test fun at48kHzSamplesAreCopiedExactly() {
        val r = SincResampler(48_000, 2)
        val input = FloatArray(200) { it / 200f }
        r.push(input, 100)
        val out = FloatArray(200)
        assertEquals(100, r.pull(out, 0, 100))
        assertEquals(input.toList(), out.toList())
    }
}
