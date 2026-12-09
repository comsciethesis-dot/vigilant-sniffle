package com.vedit.engine.audio.mix

import com.vedit.core.model.timeline.Clip

/**
 * One clip's sound on its way into the mix (AUD-03, AUD-04, AUD-06): its channel mode, then its gain (volume,
 * volume keyframes and fades, [Clip.gainAt]), added to the block. Pure and shared by preview and export through
 * [com.vedit.engine.audio.TimelineMixer]. The gain is computed every [GAIN_STEP] samples (1.3 ms) at the exact
 * timeline time and interpolated in a straight line between, so ramps are smooth; a gain of 0 at both ends of a
 * step is exactly 0 across it.
 */
object ClipSound {
    const val GAIN_STEP = 64

    /**
     * Adds [frames] stereo frames of [src] (from frame 0) into [mix] from frame [offset], for [clip], whose first
     * frame here is 48 kHz sample [firstSample] of the timeline.
     */
    fun addInto(mix: FloatArray, offset: Int, src: FloatArray, frames: Int, clip: Clip, firstSample: Long) {
        val mode = clip.channels
        var i = 0
        var g0 = gainAt(clip, firstSample)
        while (i < frames) {
            val n = minOf(GAIN_STEP, frames - i)
            val g1 = gainAt(clip, firstSample + i + n)
            if (g0 == 0.0 && g1 == 0.0) { i += n; g0 = g1; continue }
            for (k in 0 until n) {
                val g = (g0 + (g1 - g0) * k / n).toFloat()
                val s = (i + k) * 2
                val o = (offset + i + k) * 2
                mode.map(src[s], src[s + 1]) { l, r -> mix[o] += l * g; mix[o + 1] += r * g }
            }
            i += n
            g0 = g1
        }
    }

    private fun gainAt(clip: Clip, sample: Long): Double = clip.gainAt(AudioTime.timeOf(sample))

    /**
     * The mix's output stage, the same for preview and export: samples are clipped cleanly to ±1 (never wrapped),
     * and anything not a number becomes silence. Part B replaces the hard clip with a limiter.
     */
    fun clip(mix: FloatArray, count: Int) {
        for (i in 0 until count) {
            val v = mix[i]
            mix[i] = if (v.isNaN()) 0f else v.coerceIn(-1f, 1f)
        }
    }
}
