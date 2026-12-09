package com.vedit.core.model.text.anim

/** When a word is spoken, in microseconds from the start of the text clip or subtitle cue. */
data class WordTime(val startUs: Long, val endUs: Long)

/**
 * Where caption presets get word timings from (TXT-07). Today every text uses [EstimatedWordTiming]; offline
 * speech recognition (AI-03, Milestone 7) will supply measured timings through this same interface.
 */
fun interface WordTimingSource {
    /** One [WordTime] per word, from each word's visible-character count, for a text [durationUs] long. */
    fun timings(weights: List<Int>, durationUs: Long): List<WordTime>
}

/**
 * Estimated timing: each word gets a share of the duration proportional to its characters, in reading
 * order, back to back from 0 to the end. Integer microseconds; the shares always add up to the duration.
 */
object EstimatedWordTiming : WordTimingSource {
    override fun timings(weights: List<Int>, durationUs: Long): List<WordTime> {
        if (weights.isEmpty()) return emptyList()
        val total = weights.sumOf { it.toLong() }
        val w = if (total == 0L) weights.map { 1L } else weights.map { it.toLong() }
        val sum = w.sum()
        val out = ArrayList<WordTime>(w.size)
        var cumulative = 0L
        var start = 0L
        for (i in w.indices) {
            cumulative += w[i]
            val end = if (i == w.lastIndex) durationUs else (durationUs.toDouble() * cumulative / sum).toLong()
            out += WordTime(start, end)
            start = end
        }
        return out
    }
}
