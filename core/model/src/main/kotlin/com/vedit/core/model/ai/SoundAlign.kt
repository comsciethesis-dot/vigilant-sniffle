package com.vedit.core.model.ai

import kotlin.math.roundToLong

/**
 * Lines up two recordings of the same moment (AUD-16), such as a camera's sound and a separate microphone: the
 * [OnsetEnvelope]s of both are cross-correlated (FFT), so loudness, tone and background noise matter little; only
 * when sounds start does. The best lag needs at least [MIN_OVERLAP] values (3 s) in common and must stand out from
 * every lag more than 0.1 s away, otherwise there is no match. Pure.
 */
object SoundAlign {
    /**
     * [lagUs]: the other recording's moment at offset y (from its analysed start) is the reference's at y + [lagUs].
     * [score]: the correlation at the match (about 1 for identical sound); [margin]: how far it beats the runner-up.
     */
    data class Match(val lagUs: Long, val score: Double, val margin: Double)

    const val MIN_OVERLAP = 300
    /** On the emulator, two unrelated click recordings peaked at 0.23 with margin 1.35; the same sound twice at 0.97, 4.4. */
    const val MIN_SCORE = 0.35
    const val MIN_MARGIN = 1.6
    private const val EXCLUDE = 10

    fun align(reference: FloatArray, other: FloatArray): Match? {
        val a = centred(BeatTracker.normalized(reference))
        val b = centred(BeatTracker.normalized(other))
        val na = a.size
        val nb = b.size
        if (minOf(na, nb) < MIN_OVERLAP) return null
        val size = Fft.nextPowerOfTwo(na + nb)
        val ar = DoubleArray(size).also { a.copyInto(it) }
        val ai = DoubleArray(size)
        val br = DoubleArray(size).also { b.copyInto(it) }
        val bi = DoubleArray(size)
        Fft.transform(ar, ai)
        Fft.transform(br, bi)
        // A · conj(B): index L holds Σ b[i]·a[i + L] (negative L wraps to the end).
        for (k in 0 until size) {
            val r = ar[k] * br[k] + ai[k] * bi[k]
            val i = ai[k] * br[k] - ar[k] * bi[k]
            ar[k] = r; ai[k] = i
        }
        Fft.transform(ar, ai, inverse = true)
        val minOverlap = maxOf(MIN_OVERLAP, minOf(na, nb) / 4)
        val lags = -(nb - 1)..(na - 1)
        val scores = HashMap<Int, Double>()
        for (lag in lags) {
            val overlap = minOf(na, nb + lag) - maxOf(0, lag)
            if (overlap < minOverlap) continue
            scores[lag] = ar[if (lag >= 0) lag else size + lag] / overlap
        }
        val best = scores.maxByOrNull { it.value } ?: return null
        val runnerUp = scores.filter { kotlin.math.abs(it.key - best.key) > EXCLUDE }.maxOfOrNull { it.value } ?: 0.0
        val margin = if (runnerUp <= 0) Double.POSITIVE_INFINITY else best.value / runnerUp
        if (best.value < MIN_SCORE || margin < MIN_MARGIN) return null
        val l = best.key
        val left = scores[l - 1]
        val right = scores[l + 1]
        val frac = if (left != null && right != null) {
            val d = left - 2 * best.value + right
            if (d < 0) (0.5 * (left - right) / d).coerceIn(-0.5, 0.5) else 0.0
        } else 0.0
        return Match(((l + frac) * OnsetEnvelope.HOP_US).roundToLong(), best.value, margin)
    }

    private fun centred(x: DoubleArray): DoubleArray {
        if (x.isEmpty()) return x
        val mean = x.average()
        val sd = kotlin.math.sqrt(x.sumOf { (it - mean) * (it - mean) } / x.size)
        return if (sd <= 1e-9) DoubleArray(x.size) else DoubleArray(x.size) { (x[it] - mean) / sd }
    }
}
