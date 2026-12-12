package com.vedit.core.model.ai

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * How much new sound starts in each 10 ms of a recording (spectral flux), for beats (AUD-15) and lining up two
 * recordings (AUD-16). Takes mono 16 kHz samples (the output of [SpeechAudio] with factor 3) in any pieces: each
 * 64 ms Hann window, every 10 ms, is compared with the one before; the rises in log magnitude are summed. Value `i`
 * peaks for a sound starting at `i × 10 ms + ONSET_US`. Pure; about 100 floats a second are kept.
 */
class OnsetEnvelope {
    private val window = DoubleArray(SIZE) { 0.5 - 0.5 * cos(2 * PI * it / SIZE) }
    private val ring = FloatArray(SIZE)
    private var filled = 0L
    private val re = DoubleArray(SIZE)
    private val im = DoubleArray(SIZE)
    private var previous: DoubleArray? = null
    private val values = ArrayList<Float>()

    /** Adds [count] samples from [samples]. */
    fun push(samples: FloatArray, count: Int = samples.size) {
        for (k in 0 until count) {
            ring[(filled % SIZE).toInt()] = samples[k]
            filled++
            if (filled >= SIZE && (filled - SIZE) % HOP == 0L) frame()
        }
    }

    private fun frame() {
        val start = filled - SIZE
        for (i in 0 until SIZE) {
            re[i] = ring[((start + i) % SIZE).toInt()] * window[i]
            im[i] = 0.0
        }
        Fft.transform(re, im)
        val bins = SIZE / 2
        val mag = DoubleArray(bins) { ln(1.0 + COMPRESS * sqrt(re[it] * re[it] + im[it] * im[it])) }
        val prev = previous
        var flux = 0.0
        if (prev != null) for (b in 1 until bins) { val d = mag[b] - prev[b]; if (d > 0) flux += d }
        previous = mag
        values += flux.toFloat()
    }

    /** The values so far (one per 10 ms). */
    fun values(): FloatArray = values.toFloatArray()

    companion object {
        const val RATE = 16_000
        const val SIZE = 1024
        const val HOP = 160
        /** Microseconds between values. */
        const val HOP_US = 10_000L
        /**
         * Microseconds from the input's start to a sound that starts exactly when value 0 peaks. A new sound raises the
         * flux most as it enters the end of the window, so this is near the window's end, not its centre (measured by
         * `OnsetEnvelopeTest`).
         */
        const val ONSET_US = 50_000L
        private const val COMPRESS = 100.0
    }
}
