package com.vedit.engine.audio.mix

import com.vedit.core.model.timeline.SpeedCurves
import kotlin.math.PI
import kotlin.math.cos

/**
 * Constant speed for sound (VID-09), after the 48 kHz stereo conversion: the clip's source plays at
 * `percent / 100` of normal speed, so N output frames consume `N × percent / 100` input frames.
 *
 * - **Keep pitch** (the default): WSOLA time-stretching (waveform-similarity overlap-add; Verhelst and
 *   Roelands 1993). 40 ms Hann-windowed frames are added every 20 ms of output. Frame k nominally starts
 *   at input `k × 20 ms × speed` (exact integer maths, so the long-run timing never drifts); within ±10 ms
 *   of that, the start whose waveform best matches the natural continuation of the previous frame
 *   (cross-correlation on a mono mix) is used, so periods line up and the pitch is unchanged.
 * - **Without keep pitch**: varispeed, reading the input at `speed` times the rate with linear
 *   interpolation, so the pitch rises or falls with the speed, like a tape.
 *
 * Wraps the source's [inner] resampler, so it plugs into the same reader as normal-speed sound.
 */
class SpeedStage(private val inner: StereoResampler, private val speed: SoundSpeed, private val keepPitch: Boolean) : StereoResampler {
    constructor(inner: StereoResampler, percent: Int, keepPitch: Boolean) : this(inner, SoundSpeed.Constant(percent), keepPitch)

    init { if (speed is SoundSpeed.Constant) require(speed.percent > 0) { "Speed must be positive: ${speed.percent}%" } }

    /** Constant speeds use exact integer positions (so long runs never drift); ramps (VID-14) their integral. */
    private val percent = (speed as? SoundSpeed.Constant)?.percent ?: 0
    private val ramp = speed as? SoundSpeed.Ramp
    private val rampOrigin = ramp?.let { SpeedCurves.sourceExact(it.curve, it.offsetUs.toDouble()) } ?: 0.0

    /** Input position (48 kHz frames from the opening point) of output frame [out]. */
    private fun positionOf(out: Long): Double {
        val r = ramp ?: return out.toDouble() * percent / 100.0
        val us = r.offsetUs + out * 1_000_000.0 / RATE
        return (SpeedCurves.sourceExact(r.curve, us) - rampOrigin) * RATE / 1_000_000.0
    }

    /** Whole input frame at or before output frame [out]'s position. */
    private fun floorPosition(out: Long): Long =
        if (ramp == null) Math.floorDiv(out * percent, 100L) else kotlin.math.floor(positionOf(out)).toLong()

    /** 48 kHz stereo input not yet consumed, from input frame [base]. */
    private var input = FloatArray(32_768)
    private var frames = 0
    private var base = 0L
    private var innerDone = false
    private val pullBuffer = FloatArray(4_096 * 2)

    // Varispeed state: next output frame number.
    private var outCount = 0L

    // WSOLA state.
    private val window = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }
    private val ola = FloatArray(N * 2)
    private var k = 0L
    private var previousStart = 0L
    private var ready = FloatArray(HS * 2)
    private var readyCount = 0
    private var readyPos = 0

    override fun push(input: FloatArray, count: Int) = inner.push(input, count)

    override fun endOfInput() {
        inner.endOfInput()
        innerDone = true
    }

    override fun pull(out: FloatArray, outFrame: Int, max: Int): Int =
        if (keepPitch) pullStretched(out, outFrame, max) else pullVarispeed(out, outFrame, max)

    /** Makes sure input frames up to [untilFrame] (absolute) are buffered, as far as the source allows. */
    private fun fill(untilFrame: Long): Boolean {
        while (base + frames < untilFrame) {
            val got = inner.pull(pullBuffer, 0, pullBuffer.size / 2)
            if (got <= 0) return innerDone && padAfterEnd(untilFrame)
            ensure(frames + got)
            System.arraycopy(pullBuffer, 0, input, frames * 2, got * 2)
            frames += got
        }
        return true
    }

    /** After the source's end the input is silence, so the last frames can still come out. */
    private fun padAfterEnd(untilFrame: Long): Boolean {
        val need = (untilFrame - (base + frames)).toInt()
        ensure(frames + need)
        java.util.Arrays.fill(input, frames * 2, (frames + need) * 2, 0f)
        frames += need
        return true
    }

    private fun sample(abs: Long, ch: Int): Float {
        val i = abs - base
        return if (i < 0 || i >= frames) 0f else input[(i * 2 + ch).toInt()]
    }

    private fun pullVarispeed(out: FloatArray, outFrame: Int, max: Int): Int {
        var n = 0
        while (n < max) {
            // Input position of this output frame: outCount × percent / 100 (exact), or the ramp's integral.
            val i0: Long
            val frac: Float
            if (ramp == null) {
                val num = outCount * percent
                i0 = Math.floorDiv(num, 100L)
                frac = (num - i0 * 100) / 100f
            } else {
                val pos = positionOf(outCount)
                i0 = kotlin.math.floor(pos).toLong()
                frac = (pos - i0).toFloat()
            }
            if (!fill(i0 + 2)) break
            for (ch in 0..1) {
                val a = sample(i0, ch)
                val b = sample(i0 + 1, ch)
                out[(outFrame + n) * 2 + ch] = a + (b - a) * frac
            }
            outCount++
            n++
            if (n % 1024 == 0) discardBefore(floorPosition(outCount) - 1)
        }
        discardBefore(floorPosition(outCount) - 1)
        return n
    }

    private fun pullStretched(out: FloatArray, outFrame: Int, max: Int): Int {
        var n = 0
        while (n < max) {
            if (readyPos >= readyCount && !nextFrame()) break
            val take = minOf(max - n, readyCount - readyPos)
            System.arraycopy(ready, readyPos * 2, out, (outFrame + n) * 2, take * 2)
            readyPos += take
            n += take
        }
        return n
    }

    /** Adds WSOLA frame [k] and makes the next [HS] output frames ready. */
    private fun nextFrame(): Boolean {
        val nominal = floorPosition(k * HS)
        val lo = if (k == 0L) 0L else maxOf(0L, nominal - TOLERANCE)
        val hi = if (k == 0L) 0L else nominal + TOLERANCE
        if (!fill(hi + N)) return false
        val start = if (k == 0L) 0L else bestStart(lo, hi)
        for (i in 0 until N) {
            val w = if (k == 0L && i < HS) 1f else window[i] // nothing before the first frame to cross-fade with
            ola[i * 2] += w * sample(start + i, 0)
            ola[i * 2 + 1] += w * sample(start + i, 1)
        }
        System.arraycopy(ola, 0, ready, 0, HS * 2)
        System.arraycopy(ola, HS * 2, ola, 0, (N - HS) * 2)
        java.util.Arrays.fill(ola, (N - HS) * 2, N * 2, 0f)
        readyCount = HS
        readyPos = 0
        previousStart = start
        k++
        discardBefore(minOf(floorPosition(k * HS) - TOLERANCE, previousStart + HS) - 1)
        return true
    }

    /** The start in [lo]..[hi] whose overlap best matches the continuation of the previous frame. */
    private fun bestStart(lo: Long, hi: Long): Long {
        val template = previousStart + HS
        var best = lo
        var bestScore = Double.NEGATIVE_INFINITY
        var s = lo
        while (s <= hi) {
            var dot = 0.0
            var energy = 0.0
            var i = 0
            while (i < N - HS) {
                val a = sample(template + i, 0) + sample(template + i, 1)
                val b = sample(s + i, 0) + sample(s + i, 1)
                dot += a * b
                energy += b * b
                i += CORRELATION_STEP
            }
            val score = if (energy > 0) dot / Math.sqrt(energy) else 0.0
            if (score > bestScore) { bestScore = score; best = s }
            s += SEARCH_STEP
        }
        return best
    }

    private fun discardBefore(absFrame: Long) {
        val drop = (absFrame - base).coerceIn(0L, frames.toLong()).toInt()
        if (drop < 4_096) return
        System.arraycopy(input, drop * 2, input, 0, (frames - drop) * 2)
        frames -= drop
        base += drop
    }

    private fun ensure(capacityFrames: Int) {
        if (capacityFrames * 2 <= input.size) return
        input = input.copyOf(maxOf(capacityFrames * 2, input.size * 2))
    }

    companion object {
        /** 40 ms frames, 20 ms output hop, ±10 ms search, at 48 kHz. */
        const val N = 1_920
        const val HS = 960
        const val TOLERANCE = 480L
        private const val SEARCH_STEP = 2
        private const val CORRELATION_STEP = 4

        /** [inner] unchanged at normal speed, otherwise wrapped. */
        fun wrap(inner: StereoResampler, percent: Int, keepPitch: Boolean): StereoResampler = wrap(inner, SoundSpeed.Constant(percent), keepPitch)

        /** [inner] unchanged at a constant normal speed, otherwise wrapped (a ramp always is). */
        fun wrap(inner: StereoResampler, speed: SoundSpeed, keepPitch: Boolean): StereoResampler =
            if (speed == SoundSpeed.Constant(100)) inner else SpeedStage(inner, speed, keepPitch)

        private const val RATE = 48_000
    }
}
