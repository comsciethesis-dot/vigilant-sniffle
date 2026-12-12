package com.vedit.core.model.ai

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Beats (AUD-15) from an [OnsetEnvelope]: the tempo is the strongest repeat of the envelope between 60 and 200
 * beats a minute (favouring about 120), then dynamic programming places beats on strong onsets about one period
 * apart (Ellis, "Beat tracking by dynamic programming", 2007). Beats in silence at the start and end are dropped.
 * Times are microseconds from the analysed sound's start. Pure.
 */
object BeatTracker {
    data class Beats(val timesUs: List<Long>, val bpm: Double?)

    private const val MIN_LAG = 30 // 200 BPM at 100 values a second
    private const val MAX_LAG = 100 // 60 BPM
    private const val TIGHTNESS = 400.0
    private const val MIN_REPEAT = 0.15

    /** Onset strength with its slow level removed and scaled to unit spread; all ≥ 0. */
    fun normalized(env: FloatArray): DoubleArray {
        val n = env.size
        if (n == 0) return DoubleArray(0)
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + env[i]
        val out = DoubleArray(n) { i ->
            val a = maxOf(0, i - 15)
            val b = minOf(n, i + 16)
            maxOf(0.0, env[i] - (prefix[b] - prefix[a]) / (b - a))
        }
        val mean = out.average()
        val sd = sqrt(out.sumOf { (it - mean) * (it - mean) } / n)
        if (sd <= 1e-9) return DoubleArray(n)
        for (i in 0 until n) out[i] /= sd
        return out
    }

    /** Beat period in envelope values (fractional), or null without a clear repeat. */
    fun period(o: DoubleArray): Double? {
        if (o.size < MAX_LAG * 3) return null
        val mean = o.average()
        val c = DoubleArray(o.size) { o[it] - mean }
        val ac0 = c.sumOf { it * it } / c.size
        if (ac0 <= 1e-12) return null
        val ac = DoubleArray(MAX_LAG + 2)
        for (lag in MIN_LAG - 1..MAX_LAG + 1) {
            var s = 0.0
            for (i in lag until c.size) s += c[i] * c[i - lag]
            ac[lag] = s / (c.size - lag)
        }
        var best = -1
        var bestScore = 0.0
        for (lag in MIN_LAG..MAX_LAG) {
            val octaves = ln(lag / 50.0) / ln(2.0)
            val w = exp(-0.5 * octaves * octaves)
            val score = ac[lag] * w
            if (score > bestScore && ac[lag] >= ac[lag - 1] && ac[lag] >= ac[lag + 1]) { best = lag; bestScore = score }
        }
        // Noise repeats at no period: a real pulse keeps a good share of its strength one period later.
        if (best < 0 || ac[best] < MIN_REPEAT * ac0) return null
        val l = ac[best - 1]; val m = ac[best]; val r = ac[best + 1]
        val d = l - 2 * m + r
        return best + if (d < 0) (0.5 * (l - r) / d).coerceIn(-0.5, 0.5) else 0.0
    }

    fun track(env: FloatArray): Beats {
        val o = normalized(env)
        val p = period(o) ?: return Beats(emptyList(), null)
        val n = o.size
        val score = DoubleArray(n)
        val back = IntArray(n) { -1 }
        val lo = (p / 2).roundToInt()
        val hi = (2 * p).roundToInt()
        for (t in 0 until n) {
            var best = Double.NEGATIVE_INFINITY
            var from = -1
            for (q in maxOf(0, t - hi)..t - lo) {
                val r = ln((t - q) / p)
                val s = score[q] - TIGHTNESS * r * r
                if (s > best) { best = s; from = q }
            }
            if (from >= 0) { score[t] = o[t] + maxOf(0.0, best); back[t] = from } else score[t] = o[t]
        }
        val endFrom = maxOf(0, n - p.roundToInt())
        var t = (endFrom until n).maxByOrNull { score[it] } ?: return Beats(emptyList(), null)
        val beats = ArrayList<Int>()
        while (t >= 0) { beats += t; t = back[t] }
        beats.reverse()
        // Only between the first and last clear onsets: no beats over silence.
        val strong = o.indices.filter { o[it] > 1.0 }
        if (strong.isEmpty()) return Beats(emptyList(), null)
        val first = strong.first() - (p / 4).roundToInt()
        val last = strong.last() + (p / 4).roundToInt()
        val kept = beats.filter { it in first..last }
        val bpm = 60.0 * 100.0 / p
        return Beats(kept.map { timeOf(it.toDouble()) }, (bpm * 10).roundToLong() / 10.0)
    }

    /** Microseconds from the sound's start for envelope position [i]. */
    fun timeOf(i: Double): Long = (i * OnsetEnvelope.HOP_US).roundToLong() + OnsetEnvelope.ONSET_US

}
