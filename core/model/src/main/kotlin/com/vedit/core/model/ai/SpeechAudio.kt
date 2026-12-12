package com.vedit.core.model.ai

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The app's 48 kHz stereo float sound to what speech models take: mono at 16 kHz ([factor] 3) or 48 kHz ([factor] 1).
 * The two channels are averaged, then a windowed-sinc low-pass (cut-off just under the new Nyquist frequency) runs
 * before every third sample is kept, so no aliasing folds into the speech band. Streaming: [push] any number of
 * frames at a time; the filter's history carries across calls. Pure.
 */
class SpeechAudio(val factor: Int) {
    init { require(factor == 1 || factor == 3) { "Only 48 kHz and 16 kHz are supported" } }

    val sampleRate: Int get() = 48_000 / factor
    private val history = FloatArray(TAPS)
    private var pos = 0
    private var phase = 0

    /** Mono samples at [sampleRate] from [frames] interleaved stereo frames of [stereo]. */
    fun push(stereo: FloatArray, frames: Int): FloatArray {
        if (factor == 1) return FloatArray(frames) { (stereo[it * 2] + stereo[it * 2 + 1]) * 0.5f }
        val out = FloatArray((frames + phase) / factor + 1)
        var n = 0
        for (i in 0 until frames) {
            history[pos] = (stereo[i * 2] + stereo[i * 2 + 1]) * 0.5f
            pos = (pos + 1) % TAPS
            phase++
            if (phase == factor) {
                phase = 0
                var acc = 0f
                var h = pos
                for (k in 0 until TAPS) {
                    acc += history[h] * KERNEL[k]
                    h = if (h + 1 == TAPS) 0 else h + 1
                }
                out[n++] = acc
            }
        }
        return out.copyOf(n)
    }

    companion object {
        private const val TAPS = 64
        /** Low-pass at 7.2 kHz of 48 kHz (0.15 of the rate), Blackman window, unity gain at DC. */
        private val KERNEL: FloatArray = run {
            val fc = 0.15
            val m = TAPS - 1
            val raw = DoubleArray(TAPS) { i ->
                val x = i - m / 2.0
                val sinc = if (x == 0.0) 2 * fc else sin(2 * PI * fc * x) / (PI * x)
                sinc * (0.42 - 0.5 * cos(2 * PI * i / m) + 0.08 * cos(4 * PI * i / m))
            }
            val sum = raw.sum()
            FloatArray(TAPS) { (raw[it] / sum).toFloat() }
        }
    }
}
