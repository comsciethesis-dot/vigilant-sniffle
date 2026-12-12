package com.vedit.core.model.ai

import kotlinx.serialization.Serializable

/**
 * Highlight detection (AI-13) without a model: a clip is scored in half-second windows by how loud and lively its
 * sound is and how much its picture moves, each ranked against the clip itself, so a quiet clip's livelier moments
 * still stand out. The best windows are grown into parts of at least [MIN_PART_US], parts closer than [JOIN_US] are
 * joined, and parts are taken best first until the length asked for is filled. Pure.
 */
object Highlights {
    const val WINDOW_US = 500_000L
    const val MIN_PART_US = 2_000_000L
    const val JOIN_US = 1_000_000L
    private const val SOUND_WEIGHT = 0.55
    private const val MOTION_WEIGHT = 0.45

    /** A chosen part, in the source's own time, with its mean score 0..1. */
    data class Part(val fromUs: Long, val untilUs: Long, val score: Double) { val lengthUs get() = untilUs - fromUs }

    /** Each window's score 0..1: the weighted ranks of its sound level and its motion within the clip. */
    fun scores(m: HighlightMeasures): DoubleArray {
        val n = minOf(m.sound.size, m.motion.size)
        val s = ranks(m.sound.take(n))
        val p = ranks(m.motion.take(n))
        val hasSound = m.sound.take(n).any { it > 0 }
        return DoubleArray(n) { if (hasSound) SOUND_WEIGHT * s[it] + MOTION_WEIGHT * p[it] else p[it] }
    }

    /** 0..1 rank of each value among [v] (ties share their mean rank). */
    private fun ranks(v: List<Int>): DoubleArray {
        val out = DoubleArray(v.size)
        if (v.size < 2) return out.also { it.fill(0.5) }
        val order = v.indices.sortedBy { v[it] }
        var i = 0
        while (i < order.size) {
            var j = i
            while (j + 1 < order.size && v[order[j + 1]] == v[order[i]]) j++
            val r = (i + j) / 2.0 / (v.size - 1)
            for (k in i..j) out[order[k]] = r
            i = j + 1
        }
        return out
    }

    /**
     * The best parts of [m] adding up to about [targetUs] (never more than the clip), in time order. Each window is
     * [m].windowUs long, the first starting at [m].fromUs.
     */
    fun pick(m: HighlightMeasures, targetUs: Long): List<Part> {
        val sc = scores(m)
        val n = sc.size
        if (n == 0 || targetUs <= 0) return emptyList()
        val w = m.windowUs
        val minWin = ((MIN_PART_US + w - 1) / w).toInt().coerceAtMost(n)
        val joinWin = (JOIN_US / w).toInt()
        val taken = BooleanArray(n)
        var total = 0L
        // Best windows first: each one not yet taken grows into a part of at least minWin windows around it.
        for (centre in sc.indices.sortedByDescending { sc[it] }) {
            if (total >= targetUs) break
            if (taken[centre]) continue
            var a = centre
            var b = centre
            while (b - a + 1 < minWin) {
                val left = if (a > 0) sc[a - 1] else -1.0
                val right = if (b < n - 1) sc[b + 1] else -1.0
                if (left < 0 && right < 0) break
                if (right >= left) b++ else a--
            }
            for (k in a..b) if (!taken[k]) { taken[k] = true; total += w }
        }
        // Close short gaps so the reel doesn't jump for a moment and back.
        var k = 0
        while (k < n) {
            if (!taken[k]) {
                var e = k
                while (e < n && !taken[e]) e++
                if (k > 0 && e < n && e - k <= joinWin) for (x in k until e) taken[x] = true
                k = e
            } else k++
        }
        val parts = ArrayList<Part>()
        k = 0
        while (k < n) {
            if (taken[k]) {
                var e = k
                while (e < n && taken[e]) e++
                parts += Part(m.fromUs + k * w, minOf(m.fromUs + e * w, m.untilUs), (k until e).sumOf { sc[it] } / (e - k))
                k = e
            } else k++
        }
        return parts
    }
}

/**
 * Per window of [windowUs] from [fromUs] to [untilUs] (source time): the sound level ([sound], RMS in 1/10 000 of full
 * scale, all 0 when there is no sound) and the picture's motion ([motion], mean frame-to-frame luma change × 100).
 */
@Serializable
data class HighlightMeasures(val fromUs: Long, val untilUs: Long, val windowUs: Long, val sound: List<Int>, val motion: List<Int>)
