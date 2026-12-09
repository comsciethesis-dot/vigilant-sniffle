package com.vedit.core.model.effect

import kotlin.math.exp
import kotlin.math.floor

/**
 * Seeded randomness for effects (rule 4): every value is a pure function of the effect clip's seed and numbers
 * derived from the timeline time, never of the wall clock, the frame rate or earlier frames.
 */
object Noise {
    /** A well-mixed 32-bit hash of [seed] and [i] (a SplitMix64 finaliser). */
    fun hash(seed: Int, i: Long): Long {
        var z = seed.toLong() * -0x61c8864680b583ebL + i * 0x5851F42D4C957F2DL + 0x14057B7EF767814FL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    /** A number in [0, 1) from [seed] and [i]. */
    fun unit(seed: Int, i: Long): Double = (hash(seed, i) ushr 11).toDouble() / (1L shl 53).toDouble()

    /** A number in [-1, 1) from [seed] and [i]. */
    fun signed(seed: Int, i: Long): Double = unit(seed, i) * 2 - 1

    /** Smooth value noise in -1..1 at [x] (cosine-free smoothstep between seeded knots one unit apart). */
    fun smooth(seed: Int, x: Double): Double {
        val i = floor(x)
        val f = x - i
        val k = i.toLong()
        val s = f * f * (3 - 2 * f)
        return signed(seed, k) * (1 - s) + signed(seed, k + 1) * s
    }

    /** Two octaves of [smooth]: a natural-looking wander for camera shake. */
    fun wander(seed: Int, x: Double): Double = (smooth(seed, x) * 0.7 + smooth(seed xor 0x5bd1e995, x * 2.3 + 17.0) * 0.3)
}

/**
 * The photosensitivity limit (rule 3 of the owner's brief): the flashing effects (Flash, Strobe, Glitch, Signal Lost
 * and Disco Lights) flash only on a fixed schedule of slots at most [MAX_PER_SECOND] a second, one flash per slot, so
 * any one second of time holds at most 3 large brightness flashes at any setting. Slots start at exact multiples of the
 * period from the effect's start; which slots flash may be random (seeded), their timing is not.
 */
object Flashes {
    /** Slots per second at most: a period of at least 0.4 s, so a one-second window can hold no more than 3. */
    const val MAX_PER_SECOND = 2.5
    /** Flashes allowed in any one second (WCAG 2.3.1 general flash threshold). */
    const val LIMIT_PER_SECOND = 3

    /** The slot period in seconds for [rate] slots a second, capped by [MAX_PER_SECOND]. */
    fun period(rate: Double): Double = 1.0 / rate.coerceIn(0.05, MAX_PER_SECOND)

    /** The slot holding time [seconds] and the seconds since that slot began. */
    fun slot(seconds: Double, period: Double): Pair<Long, Double> {
        val k = floor(seconds / period).toLong()
        return k to (seconds - k * period)
    }

    /**
     * A flash envelope within a slot: rises over [attack] seconds to 1, then falls away with time constant [decay],
     * and is exactly 0 from 90% of the slot, so each slot holds one flash and one return.
     */
    fun envelope(sinceSlot: Double, period: Double, attack: Double = 0.03, decay: Double = 0.1): Double {
        if (sinceSlot < 0 || sinceSlot >= period * 0.9) return 0.0
        if (sinceSlot < attack) return sinceSlot / attack
        val fall = exp(-(sinceSlot - attack) / decay)
        // Fades the tail to exactly 0 at 90% of the slot.
        val tail = ((period * 0.9 - sinceSlot) / (period * 0.2)).coerceIn(0.0, 1.0)
        return fall * tail
    }
}
