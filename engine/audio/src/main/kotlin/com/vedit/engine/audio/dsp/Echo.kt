package com.vedit.engine.audio.dsp

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Echo (AUD-12): a stereo delay line whose repeats come back every [delayFrames] and fade by the feedback each time,
 * a little darker each time (a one-pole low pass in the feedback). The first repeat is the input exactly
 * [delayFrames] later. The repeats ring out after the clip ends ([tailFrames], to −60 dB, at most 6 s).
 */
class Echo(maxDelayFrames: Int = MAX_DELAY) {
    private val line = FloatArray(maxDelayFrames * 2)
    private val size = maxDelayFrames
    private var pos = 0
    var delayFrames = 1
        private set
    private var feedback = 0.0
    private var wet = 0.0
    private var lpL = 0.0
    private var lpR = 0.0
    private var damp = 0.3

    val active: Boolean get() = wet > 0.0

    /** Repeats every [delayMs] ms, [feedback] per repeat (0..0.9), heard at [wet] (0..1), darkened by [damp] (0..1). */
    fun set(delayMs: Double, feedback: Double, wet: Double, damp: Double = 0.3) {
        delayFrames = (delayMs * 48).roundToInt().coerceIn(1, size - 1)
        // Never longer than 6 s to fade to −60 dB.
        val longest = 0.001.pow(delayFrames / MAX_TAIL.toDouble())
        this.feedback = feedback.coerceIn(0.0, minOf(0.9, longest))
        this.wet = wet.coerceAtLeast(0.0)
        this.damp = damp.coerceIn(0.0, 0.95)
    }

    /** Frames until the repeats are 60 dB down. */
    val tailFrames: Int
        get() = if (!active) 0 else if (feedback <= 0.0) delayFrames else
            minOf(MAX_TAIL, (delayFrames * (1 + ln(0.001) / ln(feedback))).toInt())

    fun reset() { line.fill(0f); pos = 0; lpL = 0.0; lpR = 0.0 }

    fun process(buf: FloatArray, offset: Int, frames: Int) {
        for (k in 0 until frames) {
            val i = (offset + k) * 2
            var read = pos - delayFrames
            if (read < 0) read += size
            val dl = line[read * 2].toDouble()
            val dr = line[read * 2 + 1].toDouble()
            lpL += (dl - lpL) * (1 - damp)
            lpR += (dr - lpR) * (1 - damp)
            val xl = buf[i].toDouble()
            val xr = buf[i + 1].toDouble()
            line[pos * 2] = Biquad.flush(xl + feedback * lpL).toFloat()
            line[pos * 2 + 1] = Biquad.flush(xr + feedback * lpR).toFloat()
            buf[i] = (xl + wet * dl).toFloat()
            buf[i + 1] = (xr + wet * dr).toFloat()
            pos++
            if (pos == size) pos = 0
        }
    }

    companion object {
        /** 1 s plus room for the voice effects' short delays. */
        const val MAX_DELAY = 48_000 + 64
        const val MAX_TAIL = 6 * 48_000
    }
}
