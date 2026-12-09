package com.vedit.engine.audio.dsp

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow

/**
 * Even out (AUD-09 compressor): a feed-forward RMS compressor with a soft knee and automatic make-up gain. Amount
 * `a` (0..1) sets the ratio `1 + 4a` (up to 5:1) above [THRESHOLD_DB] (RMS, −45 dBFS); the make-up gain keeps a
 * passage at [REFERENCE_DB] (−18 dBFS RMS) where it was. So two passages above the threshold that were `G` dB apart
 * come out `G / (1 + 4a)` dB apart: at 100%, a −30 dB and a −6 dB passage (24 dB apart) come out 4.8 dB apart
 * (DECISIONS.md). Level detection: mean square of both channels, 20 ms; gain smoothing 10 ms down, 150 ms up.
 */
class EvenOut {
    private var ratio = 1.0
    private var makeupDb = 0.0
    private var ms = 0.0
    private var gainDb = 0.0

    val active: Boolean get() = ratio > 1.0

    fun setAmount(amount: Double) {
        ratio = 1 + 4 * amount.coerceIn(0.0, 1.0)
        makeupDb = (REFERENCE_DB - THRESHOLD_DB) * (1 - 1 / ratio)
    }

    fun reset() { ms = 0.0; gainDb = 0.0 }

    fun process(buf: FloatArray, offset: Int, frames: Int) {
        for (k in 0 until frames) {
            val i = (offset + k) * 2
            val l = buf[i].toDouble()
            val r = buf[i + 1].toDouble()
            ms += (0.5 * (l * l + r * r) - ms) * DETECT
            val levelDb = if (ms <= 1e-12) -120.0 else 10 * log10(ms)
            val target = reduction(levelDb) + makeupDb
            gainDb += (target - gainDb) * (if (target < gainDb) ATTACK else RELEASE)
            val g = 10.0.pow(gainDb / 20)
            buf[i] = (l * g).toFloat()
            buf[i + 1] = (r * g).toFloat()
        }
    }

    /** Gain change (≤ 0 dB) for an RMS level, with a [KNEE_DB] soft knee around the threshold. */
    internal fun reduction(levelDb: Double): Double {
        val over = levelDb - THRESHOLD_DB
        val slope = 1 / ratio - 1
        return when {
            over <= -KNEE_DB / 2 -> 0.0
            over >= KNEE_DB / 2 -> slope * over
            else -> slope * (over + KNEE_DB / 2).let { it * it } / (2 * KNEE_DB)
        }
    }

    companion object {
        const val THRESHOLD_DB = -45.0
        const val REFERENCE_DB = -18.0
        const val KNEE_DB = 6.0
        private val DETECT = 1 - exp(-1.0 / (0.020 * 48_000))
        private val ATTACK = 1 - exp(-1.0 / (0.010 * 48_000))
        private val RELEASE = 1 - exp(-1.0 / (0.150 * 48_000))
        /** Frames its state needs to settle after a seek. */
        const val MEMORY = 96_000
    }
}
