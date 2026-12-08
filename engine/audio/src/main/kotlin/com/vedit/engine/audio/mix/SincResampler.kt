package com.vedit.engine.audio.mix

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The export resampler (AUD-01, EXP-01): band-limited interpolation with a Kaiser-windowed sinc
 * (Smith's "digital audio resampling" method), our own code, no library. Any input rate and channel
 * count to 48 kHz stereo.
 *
 * - [ZERO_CROSSINGS] zero crossings of the sinc each side of the output point, Kaiser β = [BETA]
 *   (about 90 dB stopband).
 * - Cutoff at [CUTOFF] of the lower of the two Nyquist frequencies, so downsampling (for example 96 kHz
 *   to 48 kHz) is anti-aliased and upsampling (44.1 kHz) has no images.
 * - The kernel is tabulated at [TABLE_STEPS] points per input sample and linearly interpolated.
 * - Zero-phase and sample-aligned: output frame n is the input at time n × inRate / 48 000 exactly, so
 *   resampling never shifts sound against the picture. Input before the first frame and after
 *   [endOfInput] counts as silence.
 *
 * Equal rates take the exact path: frames are copied, not filtered.
 */
class SincResampler(private val inputRate: Int, private val inputChannels: Int) : StereoResampler {
    init {
        require(inputRate > 0 && inputChannels > 0) { "Bad input format: $inputRate Hz, $inputChannels channels" }
    }

    private val passThrough = inputRate == AudioTime.SAMPLE_RATE
    private val step = inputRate.toDouble() / AudioTime.SAMPLE_RATE
    /** Cutoff in cycles per input sample. */
    private val fc = 0.5 * minOf(1.0, AudioTime.SAMPLE_RATE.toDouble() / inputRate) * CUTOFF
    /** Half the kernel length in input samples. */
    private val half: Int = if (passThrough) 0 else ceil(ZERO_CROSSINGS / (2 * fc)).toInt()
    private val table: FloatArray = if (passThrough) FloatArray(0) else kernelTable()

    private var buffer = FloatArray(16_384)
    private var frames = 0
    /** Read position in input frames within [buffer]; starts after [half] frames of leading silence. */
    private var pos = half.toDouble()

    init {
        frames = half // leading silence
    }

    override fun push(input: FloatArray, count: Int) {
        ensure(frames + count)
        for (i in 0 until count) {
            val o = (frames + i) * 2
            foldToStereo(input, i, inputChannels) { l, r -> buffer[o] = l; buffer[o + 1] = r }
        }
        frames += count
    }

    override fun endOfInput() {
        if (passThrough) return
        ensure(frames + half + 1)
        java.util.Arrays.fill(buffer, frames * 2, (frames + half + 1) * 2, 0f)
        frames += half + 1
    }

    override fun pull(out: FloatArray, outFrame: Int, max: Int): Int {
        var n = 0
        if (passThrough) {
            val i0 = pos.toInt()
            n = minOf(max, frames - i0)
            if (n > 0) System.arraycopy(buffer, i0 * 2, out, outFrame * 2, n * 2)
            pos += n.coerceAtLeast(0)
            compact()
            return n.coerceAtLeast(0)
        }
        while (n < max) {
            val centre = pos.toInt()
            if (centre + half >= frames) break // not enough look-ahead yet
            var l = 0.0
            var r = 0.0
            // Taps k = centre - half + 1 .. centre + half; distance from the output point is pos - k.
            for (k in centre - half + 1..centre + half) {
                val w = kernel(pos - k)
                if (w == 0f) continue
                l += buffer[k * 2] * w
                r += buffer[k * 2 + 1] * w
            }
            val o = (outFrame + n) * 2
            out[o] = l.toFloat()
            out[o + 1] = r.toFloat()
            n++
            pos += step
        }
        compact()
        return n
    }

    /** Kernel value at a distance of [t] input samples, by linear interpolation in the table. */
    private fun kernel(t: Double): Float {
        val x = kotlin.math.abs(t) * TABLE_STEPS
        val i = x.toInt()
        if (i >= table.size - 1) return 0f
        val f = (x - i).toFloat()
        return table[i] + (table[i + 1] - table[i]) * f
    }

    private fun kernelTable(): FloatArray {
        val n = half * TABLE_STEPS + 2
        val i0Beta = besselI0(BETA)
        return FloatArray(n) { i ->
            val t = i.toDouble() / TABLE_STEPS
            if (t >= half) 0f else {
                val x = 2 * fc * t
                val sinc = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)
                val ratio = t / half
                val window = besselI0(BETA * sqrt(1 - ratio * ratio)) / i0Beta
                (2 * fc * sinc * window).toFloat()
            }
        }
    }

    /** Drops input that no future output frame can reach. */
    private fun compact() {
        val drop = (pos.toInt() - half).coerceIn(0, frames)
        if (drop <= 0) return
        System.arraycopy(buffer, drop * 2, buffer, 0, (frames - drop) * 2)
        frames -= drop
        pos -= drop
    }

    private fun ensure(capacityFrames: Int) {
        if (capacityFrames * 2 <= buffer.size) return
        buffer = buffer.copyOf(maxOf(capacityFrames * 2, buffer.size * 2))
    }

    companion object {
        const val ZERO_CROSSINGS = 32
        const val BETA = 9.0
        const val CUTOFF = 0.94
        const val TABLE_STEPS = 512

        /** Zeroth-order modified Bessel function of the first kind (power series). */
        fun besselI0(x: Double): Double {
            var sum = 1.0
            var term = 1.0
            val q = x * x / 4
            var k = 1
            while (term > sum * 1e-12) {
                term *= q / (k.toDouble() * k)
                sum += term
                k++
            }
            return sum
        }
    }
}
