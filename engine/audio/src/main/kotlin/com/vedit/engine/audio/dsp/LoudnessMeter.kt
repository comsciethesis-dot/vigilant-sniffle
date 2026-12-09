package com.vedit.engine.audio.dsp

import kotlin.math.log10
import kotlin.math.pow

/**
 * Integrated loudness (AUD-10) by ITU-R BS.1770-4 for 48 kHz stereo: K-weighting (the standard's two filters, with
 * its published 48 kHz coefficients), mean square per channel over 400 ms blocks overlapping by 75 %, an absolute
 * gate at −70 LUFS and a relative gate 10 LU below the loudness of the blocks above it. Runs off the audio thread
 * (Normalize and the export's measuring pass); one value per 100 ms is kept.
 */
class LoudnessMeter {
    private val shelfL = Biquad().set(1.53512485958697, -2.69169618940638, 1.19839281085285, 1.0, -1.69065929318241, 0.73248077421585)
    private val shelfR = Biquad().set(1.53512485958697, -2.69169618940638, 1.19839281085285, 1.0, -1.69065929318241, 0.73248077421585)
    private val hpL = Biquad().set(1.0, -2.0, 1.0, 1.0, -1.99004745483398, 0.99007225036621)
    private val hpR = Biquad().set(1.0, -2.0, 1.0, 1.0, -1.99004745483398, 0.99007225036621)
    private var quarters = DoubleArray(1024)
    private var count = 0
    private var acc = 0.0
    private var inQuarter = 0

    /** Adds [frames] stereo frames of [buf] from frame [offset]. */
    fun add(buf: FloatArray, offset: Int, frames: Int) {
        for (k in 0 until frames) {
            val i = (offset + k) * 2
            val l = hpL.processLeft(shelfL.processLeft(buf[i].toDouble()))
            val r = hpR.processLeft(shelfR.processLeft(buf[i + 1].toDouble()))
            acc += l * l + r * r
            if (++inQuarter == QUARTER) {
                if (count == quarters.size) quarters = quarters.copyOf(count * 2)
                quarters[count++] = acc / QUARTER
                acc = 0.0; inQuarter = 0
            }
        }
    }

    /** Integrated loudness in LUFS, or −∞ when nothing passes the gates (silence). */
    fun integrated(): Double {
        val blocks = DoubleArray(maxOf(0, count - 3)) { j -> (quarters[j] + quarters[j + 1] + quarters[j + 2] + quarters[j + 3]) / 4 }
        fun lufs(z: Double) = -0.691 + 10 * log10(z)
        val absGate = 10.0.pow((ABSOLUTE_GATE + 0.691) / 10)
        val above = blocks.filter { it > absGate }
        if (above.isEmpty()) return Double.NEGATIVE_INFINITY
        val relative = lufs(above.average()) - 10
        val relGate = 10.0.pow((relative + 0.691) / 10)
        val kept = above.filter { it > relGate }
        if (kept.isEmpty()) return Double.NEGATIVE_INFINITY
        return lufs(kept.average())
    }

    companion object {
        private const val QUARTER = 4_800 // 100 ms
        const val ABSOLUTE_GATE = -70.0
    }
}
