package com.vedit.core.model.ai

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Synthetic 16 kHz test sounds for the beat and alignment tests. */
internal object SoundSignals {
    const val RATE = OnsetEnvelope.RATE

    /** [seconds] of quiet noise at [floor] with a decaying noise-and-tone hit of [gain] at each of [hitsUs]. */
    fun hits(seconds: Double, hitsUs: List<Long>, gain: (Int) -> Double = { 1.0 }, floor: Double = 0.003, seed: Int = 1): FloatArray {
        val rnd = Random(seed)
        val n = (seconds * RATE).toInt()
        val out = FloatArray(n) { (rnd.nextDouble(-1.0, 1.0) * floor).toFloat() }
        hitsUs.forEachIndexed { k, us ->
            val start = (us * RATE / 1_000_000L).toInt()
            val g = gain(k)
            for (i in 0 until RATE / 5) {
                val at = start + i
                if (at !in 0 until n) continue
                val env = exp(-i / (RATE * 0.03))
                out[at] += (g * env * (0.6 * rnd.nextDouble(-1.0, 1.0) + 0.4 * sin(2 * PI * 180 * i / RATE))).toFloat()
            }
        }
        return out
    }

    fun envelope(samples: FloatArray, piece: Int = 4000): FloatArray {
        val e = OnsetEnvelope()
        var i = 0
        while (i < samples.size) {
            val n = minOf(piece, samples.size - i)
            e.push(samples.copyOfRange(i, i + n))
            i += n
        }
        return e.values()
    }
}
