package com.vedit.core.model.audio

import kotlin.math.log10
import kotlin.math.pow

/**
 * Gain maths for clip sound (AUD-03, AUD-04), pure and shared by the mixer (preview and export) and the
 * timeline drawing. Volumes are linear amplitude factors: 1.0 is 100%, 0.0 is true digital silence, 10.0 is
 * 1000%.
 */
object AudioGain {
    const val MIN_VOLUME = 0.0
    const val MAX_VOLUME = 10.0

    /**
     * Interpolation floor: a keyframe ramp to or from 0% moves in decibels down to this level and then lands
     * exactly on silence ([lerpDb]).
     */
    const val FLOOR_DB = -60.0
    private val FLOOR_GAIN = 10.0.pow(FLOOR_DB / 20)

    /** Amplitude factor [gain] in decibels; -infinity for silence. */
    fun toDb(gain: Double): Double = if (gain <= 0.0) Double.NEGATIVE_INFINITY else 20 * log10(gain)

    /** Decibels [db] as an amplitude factor; 0 for -infinity. */
    fun fromDb(db: Double): Double = if (db == Double.NEGATIVE_INFINITY) 0.0 else 10.0.pow(db / 20)

    fun clampVolume(v: Double): Double = if (v.isNaN()) 1.0 else v.coerceIn(MIN_VOLUME, MAX_VOLUME)

    /**
     * Volume [p] (0..1, already eased) of the way from [a] to [b], moving evenly in decibels (KF-04). Volumes
     * below [FLOOR_DB] count as the floor while interpolating, and a straight correction of at most the floor
     * level (0.1%) brings the end that is 0% exactly to silence, so the ramp is continuous, never rises above
     * the decibel line, and reaches true silence on a 0% keyframe.
     */
    fun lerpDb(a: Double, b: Double, p: Double): Double {
        if (p <= 0.0) return a
        if (p >= 1.0) return b
        if (a == b) return a
        val da = maxOf(toDb(a), FLOOR_DB)
        val db = maxOf(toDb(b), FLOOR_DB)
        var g = fromDb(da + (db - da) * p)
        // Pull each end that sits below the floor down to its true value, fading the correction out towards the other end.
        if (a < FLOOR_GAIN) g -= (FLOOR_GAIN - a) * (1 - p)
        if (b < FLOOR_GAIN) g -= (FLOOR_GAIN - b) * p
        return g.coerceAtLeast(0.0)
    }

    /**
     * [lerpDb] for keyframe progress that an overshooting easing (KF-09) carried outside 0..1: inside it is [lerpDb]; outside,
     * the decibel line goes on past the end, and the result is kept in [MIN_VOLUME]..[MAX_VOLUME]. With both ends above the
     * floor this is one straight line in decibels, so a cut inside an overshoot (split) keeps the sound exactly.
     */
    fun lerpDbOver(a: Double, b: Double, p: Double): Double {
        if (p in 0.0..1.0) return lerpDb(a, b, p)
        if (a == b) return a
        val da = maxOf(toDb(a), FLOOR_DB)
        val db = maxOf(toDb(b), FLOOR_DB)
        return clampVolume(fromDb(da + (db - da) * p))
    }

    /**
     * Fade curve (AUD-03): gain at fraction [p] (0..1) through a fade in; a fade out uses the fraction of the
     * fade still to come. `p²`: it starts from true silence with no step, and because perceived loudness grows
     * roughly with amplitude^0.6 (Stevens' power law), a square rise sounds close to even. Midpoint 0.25
     * (−12.04 dB). See DECISIONS.md.
     */
    fun fadeCurve(p: Double): Double {
        val q = p.coerceIn(0.0, 1.0)
        return q * q
    }

    /** Volume as a percent label: "100%", "0%", "1000%". */
    fun percentLabel(volume: Double): String = "${Math.round(volume * 100)}%"
}
