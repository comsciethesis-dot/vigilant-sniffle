package com.vedit.engine.audio.dsp

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pitch shift with the same speed and length (AUD-13): two read heads move through the clip's sound at `ratio`
 * times normal speed inside a sliding [WINDOW] (64 ms) window, each faded in and out with sin² so the jumps back
 * are never heard and the two always add up to 1 (the "rotating tape head" method). The heads' positions depend only
 * on the frame number within the clip, so the result at any moment is the same whether playback started at the
 * clip's start or in its middle (export and preview match, DECISIONS.md). The window is centred on the frame being
 * made: it reads [LOOKAHEAD] frames ahead, so the shifted sound stays in sync with the picture.
 *
 * Speed's keep-pitch time-stretch (WSOLA) was not reused: its choice of splice points depends on everything since it
 * started, so playback from the middle of a clip would not match the export.
 */
class PitchShifter {
    private var ratio = 1.0
    private var step = 0.0

    val active: Boolean get() = ratio != 1.0

    fun setSemitones(semitones: Double) {
        ratio = 2.0.pow(semitones / 12)
        step = (ratio - 1) / WINDOW
    }

    /**
     * Writes [frames] frames into [out] from frame [offset]: the shifted sound at clip frames [clipFrame]… whose input
     * is in [ring] at absolute frames `clipFrame + ringOffset`….
     */
    fun process(ring: SoundRing, ringOffset: Long, clipFrame: Long, out: FloatArray, offset: Int, frames: Int) {
        for (k in 0 until frames) {
            val n = clipFrame + k
            val x = n.toDouble() * step
            val p = x - floor(x) // 0..1, the first head's place in the window
            var pb = p + 0.5
            if (pb >= 1.0) pb -= 1.0
            val wa = sin(PI * p).let { it * it }
            val wb = 1.0 - wa
            // Head delay d = W·(1 − p) reads n + W/2 − d.
            val ra = n + ringOffset + LOOKAHEAD - WINDOW * (1.0 - p)
            val rb = n + ringOffset + LOOKAHEAD - WINDOW * (1.0 - pb)
            val o = (offset + k) * 2
            out[o] = (wa * read(ring, ra, 0) + wb * read(ring, rb, 0)).toFloat()
            out[o + 1] = (wa * read(ring, ra, 1) + wb * read(ring, rb, 1)).toFloat()
        }
    }

    /** Four-point Hermite interpolation at fractional frame [pos]. */
    private fun read(ring: SoundRing, pos: Double, ch: Int): Double {
        val i = floor(pos).toLong()
        val t = pos - i
        val xm1 = s(ring, i - 1, ch); val x0 = s(ring, i, ch); val x1 = s(ring, i + 1, ch); val x2 = s(ring, i + 2, ch)
        val c1 = 0.5 * (x1 - xm1)
        val c2 = xm1 - 2.5 * x0 + 2 * x1 - 0.5 * x2
        val c3 = 0.5 * (x2 - xm1) + 1.5 * (x0 - x1)
        return ((c3 * t + c2) * t + c1) * t + x0
    }

    private fun s(ring: SoundRing, frame: Long, ch: Int): Double =
        (if (ch == 0) ring.left(frame) else ring.right(frame)).toDouble()

    companion object {
        /** 64 ms window; the heads read up to half of it behind and ahead. */
        const val WINDOW = 3072
        const val LOOKAHEAD = WINDOW / 2
        /** How far ahead of the frame being made the input must be ready (the window plus the interpolation). */
        const val READ_AHEAD = LOOKAHEAD + 3
    }
}
